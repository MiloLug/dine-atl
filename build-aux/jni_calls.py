#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Generate typed C wrappers that call Java through JNI."""

import argparse
import functools
import re
import struct
import sys
import zipfile
from pathlib import Path
from typing import NamedTuple

PRIVATE, STATIC, FINAL, BRIDGE, SYNTHETIC = 0x2, 0x8, 0x10, 0x40, 0x1000

PRIMITIVES = {"Z": "boolean", "B": "byte", "C": "char", "S": "short", "I": "int", "J": "long",
              "F": "float", "D": "double", "V": "void"}
OWN_JNI_TYPES = {"java/lang/String": "jstring", "java/lang/Class": "jclass",
                 "java/lang/Throwable": "jthrowable"}

CONSTANT_FORMATS = {3: "I", 4: "I", 5: "Q", 6: "Q", 7: "H", 8: "H", 9: "HH", 10: "HH", 11: "HH",
                    12: "HH", 15: "BH", 16: "H", 17: "HH", 18: "HH", 19: "H", 20: "H"}
# A bridge loads its arguments, casting some, and then calls the method it stands for.
BRIDGE_CALL = re.compile(rb"(?:[\x15-\x19].|[\x1a-\x2d]|\xc0..)*[\xb6-\xb9](..)", re.DOTALL)

NAME = r"[^\s.;/\[\](),<>]+"
CLASS_NAME = rf"{NAME}(?:\.{NAME})*"
TYPE = re.compile(rf"{CLASS_NAME}(?:\[\])*")
CLASS_LINE = re.compile(rf"({CLASS_NAME})(?:\s+as\s+(\S+))?")
MEMBER_LINE = re.compile(rf"(?:(field)\s+)?({NAME})\s*(?:\((.*)\))?(?:\s+as\s+(\S+))?")


class ListError(Exception):
    pass


class Member(NamedTuple):
    owner: str
    is_field: bool
    flags: int
    name: str
    descriptor: str
    stand_in: bool  # made by the compiler for another member of the same class


class ClassFile(NamedTuple):
    parents: list  # the superclass, then the interfaces; none for java.lang.Object
    fields: list
    methods: list


class Wrapped(NamedTuple):
    class_id: int
    class_name: str
    class_c_name: str
    functions: list
    enumerator: str
    member: Member


def parse_class(data):
    position = 8

    def take(fmt):
        nonlocal position
        values = struct.unpack_from(">" + fmt, data, position)
        position += struct.calcsize(">" + fmt)
        return values

    def utf8(index):
        # Modified UTF-8 spells characters beyond 16 bits as two surrogates.
        text = pool[index].replace(b"\xc0\x80", b"\0").decode("utf-8", "surrogatepass")
        return text.encode("utf-16", "surrogatepass").decode("utf-16", "surrogatepass")

    def class_name(index):
        return utf8(pool[index][0]).replace("/", ".")

    def stands_in(flags, name, descriptor, code):
        if name == "<init>":
            return bool(flags & SYNTHETIC)
        if not flags & BRIDGE:
            return False
        call = BRIDGE_CALL.match(code)
        if not call:
            return True
        _, name_and_type = pool[int.from_bytes(call[1], "big")]
        target_name, target_descriptor = map(utf8, pool[name_and_type])
        # One with the same descriptor only makes a method of an invisible superclass accessible.
        return target_name == name and target_descriptor != descriptor

    def members(is_field):
        result = []
        for _ in range(take("H")[0]):
            flags, name, descriptor, attributes = take("HHHH")
            name, descriptor, code = utf8(name), utf8(descriptor), b""
            for _ in range(attributes):
                attribute, length = take("HI")
                if utf8(attribute) == "Code":
                    code = data[position + 8:position + length]
                take(f"{length}x")
            result.append(Member(this_class, is_field, flags, name, descriptor,
                                 not is_field and stands_in(flags, name, descriptor, code)))
        return result

    size, = take("H")
    pool = [None] * size
    index = 1
    while index < size:
        tag, = take("B")
        pool[index] = take(f"{take('H')[0]}s")[0] if tag == 1 else take(CONSTANT_FORMATS[tag])
        index += 2 if tag in (5, 6) else 1
    _, this_class, superclass = take("HHH")
    this_class = class_name(this_class)
    interfaces = take(f"{take('H')[0]}H")
    parents = [class_name(i) for i in (superclass, *interfaces) if i]
    return ClassFile(parents, members(True), members(False))


def class_loader(jars):
    archives = [zipfile.ZipFile(jar) for jar in jars]

    @functools.cache
    def load(name):
        for archive in archives:
            try:
                data = archive.read(name.replace(".", "/") + ".class")
            except KeyError:
                continue
            return parse_class(data)
        raise ListError(f"unknown class {name}")
    return load


def find_field(load, class_name, name):
    cls = load(class_name)
    for field in cls.fields:
        if field.name == name:
            return field
    superclass, interfaces = cls.parents[:1], cls.parents[1:]
    for parent in interfaces + superclass:
        if found := find_field(load, parent, name):
            return found
    return None


def find_methods(load, class_name, name):
    """The methods that JNI finds by this name, in its search order."""
    superclasses = [class_name]
    while parents := load(superclasses[-1]).parents:
        superclasses.append(parents[0])

    interfaces = []  # reversed: an interface comes after its superinterfaces

    def visit(names):
        for interface in reversed(names):
            if interface not in interfaces:
                visit(load(interface).parents[1:])
                interfaces.append(interface)

    for superclass in reversed(superclasses):
        visit(load(superclass).parents[1:])

    inherited = [method for interface in reversed(interfaces) for method in load(interface).methods
                 if not method.flags & (PRIVATE | STATIC)]
    found = {}
    for method in [m for superclass in superclasses for m in load(superclass).methods] + inherited:
        if method.name == name:
            found.setdefault(method.descriptor, method)
    return list(found.values())


def java_type(descriptor):
    element = descriptor.lstrip("[")
    name = element[1:-1].replace("/", ".") if element[0] == "L" else PRIMITIVES[element]
    return name + "[]" * (len(descriptor) - len(element))


def parameters(descriptor):
    return re.findall(r"\[*(?:L[^;]+;|[^L])", descriptor[1:descriptor.rindex(")")])


def without_package(name):
    return name.rpartition(".")[2]


def fits(listed, method, level):
    """Level 0 takes full names only, 1 also those without package, 2 also those of a nested class alone."""
    actual = [java_type(p) for p in parameters(method.descriptor)]
    return len(listed) == len(actual) and all(
        name in (full, without_package(full), without_package(full).rpartition("$")[2])[:level + 1]
        for name, full in zip(listed, actual))


def in_list_syntax(methods):
    def spell(method, shorten):
        name = "new" if method.name == "<init>" else method.name
        return f"{name}({', '.join(shorten(java_type(p)) for p in parameters(method.descriptor))})"

    short = [spell(method, without_package) for method in methods]
    return [text if short.count(text) == 1 else spell(method, str) for text, method in zip(short, methods)]


def find_member(load, class_name, is_field, name, types):
    if is_field:
        field = find_field(load, class_name, name)
        matches = [field] if field else []
    else:
        if name == "new":
            methods = [method for method in load(class_name).methods if method.name == "<init>"]
        else:
            methods = find_methods(load, class_name, name)
        for level in range(3):
            matches = [m for m in methods if types is None or fits(types, m, level)]
            if matches:
                break

    text = ("field " if is_field else "") + name + (f"({', '.join(types)})" if types is not None else "")
    if not matches:
        raise ListError(f"unknown member {text} of {class_name}")
    visible = [m for m in matches if m.owner == class_name or not m.flags & PRIVATE]
    if not visible:
        raise ListError(f"{text} is a private member of superclass {matches[0].owner}")
    if is_field:
        return field

    overloads = {}
    for method in [m for m in visible if not m.stand_in] or visible:
        overloads.setdefault(tuple(parameters(method.descriptor)), method)
    if len(overloads) > 1:
        raise ListError(f"ambiguous overload {text}, candidates: {', '.join(in_list_syntax(overloads.values()))}")
    return next(iter(overloads.values()))


def read_list(path, load):
    classes, members, errors = [], [], []
    lines = {}  # class, member or C identifier: the line that has it

    def claim(number, key, message):
        if lines.setdefault(key, number) != number:
            raise ListError(f"{message}, see line {lines[key]}")

    def c_name_of(alias, name):
        c_name = alias or name.replace("$", "_")
        if not (alias or "_" + c_name).isidentifier():
            raise ListError(f"syntax: {c_name} cannot be part of a C name")
        return c_name

    def read_class(number, text):
        nonlocal class_name, class_c_name
        class_name, class_c_name = "", ""
        match = CLASS_LINE.fullmatch(text)
        if not match:
            raise ListError(f"syntax: not a class: {text}")
        c_name = c_name_of(match[2], without_package(match[1]))
        load(match[1])
        class_name = match[1]
        claim(number, (class_name,), f"duplicate entry {class_name}")
        claim(number, f"JC_CLASS_{c_name}", f"C name JC_CLASS_{c_name} is taken")
        class_c_name = c_name
        classes.append((class_name, c_name))

    def read_member(number, text):
        match = MEMBER_LINE.fullmatch(text)
        if class_name is None or not match or match[1] and match[3] is not None:
            raise ListError(f"syntax: not a member of a class: {text}")
        types = match[3]
        if types is not None:
            types = [t.strip() for t in types.split(",")] if types.strip() else []
            if not all(map(TYPE.fullmatch, types)):
                raise ListError(f"syntax: not parameter types: {match[3]}")
        c_name = c_name_of(match[4], match[2])
        if not class_name:
            return
        member = find_member(load, class_name, bool(match[1]), match[2], types)
        claim(number, (class_name, member.is_field, member.name, member.descriptor), f"duplicate entry {text}")
        if not class_c_name:
            return
        stem = f"{class_c_name}_{c_name}"
        if member.is_field:
            functions = [f"jc_get_{stem}"] + ([] if member.flags & FINAL else [f"jc_set_{stem}"])
            enumerator = f"JC_FIELD_{stem}"
        else:
            functions, enumerator = [f"jc_{stem}"], f"JC_{stem}"
        for name in *functions, enumerator:
            claim(number, name, f"C name {name} is taken")
        members.append(Wrapped(len(classes) - 1, class_name, class_c_name, functions, enumerator, member))

    class_name = None  # "" below a class line with an error, so that its members are only parsed
    class_c_name = ""  # "" below a duplicate too: its members have no C names that could clash
    for number, line in enumerate(Path(path).read_bytes().split(b"\n"), 1):
        try:
            text = line.partition(b"#")[0].decode().rstrip()
            if text:
                (read_member if text[0].isspace() else read_class)(number, text.strip())
        except UnicodeDecodeError:
            errors.append(f"{path}:{number}: syntax: not UTF-8")
        except ListError as error:
            errors.append(f"{path}:{number}: {error}")
    return classes, members, errors


def c_type(descriptor):
    if descriptor[0] == "[":
        return f"j{PRIMITIVES.get(descriptor[1], 'object')}Array"
    if descriptor[0] == "L":
        return OWN_JNI_TYPES.get(descriptor[1:-1], "jobject")
    return "void" if descriptor == "V" else "j" + PRIMITIVES[descriptor]


def wrappers(wrapped):
    member = wrapped.member
    static = "Static" if member.flags & STATIC else ""
    is_new = member.name == "<init>"
    on_class = static or is_new
    target = f"jc_class(env, JC_CLASS_{wrapped.class_c_name})" if on_class else "self"
    kind = "field" if member.is_field else "method"

    result = member.descriptor.rpartition(")")[2]
    call_type = PRIMITIVES.get(result, "object").capitalize()
    signature = "static " if static else ""
    signature += wrapped.class_name if is_new else f"{java_type(result)} {wrapped.class_name}.{member.name}"

    def function(name, returns, call, values, find, leave=""):
        declared = ["JNIEnv *env"] + ([] if on_class else ["jobject self"]) + [f"{t} {v}" for t, v in values]
        passed = ["env", target, kind] + [v for _, v in values]
        called = f"(*env)->{call}({', '.join(passed)})"
        if returns == "void":
            body = f"    {called};\n" + (f"    {leave};\n" if leave else "")
        elif leave:
            body = f"    {returns} result = {called};\n    return {leave} ? result : 0;\n"
        else:
            body = f"    return {called};\n"
        return f"""
/* {signature} */
static inline {returns} {name}({", ".join(declared)})
{{
    j{kind}ID {kind} = {find};
    if (ATL_ONE_PROCESS && !{kind})
        return{"" if returns == "void" else " 0"};
{body}}}
"""

    if member.is_field:
        find = f"jcrt_find_member(env, {wrapped.enumerator})" if static else \
            f"jcrt_find_field(env, {wrapped.enumerator}, self)"
        text = function(wrapped.functions[0], c_type(result), f"Get{static}{call_type}Field", [], find)
        for setter in wrapped.functions[1:]:
            text += function(setter, "void", f"Set{static}{call_type}Field", [(c_type(result), "value")],
                             find)
        return text

    enter, leave = f"jcrt_enter(env, {wrapped.enumerator})", "jcrt_leave(env)"
    values = [(c_type(p), f"p{i}") for i, p in enumerate(parameters(member.descriptor))]
    signature += f"({', '.join(map(java_type, parameters(member.descriptor)))})"
    if is_new:
        returns = c_type(f"L{wrapped.class_name.replace('.', '/')};")
        return function(wrapped.functions[0], returns, "NewObject", values, enter, leave)
    return function(wrapped.functions[0], c_type(result), f"Call{static}{call_type}Method", values, enter,
                    leave)


def rows(items):
    return "".join(f"    {item},\n" for item in items)


def header_text(classes, members):
    # C has no empty enum.
    class_ids = [f"JC_CLASS_{c_name}" for _, c_name in classes] or ["JCRT_NO_CLASS"]
    member_ids = [m.enumerator for m in members] or ["JCRT_NO_MEMBER"]
    return f"""\
/* SPDX-License-Identifier: MIT */
/*
 * Generated by jni_calls.py, do not edit.
 *
 * Precondition of every call: no exception is pending. A Java exception of the called method stays
 * pending, for the caller to check. A thread whose app has ended is different: see jni_calls_rt.h.
 */
#ifndef JNI_CALLS_H
#define JNI_CALLS_H

#include "jni_calls_rt.h"

enum jc_class_id {{
{rows(class_ids)}}};

enum jc_member_id {{
{rows(member_ids)}}};

/* A global reference that the table owns: never delete it. */
static inline jclass jc_class(JNIEnv *env, enum jc_class_id class_id)
{{
    return jcrt_find_class(env, class_id);
}}

/* Whether the object's class has another implementation of this instance method than the listed class. */
static inline bool jc_overrides(JNIEnv *env, jobject object, enum jc_member_id member_id)
{{
    return jcrt_overrides(env, object, member_id);
}}
{''.join(map(wrappers, members))}
#endif
"""


def c_string(text):
    units = struct.iter_unpack(">H", text.encode("utf-16-be", "surrogatepass"))
    modified_utf8 = b"".join(chr(unit).encode("utf-8", "surrogatepass") for unit, in units)
    return '"' + re.sub(rb'[^ -~]|["\\?]', lambda m: b"\\%03o" % m[0][0], modified_utf8).decode() + '"'


def source_text(classes, members):
    def kind(member):
        if member.is_field:
            return "JCRT_STATIC_FIELD" if member.flags & STATIC else "JCRT_FIELD"
        if member.flags & STATIC:
            return "JCRT_STATIC_METHOD"
        fixed = member.flags & PRIVATE or member.name == "<init>"
        return "JCRT_FIXED_METHOD" if fixed else "JCRT_VIRTUAL_METHOD"

    class_rows = [f"{{ {c_string(name.replace('.', '/'))}, NULL }}" for name, _ in classes]
    member_rows = [f"{{ {m.class_id}, {c_string(m.member.name)}, {c_string(m.member.descriptor)}, "
                   f"{kind(m.member)}, NULL }}" for m in members]
    # C has no empty array.
    return f"""\
/* SPDX-License-Identifier: MIT */
/* Generated by jni_calls.py, do not edit. */
#include "jni_calls_rt.h"

struct jcrt_class jcrt_classes[] = {{
{rows(class_rows or ["{ 0 }"])}}};

const int jcrt_class_count = {len(classes)};

struct jcrt_member jcrt_members[] = {{
{rows(member_rows or ["{ 0 }"])}}};
"""


def write_if_changed(path, text):
    data = text.encode()
    if not path.exists() or path.read_bytes() != data:
        path.write_bytes(data)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--list", required=True)
    parser.add_argument("--header", required=True, type=Path)
    parser.add_argument("--source", required=True, type=Path)
    parser.add_argument("jars", metavar="JAR", nargs="+")
    args = parser.parse_args()

    classes, members, errors = read_list(args.list, class_loader(args.jars))
    if errors:
        sys.exit("\n".join(errors))
    header, source = header_text(classes, members), source_text(classes, members)
    write_if_changed(args.header, header)
    write_if_changed(args.source, source)


if __name__ == "__main__":
    main()

#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Compile folders of Java sources into one jar, for ninja."""
import argparse
import os
import re
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path


def folders_and_files(source):
    folders, files = [], []
    for folder, _, names in source.walk():
        folders.append(folder)
        files += [folder / name for name in names]
    return folders, sorted(files)


def compile_java(args, sources, classes, headers, empty):
    command = [
        args.javac, '-source', '8', '-target', '8', '-encoding', 'UTF-8', '-g', '-nowarn',
        # Unset, these three fall back to the JDK's own jars and the current folder.
        '-bootclasspath', args.boot_class_path, '-extdirs', '',
        '-classpath', args.class_path or empty,
        # Unset, javac also compiles sources it finds on the class path.
        '-sourcepath', empty,
        '-d', classes,
    ]
    if args.headers:
        command += ['-h', headers]
    # JDK 8 names class files in the locale's encoding, with '?' for what it lacks.
    environment = os.environ | {'LC_ALL': 'C.UTF-8'}
    return subprocess.run(command + sources, stdout=sys.stderr, env=environment).returncode == 0


def write_jar(jar, classes):
    # A ZipInfo has a fixed date unless given one.
    with zipfile.ZipFile(jar, 'w') as archive:
        archive.writestr(zipfile.ZipInfo('META-INF/MANIFEST.MF'), 'Manifest-Version: 1.0\r\n\r\n')
        for path in sorted(classes.rglob('*.class')):
            archive.writestr(zipfile.ZipInfo(str(path.relative_to(classes))), path.read_bytes())


def update_headers(folder, produced):
    folder.mkdir(parents=True, exist_ok=True)
    texts = {path.name: path.read_bytes() for path in produced.iterdir()}
    for path in folder.glob('*.h'):
        if path.name not in texts:
            path.unlink()
    for name, text in texts.items():
        path = folder / name
        if not path.exists() or path.read_bytes() != text:
            path.write_bytes(text)


def write_depfile(depfile, output, inputs):
    words = [re.sub(r'([ #])', r'\\\1', str(path)).replace('$', '$$') for path in [output, *inputs]]
    depfile.write_bytes(os.fsencode(words[0] + ': ' + ' \\\n  '.join(words[1:]) + '\n'))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--javac', required=True)
    parser.add_argument('--boot-class-path', required=True)
    parser.add_argument('--source', required=True, action='append', type=Path)
    parser.add_argument('--class-path', default='')
    parser.add_argument('--headers', type=Path)
    parser.add_argument('--output', required=True, type=Path)
    parser.add_argument('--depfile', required=True, type=Path)
    args = parser.parse_args()

    folders, sources = [], []
    for source in args.source:
        inside, files = folders_and_files(source)
        folders += inside
        sources += [path for path in files if path.suffix == '.java']
    # Ninja would rebuild forever over a listed file that does not exist.
    jars = [path for path in f'{args.boot_class_path}:{args.class_path}'.split(':')
            if os.path.isfile(path)]

    # Beside the output, so that the finished jar can be renamed into place.
    with tempfile.TemporaryDirectory(dir=args.output.parent) as work:
        classes, headers, empty = (Path(work, name) for name in ('classes', 'headers', 'empty'))
        for folder in classes, headers, empty:
            folder.mkdir()
        if not compile_java(args, sources, classes, headers, empty):
            return 1
        jar = Path(work, 'jar')
        write_jar(jar, classes)
        if args.headers:
            update_headers(args.headers, headers)
        write_depfile(args.depfile, args.output, sources + folders + jars)
        jar.replace(args.output)


if __name__ == '__main__':
    sys.exit(main())

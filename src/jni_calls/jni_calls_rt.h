/* SPDX-License-Identifier: MIT */
/*
 * Runtime of the wrappers that jni_calls.py generates.
 *
 * Precondition of every call, here and in the generated header: no exception is pending.
 * A failed lookup prints the pending exception and ends the process through FatalError.
 */
#ifndef JNI_CALLS_RT_H
#define JNI_CALLS_RT_H

#include <jni.h>
#include <stdbool.h>
#include <stddef.h>

enum jcrt_kind {
    JCRT_VIRTUAL_METHOD,
    JCRT_FIXED_METHOD, /* private or a constructor: nothing can override it */
    JCRT_STATIC_METHOD,
    JCRT_FIELD,
    JCRT_STATIC_FIELD
};

struct jcrt_class {
    const char *name;
    jclass ref;
};

struct jcrt_member {
    int class_id;
    const char *name;
    const char *descriptor;
    enum jcrt_kind kind;
    void *id; /* jmethodID or jfieldID */
};

/* Defined by the generated source, in the order of enum jc_class_id and enum jc_member_id. */
extern struct jcrt_class jcrt_classes[];
extern struct jcrt_member jcrt_members[];

jclass jcrt_find_class(JNIEnv *env, int class_id);
void *jcrt_find_member(JNIEnv *env, int member_id);
bool jcrt_overrides(JNIEnv *env, jobject object, int member_id);

#endif

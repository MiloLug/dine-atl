/* SPDX-License-Identifier: MIT */
/*
 * Runtime of the wrappers that jni_calls.py generates.
 *
 * Precondition of every call, here and in the generated header: no exception is pending.
 * A failed lookup prints the pending exception and ends the process through FatalError.
 *
 * On a thread whose app has ended (art_thread_is_stopping) methods and constructors give 0 and leave no
 * exception, so a result needs its check. Fields work; a NULL object reads as 0 and is not written.
 */
#ifndef JNI_CALLS_RT_H
#define JNI_CALLS_RT_H

#include <jni.h>
#include <stdbool.h>
#include <stddef.h>

#ifndef ATL_ONE_PROCESS
#define ATL_ONE_PROCESS 0
#endif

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
extern const int jcrt_class_count;

jclass jcrt_find_class(JNIEnv *env, int class_id);
void *jcrt_find_member(JNIEnv *env, int member_id);
bool jcrt_overrides(JNIEnv *env, jobject object, int member_id);

/* The wrappers' own. Enter: the method's id, NULL for a call that must not be made. Leave: whether the
 * call's result counts. */
#if ATL_ONE_PROCESS
void *jcrt_enter(JNIEnv *env, int member_id);
bool jcrt_leave(JNIEnv *env);
void *jcrt_find_field(JNIEnv *env, int member_id, jobject object);
/* Looks up every listed class, initializing none: jc_class can't fail afterwards. */
void jcrt_find_classes(JNIEnv *env);
#else
static inline void *jcrt_enter(JNIEnv *env, int member_id) { return jcrt_find_member(env, member_id); }
static inline bool jcrt_leave(JNIEnv *env) { (void)env; return true; }
static inline void *jcrt_find_field(JNIEnv *env, int member_id, jobject object)
{
    (void)object;
    return jcrt_find_member(env, member_id);
}
#endif

#if ATL_ONE_PROCESS && defined(ATL_TEST_HOOKS)
/* Asked before each method or constructor call that would enter Java; false: the wrapper gives 0, and an
 * exception the hook left pending is the call's. NULL: none. */
extern bool (*jcrt_call_hook)(JNIEnv *env, const char *class_name, const char *name);
#endif

#endif

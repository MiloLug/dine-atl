/* SPDX-License-Identifier: MIT */
#include "jni_calls_rt.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#if ATL_ONE_PROCESS
#include <art_embedder.h>
#endif

/* Whether the thread's app has ended; what its end left pending is cleared. */
static bool stopping(JNIEnv *env)
{
#if ATL_ONE_PROCESS
    if (!art_thread_is_stopping())
        return false;
    (*env)->ExceptionClear(env);
    return true;
#else
    (void)env;
    return false;
#endif
}

static void fail(JNIEnv *env, const char *class_name, const char *name, const char *descriptor)
{
    static const char format[] = "jni_calls: cannot resolve %s %s %s";
    char message[sizeof format + strlen(class_name) + strlen(name) + strlen(descriptor)];

    (*env)->ExceptionDescribe(env);
    snprintf(message, sizeof message, format, class_name, name, descriptor);
    (*env)->FatalError(env, message);
    abort();
}

/* name and descriptor are those of the member that needs the class, for the message of a failure. */
static jclass find_class(JNIEnv *env, int class_id, const char *name, const char *descriptor)
{
    struct jcrt_class *entry = &jcrt_classes[class_id];
    jclass cached = __atomic_load_n(&entry->ref, __ATOMIC_ACQUIRE);
    if (cached)
        return cached;

    jclass local = (*env)->FindClass(env, entry->name);
    if (!local)
        fail(env, entry->name, name, descriptor);
    jclass global = (*env)->NewGlobalRef(env, local);
    if (!global)
        fail(env, entry->name, name, descriptor);
    (*env)->DeleteLocalRef(env, local);

    if (__atomic_compare_exchange_n(&entry->ref, &cached, global, false, __ATOMIC_ACQ_REL, __ATOMIC_ACQUIRE))
        return global;
    (*env)->DeleteGlobalRef(env, global);
    return cached;
}

jclass jcrt_find_class(JNIEnv *env, int class_id)
{
    return find_class(env, class_id, "", "");
}

void *jcrt_find_member(JNIEnv *env, int member_id)
{
    struct jcrt_member *member = &jcrt_members[member_id];
    void *id = __atomic_load_n(&member->id, __ATOMIC_ACQUIRE);
    if (id)
        return id;

    jclass cls = find_class(env, member->class_id, member->name, member->descriptor);
    switch (member->kind) {
    case JCRT_VIRTUAL_METHOD:
    case JCRT_FIXED_METHOD:
        id = (*env)->GetMethodID(env, cls, member->name, member->descriptor);
        break;
    case JCRT_STATIC_METHOD:
        id = (*env)->GetStaticMethodID(env, cls, member->name, member->descriptor);
        break;
    case JCRT_FIELD:
        id = (*env)->GetFieldID(env, cls, member->name, member->descriptor);
        break;
    case JCRT_STATIC_FIELD:
        id = (*env)->GetStaticFieldID(env, cls, member->name, member->descriptor);
        break;
    }
    if (!id) {
        if (stopping(env)) /* the lookup initializes the class, which runs Java */
            return NULL;
        fail(env, jcrt_classes[member->class_id].name, member->name, member->descriptor);
    }
    __atomic_store_n(&member->id, id, __ATOMIC_RELEASE);
    return id;
}

bool jcrt_overrides(JNIEnv *env, jobject object, int member_id)
{
    const struct jcrt_member *member = &jcrt_members[member_id];
    if (member->kind != JCRT_VIRTUAL_METHOD || stopping(env))
        return false;

    void *listed = jcrt_find_member(env, member_id);
    if (!listed)
        return false;
    jclass cls = (*env)->GetObjectClass(env, object);
    void *actual = (*env)->GetMethodID(env, cls, member->name, member->descriptor);
    if (!actual && !stopping(env))
        fail(env, jcrt_classes[member->class_id].name, member->name, member->descriptor);
    (*env)->DeleteLocalRef(env, cls);
    return actual && actual != listed;
}

#if ATL_ONE_PROCESS
#ifdef ATL_TEST_HOOKS
bool (*jcrt_call_hook)(JNIEnv *env, const char *class_name, const char *name);
#endif

void *jcrt_enter(JNIEnv *env, int member_id)
{
    if (stopping(env))
        return NULL;
    void *id = jcrt_find_member(env, member_id);
#ifdef ATL_TEST_HOOKS
    const struct jcrt_member *member = &jcrt_members[member_id];
    if (id && jcrt_call_hook && !jcrt_call_hook(env, jcrt_classes[member->class_id].name, member->name))
        return NULL;
#endif
    return id;
}

bool jcrt_leave(JNIEnv *env)
{
    if (!art_thread_is_stopping() || !(*env)->ExceptionCheck(env))
        return true;
    (*env)->ExceptionClear(env);
    return false;
}

void *jcrt_find_field(JNIEnv *env, int member_id, jobject object)
{
    return !object && stopping(env) ? NULL : jcrt_find_member(env, member_id);
}

void jcrt_find_classes(JNIEnv *env)
{
    for (int i = 0; i < jcrt_class_count; i++)
        find_class(env, i, "", "");
}
#endif

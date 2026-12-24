/* SPDX-License-Identifier: MIT */
#ifndef API_IMPL_DEFINES_H
#define API_IMPL_DEFINES_H

#include <jni.h>
#include <stdint.h>

#define ARRAY_SIZE(arr)                 (sizeof(arr) / sizeof((arr)[0]))
#define __unlikely__(x)                 __builtin_expect(!!(x), 0)

#define KiB                             1024
#define MiB                             (1024 * KiB)

// a native pointer in a Java long, and back
#define _PTR(ptr)                       ((void *)(intptr_t)(ptr))
#define _INTPTR(ptr)                    ((jlong)(intptr_t)(ptr))

/* The JNI macros use the caller's variable env. None checks for an exception. */

// global references; _REF of a weak one is NULL once its object is gone
#define _REF(obj)                       ((*env)->NewGlobalRef(env, (obj)))
#define _UNREF(obj)                     ((*env)->DeleteGlobalRef(env, (obj)))
#define _WEAK_REF(obj)                  ((*env)->NewWeakGlobalRef(env, (obj)))
#define _WEAK_UNREF(obj)                ((*env)->DeleteWeakGlobalRef(env, (obj)))

#define _CLASS(object)                  ((*env)->GetObjectClass(env, (object)))

// modified UTF-8; the characters of _CSTRING go back with ReleaseStringUTFChars
#define _JSTRING(cstring)               ((*env)->NewStringUTF(env, (cstring)))
#define _CSTRING(jstring)               ((*env)->GetStringUTFChars(env, (jstring), NULL))

// an enumerator with the value of a generated JNI header's constant; JAVA_ENUM_CLASS names the class
#define JAVA_ENUM(name)                 name = JAVA_ENUM_CONSTANT(JAVA_ENUM_CLASS, name)
#define JAVA_ENUM_CONSTANT(class, name) JAVA_ENUM_PASTE(class, name)
#define JAVA_ENUM_PASTE(class, name)    class##_##name

#endif

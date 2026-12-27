/* SPDX-License-Identifier: MIT */
#ifndef API_IMPL_UTIL_H
#define API_IMPL_UTIL_H

#include <jni.h>
#include <stdbool.h>

#include "defines.h"

struct atl_app;
struct loop_main;

extern JavaVM *jvm; // NULL until atl_vm_init

/* The calling thread's environment. The thread must be attached: NULL for one that isn't. */
JNIEnv *get_jni_env(void);

/* Standard UTF-8 for free(), each unpaired surrogate and U+0000 as U+FFFD: as many UTF-16 units as
 * the string. NULL for NULL or without memory. */
char *jstring_to_utf8(JNIEnv *env, jstring string);
/* A local ref; malformed UTF-8 gives U+FFFD. NULL for NULL, or with an OutOfMemoryError pending. */
jstring utf8_to_jstring(JNIEnv *env, const char *utf8);
/* An XML attribute's raw value as from jstring_to_utf8, or NULL. A NULL schema is Android's namespace. */
char *attribute_set_get_string(JNIEnv *env, jobject attrs, char *attribute, char *schema);

/* Copies path from app's APKs to target in its data dir (AssetManager.extractFromAPK). A failure is
 * printed; no exception is left. */
void extract_from_apk(struct atl_app *app, const char *path, const char *target);

/* startup.c: the data prefix, owned there; NULL before it is opened */
char *get_prefix_dir(void);
/* android_os_MessageQueue.c: makes the calling thread an app's Android main thread */
struct loop_main *prepare_main_looper(JNIEnv *env);

/* A pending exception goes to the thread's uncaught handler. Once that returns or throws, the app has
 * failed (atl_app_failed). With several apps in the process this then returns with nothing pending, on
 * a thread that is stopping; but not from under a shared class's initializer, so hold no lock. Else,
 * and on a thread of no app (:=MA3::T12=: a start that fails there), the process ends with status 10; no
 * shutdown hook runs. */
void exit_on_exception(JNIEnv *env);
/* The same on a thread of no app that goes on with several apps in the process. */
void outside_exception(JNIEnv *env);
/* Prints and clears a pending exception; whether there was one. */
bool clear_app_exception(JNIEnv *env);

// liblog's, as in AOSP's log/log.h and android/log.h
typedef enum {
	LOG_ID_MAIN = 0,
	LOG_ID_RADIO = 1,
	LOG_ID_EVENTS = 2,
	LOG_ID_SYSTEM = 3,

	LOG_ID_MAX
} log_id_t;

typedef enum android_LogPriority {
	ANDROID_LOG_UNKNOWN = 0,
	ANDROID_LOG_DEFAULT,
	ANDROID_LOG_VERBOSE,
	ANDROID_LOG_DEBUG,
	ANDROID_LOG_INFO,
	ANDROID_LOG_WARN,
	ANDROID_LOG_ERROR,
	ANDROID_LOG_FATAL,
	ANDROID_LOG_SILENT,
} android_LogPriority;

int __android_log_buf_write(int bufID, int prio, const char *tag, const char *text);
int __android_log_is_loggable(int prio, const char *tag, int default_prio);

int android_log_printf(android_LogPriority prio, const char *tag, const char *fmt, ...);

/* The address of a java.nio.Buffer's element at its position, NULL for a NULL buffer. One over a Java
 * array is held as by GetPrimitiveArrayCritical: no JNI call until release_nio_buffer, which every
 * get needs. A read-only one or a view over an array has no address: NULL, an exception pending. */
void *get_nio_buffer(JNIEnv *env, jobject buffer, jarray *array_ref, jbyte **array);
void release_nio_buffer(JNIEnv *env, jarray array_ref, jbyte *array);
/* Elements, not bytes, from the position to the limit. */
int get_nio_buffer_size(JNIEnv *env, jobject buffer);

#endif

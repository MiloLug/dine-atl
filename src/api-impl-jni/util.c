/* SPDX-License-Identifier: MIT AND Apache-2.0 */
/*
 * Portions Copyright (C) 2009 The Android Open Source Project, from frameworks/base
 * core/jni/android_opengl_GLES20.cpp at android-security-10.0.0_r75, Apache License 2.0; see
 * licensing/AOSP.md.
 */
#define _GNU_SOURCE // pthread_getname_np
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#if ATL_ONE_PROCESS
#include <art_embedder.h>
#include <pthread.h>
#endif

#include "src/shared/app.h"
#include "src/shared/failure_exception.h"
#include "src/shared/test_fail.h"
#include "src/shared/utf8.h"
#include "jni_calls.h"

#include "util.h"

#define ANDROID_NAMESPACE "http://schemas.android.com/apk/res/android"
#define UNCAUGHT_STATUS   10   // what an uncaught exception ends an Android process with
#define LOG_LINE_SIZE     1024 // LOG_BUF_SIZE of liblog's __android_log_print

JavaVM *jvm;

JNIEnv *get_jni_env(void)
{
	JNIEnv *env = NULL;
	(*jvm)->GetEnv(jvm, (void **)&env, JNI_VERSION_1_6);
	return env;
}

char *jstring_to_utf8(JNIEnv *env, jstring string)
{
	if (!string)
		return NULL;
	size_t length = (*env)->GetStringLength(env, string);
	const jchar *units = (*env)->GetStringChars(env, string, NULL);
	if (!units)
		return NULL;
	char *utf8 = malloc(length * 3 + 1); // a surrogate pair takes 4 bytes for its 2 units
	if (utf8) {
		char *out = utf8;
		for (size_t i = 0; i < length; i++) {
			uint32_t c = units[i];
			bool high = c >= 0xD800 && c < 0xDC00;
			if (high && i + 1 < length && units[i + 1] >= 0xDC00 && units[i + 1] < 0xE000)
				c = 0x10000 + ((c - 0xD800) << 10) + (units[++i] - 0xDC00);
			else if (c == 0 || (c >= 0xD800 && c < 0xE000))
				c = UTF8_REPLACEMENT;
			out = utf8_put(out, c);
		}
		*out = '\0';
	}
	(*env)->ReleaseStringChars(env, string, units);
	return utf8;
}

jstring utf8_to_jstring(JNIEnv *env, const char *utf8)
{
	if (!utf8)
		return NULL;
	// no sequence gives more units than it has bytes
	jchar *units = malloc((strlen(utf8) + 1) * sizeof(*units));
	if (!units) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_OutOfMemoryError), NULL);
		return NULL;
	}
	size_t length = 0;
	for (const unsigned char *in = (const unsigned char *)utf8; *in;) {
		uint32_t c = utf8_next(&in);
		if (c >= 0x10000) {
			c -= 0x10000;
			units[length++] = 0xD800 + (c >> 10);
			units[length++] = 0xDC00 + (c & 0x3FF);
		} else {
			units[length++] = c;
		}
	}
	jstring string = (*env)->NewString(env, units, length);
	free(units);
	return string;
}

char *attribute_set_get_string(JNIEnv *env, jobject attrs, char *attribute, char *schema)
{
	if (!attrs)
		return NULL;
	jstring namespace = _JSTRING(schema ? schema : ANDROID_NAMESPACE);
	jstring name = namespace ? _JSTRING(attribute) : NULL;
	jstring value = name ? jc_AttributeSet_getAttributeValue(env, attrs, namespace, name) : NULL;
	char *utf8 = jstring_to_utf8(env, value);
	(*env)->DeleteLocalRef(env, value);
	(*env)->DeleteLocalRef(env, name);
	(*env)->DeleteLocalRef(env, namespace);
	return utf8;
}

void extract_from_apk(struct atl_app *app, const char *path, const char *target)
{
	JNIEnv *env = get_jni_env();
	jstring apks = _JSTRING(app->apk_class_path);
	jstring path_string = apks ? _JSTRING(path) : NULL;
	jstring target_string = path_string ? _JSTRING(target) : NULL;
	if (target_string)
		jc_AssetManager_extractFromAPK(env, apks, path_string, target_string);
	if ((*env)->ExceptionCheck(env)) {
		// ATL's failure, not the app's: clear_app_exception's line would fail a framework run
		fprintf(stderr, "error: can't extract %s from the APK:\n", path);
		(*env)->ExceptionDescribe(env);
		(*env)->ExceptionClear(env); // ART's ExceptionDescribe leaves it pending
	}
	(*env)->DeleteLocalRef(env, target_string);
	(*env)->DeleteLocalRef(env, path_string);
	(*env)->DeleteLocalRef(env, apks);
}

#if ATL_ONE_PROCESS
// false: the app's threads can't be stopped
static bool stop_app(JNIEnv *env, struct atl_app *app)
{
	if (app == atl_app_current())
		return art_stop_current_thread();
	jobject group = jc_get_ATLLoadedApp_group(env, app->record);
	bool stopped = art_stop_app(env, group);
	(*env)->DeleteLocalRef(env, group);
	return stopped;
}

static bool end_failed_app(JNIEnv *env, struct atl_app *app, jthrowable exception)
{
	if (art_thread_is_stopping())
		return true;
	struct atl_failed_exception failed = atl_failure_describe(env, exception);
	if (!art_thread_is_stopping()) { // else its Java ended the app meanwhile
		char thread[64] = "";
		pthread_getname_np(pthread_self(), thread, sizeof(thread));
		char report[4096];
		atl_failure_report(&(struct atl_failure){
			.code = failed.code, .app = app->label, .package = app->package, .version = app->version, .thread = thread,
			.summary = failed.summary, .details = failed.details,
		}, report, sizeof(report));
	}
	atl_failed_exception_free(&failed);
	return stop_app(env, app); // last: it may not return
}
#endif

void exit_on_exception_of(JNIEnv *env, struct atl_app *app)
{
	jthrowable exception = (*env)->ExceptionOccurred(env);
	if (!exception)
		return;
	(*env)->ExceptionClear(env);
#if ATL_ONE_PROCESS
	// :=MA3::T22=: for every failure, not only the hook's, and through the app's uncaught handler first
	if (app && atl_fail_used() && end_failed_app(env, app, exception)) {
		(*env)->DeleteLocalRef(env, exception);
		return;
	}
#endif
	jc_Thread_dispatchUncaughtException(env, jc_Thread_currentThread(env), exception);
	if ((*env)->ExceptionCheck(env)) {
		fprintf(stderr, "error: the uncaught exception handler threw:\n");
		(*env)->ExceptionDescribe(env);
	}
	fflush(stdout);
	_exit(UNCAUGHT_STATUS); // System.exit would wait for the app's shutdown hooks
}

void exit_on_exception(JNIEnv *env)
{
	exit_on_exception_of(env, atl_app_current());
}

bool clear_app_exception(JNIEnv *env)
{
	if (!(*env)->ExceptionCheck(env))
		return false;
	fprintf(stderr, "atl: app exception cleared:\n");
	(*env)->ExceptionDescribe(env);
	(*env)->ExceptionClear(env); // ART's ExceptionDescribe leaves it pending
	return true;
}

int android_log_printf(android_LogPriority prio, const char *tag, const char *fmt, ...)
{
	char line[LOG_LINE_SIZE];
	va_list args;
	va_start(args, fmt);
	vsnprintf(line, sizeof(line), fmt, args);
	va_end(args);
	return __android_log_buf_write(LOG_ID_MAIN, prio, tag, line);
}

/* Copyright (C) 2009 The Android Open Source Project */
void *get_nio_buffer(JNIEnv *env, jobject buffer, jarray *array_ref, jbyte **array)
{
	*array_ref = NULL;
	if (!buffer)
		return NULL;
	jlong position = jc_get_Buffer_position(env, buffer);
	jint shift = jc_get_Buffer__elementSizeShift(env, buffer);
	jlong address = jc_get_Buffer_address(env, buffer);
	if (address)
		return _PTR(address + (position << shift));

	jarray base = (jarray)jc_Buffer_array(env, buffer);
	if (!base)
		return NULL;
	jlong offset = jc_Buffer_arrayOffset(env, buffer);
	*array = (*env)->ExceptionCheck(env) ? NULL : (*env)->GetPrimitiveArrayCritical(env, base, NULL);
	if (!*array) {
		(*env)->DeleteLocalRef(env, base);
		return NULL;
	}
	*array_ref = base;
	return *array + ((offset + position) << shift);
}

void release_nio_buffer(JNIEnv *env, jarray array_ref, jbyte *array)
{
	if (!array_ref)
		return;
	(*env)->ReleasePrimitiveArrayCritical(env, array_ref, array, 0);
	(*env)->DeleteLocalRef(env, array_ref);
}

int get_nio_buffer_size(JNIEnv *env, jobject buffer)
{
	return jc_get_Buffer_limit(env, buffer) - jc_get_Buffer_position(env, buffer);
}

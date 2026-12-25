/* SPDX-License-Identifier: MIT AND Apache-2.0 */
/*
 * Portions Copyright (C) 2009 The Android Open Source Project, from frameworks/base
 * core/jni/android_opengl_GLES20.cpp at android-security-10.0.0_r75, Apache License 2.0; see
 * licensing/AOSP.md.
 */
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/app.h"
#include "jni_calls.h"

#include "util.h"

#define ANDROID_NAMESPACE "http://schemas.android.com/apk/res/android"
#define REPLACEMENT       0xFFFD
#define UNCAUGHT_STATUS   10   // what an uncaught exception ends an Android process with
#define LOG_LINE_SIZE     1024 // LOG_BUF_SIZE of liblog's __android_log_print

JavaVM *jvm;

JNIEnv *get_jni_env(void)
{
	JNIEnv *env = NULL;
	(*jvm)->GetEnv(jvm, (void **)&env, JNI_VERSION_1_6);
	return env;
}

static char *put_utf8(char *out, uint32_t c)
{
	if (c < 0x80) {
		*out++ = c;
	} else if (c < 0x800) {
		*out++ = 0xC0 | c >> 6;
		*out++ = 0x80 | (c & 0x3F);
	} else if (c < 0x10000) {
		*out++ = 0xE0 | c >> 12;
		*out++ = 0x80 | (c >> 6 & 0x3F);
		*out++ = 0x80 | (c & 0x3F);
	} else {
		*out++ = 0xF0 | c >> 18;
		*out++ = 0x80 | (c >> 12 & 0x3F);
		*out++ = 0x80 | (c >> 6 & 0x3F);
		*out++ = 0x80 | (c & 0x3F);
	}
	return out;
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
				c = REPLACEMENT;
			out = put_utf8(out, c);
		}
		*out = '\0';
	}
	(*env)->ReleaseStringChars(env, string, units);
	return utf8;
}

/* The code point at *in, which moves past it. A malformed sequence is one U+FFFD up to the first byte
 * that can't belong to it, so the terminator is never passed. */
static uint32_t next_code_point(const unsigned char **in)
{
	unsigned char lead = *(*in)++;
	if (lead < 0x80)
		return lead;
	// the second byte's range leaves out overlong forms, surrogates and what is above U+10FFFF
	unsigned char low = 0x80, high = 0xBF;
	int more;
	uint32_t c;
	if (lead >= 0xC2 && lead <= 0xDF) {
		more = 1;
		c = lead & 0x1F;
	} else if (lead >= 0xE0 && lead <= 0xEF) {
		more = 2;
		c = lead & 0x0F;
		if (lead == 0xE0)
			low = 0xA0;
		else if (lead == 0xED)
			high = 0x9F;
	} else if (lead >= 0xF0 && lead <= 0xF4) {
		more = 3;
		c = lead & 0x07;
		if (lead == 0xF0)
			low = 0x90;
		else if (lead == 0xF4)
			high = 0x8F;
	} else {
		return REPLACEMENT;
	}
	for (; more; more--) {
		if (**in < low || **in > high)
			return REPLACEMENT;
		c = c << 6 | (*(*in)++ & 0x3F);
		low = 0x80;
		high = 0xBF;
	}
	return c;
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
		uint32_t c = next_code_point(&in);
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

void exit_on_exception(JNIEnv *env)
{
	jthrowable exception = (*env)->ExceptionOccurred(env);
	if (!exception)
		return;
	(*env)->ExceptionClear(env);
	jc_Thread_dispatchUncaughtException(env, jc_Thread_currentThread(env), exception);
	if ((*env)->ExceptionCheck(env)) {
		fprintf(stderr, "error: the uncaught exception handler threw:\n");
		(*env)->ExceptionDescribe(env);
	}
	fflush(stdout);
	_exit(UNCAUGHT_STATUS); // System.exit would wait for the app's shutdown hooks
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
	if ((*env)->ExceptionCheck(env))
		return NULL;
	jlong offset = jc_Buffer_arrayOffset(env, buffer);
	*array = (*env)->GetPrimitiveArrayCritical(env, base, NULL);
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

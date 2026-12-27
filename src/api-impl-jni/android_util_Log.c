/* Portions Copyright (C) 2006 The Android Open Source Project, from core/jni/android_util_Log.cpp at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
#include <stdlib.h>

#include "defines.h"
#include "util.h"
#include "jni_calls.h"

#include "generated_headers/android_util_Log.h"

// as liblog's log/log_read.h
#define LOGGER_ENTRY_MAX_PAYLOAD 4068

JNIEXPORT jboolean JNICALL Java_android_util_Log_isLoggable(JNIEnv *env, jclass class, jstring tag_jstr, jint level)
{
	if (!tag_jstr)
		return false;
	char *tag = jstring_to_utf8(env, tag_jstr);
	if (!tag && (*env)->ExceptionCheck(env))
		return false;
	bool loggable = __android_log_is_loggable(level, tag, ANDROID_LOG_INFO);
	free(tag);
	return loggable;
}

JNIEXPORT jint JNICALL Java_android_util_Log_println_1native(JNIEnv *env, jclass class, jint buffer, jint priority, jstring tag_jstr,
                                                             jstring message_jstr)
{
	if (!message_jstr) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_NullPointerException), "println needs a message");
		return -1;
	}
	if (buffer < 0 || buffer >= LOG_ID_MAX) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_NullPointerException), "bad bufID");
		return -1;
	}
	char *tag = jstring_to_utf8(env, tag_jstr);
	char *message = jstring_to_utf8(env, message_jstr);
	if ((*env)->ExceptionCheck(env)) {
		free(tag);
		free(message);
		return -1;
	}
	int written = __android_log_buf_write(buffer, priority, tag, message);
	free(tag);
	free(message);
	return written;
}

JNIEXPORT jint JNICALL Java_android_util_Log_logger_1entry_1max_1payload_1native(JNIEnv *env, jclass class)
{
	return LOGGER_ENTRY_MAX_PAYLOAD;
}

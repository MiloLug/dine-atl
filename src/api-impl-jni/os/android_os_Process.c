/* Portions Copyright (C) 2006 The Android Open Source Project, from core/jni/android_util_Process.cpp at
 * android-17.0.0_r2, Apache License 2.0; see licensing/AOSP.md. */
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/resource.h>
#include <time.h>
#include <unistd.h>

#include "../defines.h"
#include "../util.h"
#include "jni_calls.h"

#include "../generated_headers/android_os_Process.h"

JNIEXPORT jlong JNICALL Java_android_os_Process_getElapsedCpuTime(JNIEnv *env, jclass class)
{
	struct timespec ts;
	if (clock_gettime(CLOCK_PROCESS_CPUTIME_ID, &ts))
		return 0;
	return ts.tv_sec * (jlong)1000 + ts.tv_nsec / 1000000;
}

#ifndef __APPLE__

/* Copyright (C) 2006 The Android Open Source Project: signalExceptionForError */
static void throw_priority_error(JNIEnv *env, int err, int tid)
{
	char message[64];
	if (err == ESRCH || err == EINVAL) {
		snprintf(message, sizeof(message), err == ESRCH ? "Given thread %d does not exist" : "Invalid argument: %d", tid);
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IllegalArgumentException), message);
	} else {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_RuntimeException), "Unknown error");
	}
}

JNIEXPORT jint JNICALL Java_android_os_Process_getThreadPriority(JNIEnv *env, jclass class, jint tid)
{
	errno = 0;
	int priority = getpriority(PRIO_PROCESS, tid);
	if (errno)
		throw_priority_error(env, errno, tid);
	return priority;
}

JNIEXPORT void JNICALL Java_android_os_Process_setThreadPriority__II(JNIEnv *env, jclass class, jint tid, jint priority)
{
	if (setpriority(PRIO_PROCESS, tid, priority) && errno != EACCES && errno != EPERM)
		throw_priority_error(env, errno, tid);
}

#else // XNU's calls know processes, no threads

JNIEXPORT jint JNICALL Java_android_os_Process_getThreadPriority(JNIEnv *env, jclass class, jint tid)
{
	return 0;
}

JNIEXPORT void JNICALL Java_android_os_Process_setThreadPriority__II(JNIEnv *env, jclass class, jint tid, jint priority)
{
}

#endif

/* Copyright (C) 2006 The Android Open Source Project: the parse of android_os_Process_readProcLines.
 * Puts the number after each field, which starts a line, into values. */
static void parse_proc_lines(char *p, char **fields, jlong *values, int count)
{
	int found = 0;
	while (*p && found < count) {
		for (int i = 0; i < count; i++) {
			size_t len = strlen(fields[i]);
			if (strncmp(p, fields[i], len))
				continue;
			values[i] = strtoll(p + len + strspn(p + len, " \t"), NULL, 10);
			found++;
			break;
		}
		p += strcspn(p, "\n");
		if (*p)
			p++;
	}
}

JNIEXPORT void JNICALL Java_android_os_Process_readProcLines(JNIEnv *env, jclass class, jstring path_jstr, jobjectArray fields_array,
                                                             jlongArray values_array)
{
	if (!path_jstr || !fields_array || !values_array) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_NullPointerException), NULL);
		return;
	}
	jsize count = (*env)->GetArrayLength(env, fields_array);
	if (count > (*env)->GetArrayLength(env, values_array)) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IllegalArgumentException), "Array lengths differ");
		return;
	}
	char *path = jstring_to_utf8(env, path_jstr);
	if (!path && (*env)->ExceptionCheck(env))
		return;
	int fd = open(path, O_RDONLY | O_CLOEXEC);
	free(path);
	if (fd < 0)
		return;
	char buffer[4096];
	ssize_t len = read(fd, buffer, sizeof(buffer) - 1);
	close(fd);
	buffer[len > 0 ? len : 0] = '\0';

	char **fields = calloc(count + 1, sizeof(*fields));
	jlong *values = calloc(count + 1, sizeof(*values));
	jsize read = 0;
	while (read < count && !(*env)->ExceptionCheck(env)) {
		jstring field = (*env)->GetObjectArrayElement(env, fields_array, read);
		if (!field)
			break;
		fields[read++] = jstring_to_utf8(env, field);
		(*env)->DeleteLocalRef(env, field);
	}
	if (read < count && !(*env)->ExceptionCheck(env)) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_NullPointerException), "Element in reqFields");
	} else if (!(*env)->ExceptionCheck(env)) {
		parse_proc_lines(buffer, fields, values, count);
		(*env)->SetLongArrayRegion(env, values_array, 0, count, values);
	}
	while (read > 0)
		free(fields[--read]);
	free(fields);
	free(values);
}

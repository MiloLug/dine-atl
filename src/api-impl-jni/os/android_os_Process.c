/* //device/libs/android_runtime/android_util_Process.cpp
**
** Copyright 2006, The Android Open Source Project
**
** Licensed under the Apache License, Version 2.0 (the "License");
** you may not use this file except in compliance with the License.
** You may obtain a copy of the License at
**
**     http://www.apache.org/licenses/LICENSE-2.0
**
** Unless required by applicable law or agreed to in writing, software
** distributed under the License is distributed on an "AS IS" BASIS,
** WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
** See the License for the specific language governing permissions and
** limitations under the License.
**
** From core/jni/android_util_Process.cpp at android-security-10.0.0_r75, ported to C for dine-atl.
*/

#include <errno.h>
#include <jni.h>
#include <stdio.h>
#include <sys/resource.h>
#include <time.h>

#include "jni_calls.h"
#include "src/api-impl-jni/generated_headers/android_os_Process.h"

#ifndef __APPLE__
static void throw_priority_error(JNIEnv *env, int err, int tid)
{
	enum jc_class_id exception;
	const char *format;
	switch (err) {
		case EACCES:
			exception = JC_CLASS_SecurityException;
			format = "No permission to set the priority of %d";
			break;
		case EINVAL:
			exception = JC_CLASS_IllegalArgumentException;
			format = "Invalid argument: %d";
			break;
		case ESRCH:
			exception = JC_CLASS_IllegalArgumentException;
			format = "Given thread %d does not exist";
			break;
		case EPERM:
			exception = JC_CLASS_SecurityException;
			format = "No permission to modify given thread %d";
			break;
		default:
			(*env)->ThrowNew(env, jc_class(env, JC_CLASS_RuntimeException), "Unknown error");
			return;
	}
	char message[64];
	snprintf(message, sizeof message, format, tid);
	(*env)->ThrowNew(env, jc_class(env, exception), message);
}
#endif

JNIEXPORT jint JNICALL Java_android_os_Process_getThreadPriority(JNIEnv *env, jclass clazz, jint tid)
{
#ifdef __APPLE__
	return 0; // getpriority can't name a thread of the process here
#else
	errno = 0;
	jint pri = getpriority(PRIO_PROCESS, tid);
	if (errno != 0)
		throw_priority_error(env, errno, tid);
	return pri;
#endif
}

JNIEXPORT jlong JNICALL Java_android_os_Process_getElapsedCpuTime(JNIEnv *env, jclass clazz)
{
	struct timespec ts;
	if (clock_gettime(CLOCK_PROCESS_CPUTIME_ID, &ts))
		return 0;
	return ts.tv_sec * 1000LL + ts.tv_nsec / 1000000;
}

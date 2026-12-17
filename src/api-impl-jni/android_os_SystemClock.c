/*
 * Copyright (C) 2008 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * From core/jni/android_os_SystemClock.cpp and system/core's libutils/SystemClock.cpp
 * at android-security-10.0.0_r75, ported to C for dine-atl.
 */

#include <jni.h>
#include <sys/time.h>
#include <time.h>

#include "src/api-impl-jni/generated_headers/android_os_SystemClock.h"
#include "src/shared/input.h"
#include "src/shared/upcall.h"

#ifdef __APPLE__
#define UPTIME_CLOCK CLOCK_UPTIME_RAW
#define ELAPSED_CLOCK CLOCK_MONOTONIC
#else
#define UPTIME_CLOCK CLOCK_MONOTONIC
#define ELAPSED_CLOCK CLOCK_BOOTTIME
#endif

static int64_t clock_ns(clockid_t clock)
{
	struct timespec ts;
	if (clock_gettime(clock, &ts))
		return 0;
	return ts.tv_sec * 1000000000LL + ts.tv_nsec;
}

int64_t atl_uptime_ms(void)
{
	return clock_ns(UPTIME_CLOCK) / 1000000;
}

int64_t atl_elapsed_ns(void)
{
	return clock_ns(ELAPSED_CLOCK);
}

JNIEXPORT jboolean JNICALL Java_android_os_SystemClock_setCurrentTimeMillis(JNIEnv *env, jclass clazz, jlong millis)
{
	return JNI_FALSE;
}

JNIEXPORT jlong JNICALL Java_android_os_SystemClock_uptimeMillis(JNIEnv *env, jclass clazz)
{
	return atl_uptime_ms();
}

/* Also called from C, with a null class. */
JNIEXPORT jlong JNICALL Java_android_os_SystemClock_elapsedRealtime(JNIEnv *env, jclass clazz)
{
	return atl_elapsed_ns() / 1000000;
}

JNIEXPORT jlong JNICALL Java_android_os_SystemClock_elapsedRealtimeNanos(JNIEnv *env, jclass clazz)
{
	return atl_elapsed_ns();
}

JNIEXPORT jlong JNICALL Java_android_os_SystemClock_currentThreadTimeMillis(JNIEnv *env, jclass clazz)
{
	return clock_ns(CLOCK_THREAD_CPUTIME_ID) / 1000000;
}

JNIEXPORT jlong JNICALL Java_android_os_SystemClock_currentThreadTimeMicro(JNIEnv *env, jclass clazz)
{
	return clock_ns(CLOCK_THREAD_CPUTIME_ID) / 1000;
}

JNIEXPORT jlong JNICALL Java_android_os_SystemClock_currentTimeMicro(JNIEnv *env, jclass clazz)
{
	struct timeval tv;

	gettimeofday(&tv, NULL);
	return tv.tv_sec * 1000000LL + tv.tv_usec;
}

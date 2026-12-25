/* SPDX-License-Identifier: MIT */
#include <stdint.h>
#include <time.h>

#include <jni.h>

#include "src/shared/input.h"
#include "src/shared/upcall.h"

#include "generated_headers/android_os_SystemClock.h"

// Darwin's CLOCK_MONOTONIC goes on while the device sleeps
#ifdef __APPLE__
	#define UPTIME_CLOCK  CLOCK_UPTIME_RAW
	#define ELAPSED_CLOCK CLOCK_MONOTONIC
#else
	#define UPTIME_CLOCK  CLOCK_MONOTONIC
	#define ELAPSED_CLOCK CLOCK_BOOTTIME
#endif

static int64_t clock_ns(clockid_t clock)
{
	struct timespec time;
	clock_gettime(clock, &time);
	return (int64_t)time.tv_sec * 1000000000 + time.tv_nsec;
}

int64_t atl_uptime_ms(void)
{
	return clock_ns(UPTIME_CLOCK) / 1000000;
}

int64_t atl_elapsed_ns(void)
{
	return clock_ns(ELAPSED_CLOCK);
}

JNIEXPORT jboolean JNICALL Java_android_os_SystemClock_setCurrentTimeMillis(JNIEnv *env, jclass class, jlong millis)
{
	return JNI_FALSE;
}

JNIEXPORT jlong JNICALL Java_android_os_SystemClock_uptimeMillis(JNIEnv *env, jclass class)
{
	return atl_uptime_ms();
}

// MediaSession.c calls it with a NULL class
JNIEXPORT jlong JNICALL Java_android_os_SystemClock_elapsedRealtime(JNIEnv *env, jclass class)
{
	return atl_elapsed_ns() / 1000000;
}

JNIEXPORT jlong JNICALL Java_android_os_SystemClock_elapsedRealtimeNanos(JNIEnv *env, jclass class)
{
	return atl_elapsed_ns();
}

JNIEXPORT jlong JNICALL Java_android_os_SystemClock_currentThreadTimeMillis(JNIEnv *env, jclass class)
{
	return clock_ns(CLOCK_THREAD_CPUTIME_ID) / 1000000;
}

JNIEXPORT jlong JNICALL Java_android_os_SystemClock_currentThreadTimeMicro(JNIEnv *env, jclass class)
{
	return clock_ns(CLOCK_THREAD_CPUTIME_ID) / 1000;
}

JNIEXPORT jlong JNICALL Java_android_os_SystemClock_currentTimeMicro(JNIEnv *env, jclass class)
{
	return clock_ns(CLOCK_REALTIME) / 1000;
}

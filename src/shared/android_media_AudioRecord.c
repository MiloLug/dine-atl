/*
 * Portions Copyright (C) 2008 The Android Open Source Project, from frameworks/base
 * core/jni/android_media_AudioRecord.cpp and frameworks/av media/libaudioclient/AudioRecord.cpp at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md.
 */
#include <stdint.h>
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_media_AudioRecord.h"

#include "app.h"
#include "media_service.h"

#define ENCODING_PCM_8BIT 3 // AudioFormat's; the service records it as 16-bit
#define ERROR_BAD_VALUE -2  // AudioRecord's

static struct media_recorder *recorder_of(jlong recorder)
{
	return _PTR(recorder);
}

static int bytes_of(jint encoding)
{
	return encoding == ENCODING_PCM_8BIT ? 1 : encoding == MEDIA_ENCODING_PCM_FLOAT ? 4 : 2;
}

JNIEXPORT jlong JNICALL Java_android_media_AudioRecord_native_1open(JNIEnv *env, jclass class, jint rate, jint channels, jint encoding, jint frames)
{
	enum media_encoding media_encoding = encoding == MEDIA_ENCODING_PCM_FLOAT ? MEDIA_ENCODING_PCM_FLOAT : MEDIA_ENCODING_PCM_16;
	return _INTPTR(media_service_recorder_open(atl_app_current(), rate, channels, media_encoding, frames));
}

JNIEXPORT void JNICALL Java_android_media_AudioRecord_native_1hold(JNIEnv *env, jclass class, jlong recorder)
{
	media_service_recorder_hold(recorder_of(recorder));
}

JNIEXPORT void JNICALL Java_android_media_AudioRecord_native_1drop(JNIEnv *env, jclass class, jlong recorder)
{
	media_service_recorder_drop(recorder_of(recorder));
}

JNIEXPORT void JNICALL Java_android_media_AudioRecord_native_1release(JNIEnv *env, jclass class, jlong recorder)
{
	media_service_recorder_release(recorder_of(recorder));
}

JNIEXPORT void JNICALL Java_android_media_AudioRecord_native_1start(JNIEnv *env, jclass class, jlong recorder)
{
	media_service_recorder_start(recorder_of(recorder));
}

JNIEXPORT void JNICALL Java_android_media_AudioRecord_native_1stop(JNIEnv *env, jclass class, jlong recorder)
{
	media_service_recorder_stop(recorder_of(recorder));
}

/* Copyright (C) 2008 The Android Open Source Project */
// AudioRecord::read: whole frames only; the answer in bytes
static int read_frames(struct media_recorder *recorder, void *data, int bytes, int channels, int encoding, bool blocking)
{
	int frame_bytes = channels * bytes_of(encoding);
	int frames = bytes / frame_bytes;
	if (frames <= 0)
		return 0;
	if (encoding != ENCODING_PCM_8BIT)
		return media_service_recorder_read(recorder, data, frames, blocking) * frame_bytes;
	int16_t *wide = malloc((size_t)frames * channels * sizeof(*wide));
	if (!wide)
		abort();
	int done = media_service_recorder_read(recorder, wide, frames, blocking);
	for (int i = 0; i < done * channels; i++)
		((uint8_t *)data)[i] = (uint8_t)((wide[i] >> 8) + 128);
	free(wide);
	return done * frame_bytes;
}

static jint read_array(JNIEnv *env, jlong recorder, jarray data, jint offset, jint size, jint element_bytes, jint channels, jint encoding,
                       jboolean blocking)
{
	// a copy: a blocking read must not pin the array
	size_t bytes = (size_t)size * element_bytes;
	void *copy = malloc(bytes ? bytes : 1);
	if (!copy)
		abort();
	jint done = read_frames(recorder_of(recorder), copy, (int)bytes, channels, encoding, blocking) / element_bytes;
	if (element_bytes == 1)
		(*env)->SetByteArrayRegion(env, data, offset, done, copy);
	else if (element_bytes == 2)
		(*env)->SetShortArrayRegion(env, data, offset, done, copy);
	else
		(*env)->SetFloatArrayRegion(env, data, offset, done, copy);
	free(copy);
	return done;
}

JNIEXPORT jint JNICALL Java_android_media_AudioRecord_native_1read_1byte(JNIEnv *env, jclass class, jlong recorder, jbyteArray data, jint offset,
                                                                        jint size, jint channels, jint encoding, jboolean blocking)
{
	return read_array(env, recorder, data, offset, size, 1, channels, encoding, blocking);
}

JNIEXPORT jint JNICALL Java_android_media_AudioRecord_native_1read_1short(JNIEnv *env, jclass class, jlong recorder, jshortArray data, jint offset,
                                                                         jint size, jint channels, jint encoding, jboolean blocking)
{
	return read_array(env, recorder, data, offset, size, 2, channels, encoding, blocking);
}

JNIEXPORT jint JNICALL Java_android_media_AudioRecord_native_1read_1float(JNIEnv *env, jclass class, jlong recorder, jfloatArray data, jint offset,
                                                                         jint size, jint channels, jboolean blocking)
{
	return read_array(env, recorder, data, offset, size, 4, channels, MEDIA_ENCODING_PCM_FLOAT, blocking);
}

/* Copyright (C) 2008 The Android Open Source Project */
// android_media_AudioRecord_readInDirectBuffer: from the buffer's start, as far as its capacity
JNIEXPORT jint JNICALL Java_android_media_AudioRecord_native_1read_1direct(JNIEnv *env, jclass class, jlong recorder, jobject data,
                                                                          jint size, jint channels, jint encoding, jboolean blocking)
{
	jlong capacity = (*env)->GetDirectBufferCapacity(env, data);
	char *base = (*env)->GetDirectBufferAddress(env, data);
	if (capacity == -1 || !base)
		return ERROR_BAD_VALUE;
	return read_frames(recorder_of(recorder), base, capacity < size ? (int)capacity : size, channels, encoding, blocking);
}

/*
 * Portions Copyright (C) 2008 The Android Open Source Project, from frameworks/base
 * core/jni/android_media_AudioTrack.cpp and frameworks/av media/libaudioclient/AudioTrack.cpp at
 * android-security-10.0.0_r75, Apache License 2.0; see doc/AOSP.md.
 */
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_media_AudioTrack.h"

#include "app.h"
#include "media_service.h"

#define ENCODING_PCM_8BIT 3 // AudioFormat's; the service takes it as 16-bit

static struct media_track *track_of(jlong track)
{
	return _PTR(track);
}

static int bytes_of(jint encoding)
{
	return encoding == ENCODING_PCM_8BIT ? 1 : encoding == MEDIA_ENCODING_PCM_FLOAT ? 4 : 2;
}

JNIEXPORT jlong JNICALL Java_android_media_AudioTrack_native_1open(JNIEnv *env, jclass class, jint rate, jint channels, jint encoding,
                                                                  jint frames, jboolean is_static)
{
	enum media_encoding media_encoding = encoding == MEDIA_ENCODING_PCM_FLOAT ? MEDIA_ENCODING_PCM_FLOAT : MEDIA_ENCODING_PCM_16;
	return _INTPTR(media_service_track_open(atl_app_current(), rate, channels, media_encoding, frames, is_static));
}

JNIEXPORT void JNICALL Java_android_media_AudioTrack_native_1hold(JNIEnv *env, jclass class, jlong track)
{
	media_service_track_hold(track_of(track));
}

JNIEXPORT void JNICALL Java_android_media_AudioTrack_native_1drop(JNIEnv *env, jclass class, jlong track)
{
	media_service_track_drop(track_of(track));
}

JNIEXPORT void JNICALL Java_android_media_AudioTrack_native_1release(JNIEnv *env, jclass class, jlong track)
{
	media_service_track_release(track_of(track));
}

/* Copyright (C) 2008 The Android Open Source Project */
// writeToTrack: whole frames only; the answer in the caller's units
static jint write_frames(struct media_track *track, const void *data, jint bytes, jint channels, jint encoding, bool is_static,
                         bool blocking)
{
	int frame_bytes = channels * bytes_of(encoding);
	int frames = bytes / frame_bytes;
	if (frames <= 0)
		return 0;
	const void *samples = data;
	int16_t *wide = NULL;
	if (encoding == ENCODING_PCM_8BIT) {
		wide = malloc((size_t)frames * channels * sizeof(*wide));
		if (!wide)
			abort();
		for (int i = 0; i < frames * channels; i++)
			wide[i] = (int16_t)((((const uint8_t *)data)[i] - 128) << 8);
		samples = wide;
	}
	int done = is_static ? media_service_track_load(track, samples, frames) : media_service_track_write(track, samples, frames, blocking);
	free(wide);
	return done * frame_bytes;
}

static jint write_array(JNIEnv *env, jlong track, jarray data, jint offset, jint size, jint element_bytes, jint channels, jint encoding,
                        jboolean is_static, jboolean blocking)
{
	// a copy: a blocking write must not pin the array, and the service may wait
	size_t bytes = (size_t)size * element_bytes;
	void *copy = malloc(bytes ? bytes : 1);
	if (!copy)
		abort();
	if (element_bytes == 1)
		(*env)->GetByteArrayRegion(env, data, offset, size, copy);
	else if (element_bytes == 2)
		(*env)->GetShortArrayRegion(env, data, offset, size, copy);
	else
		(*env)->GetFloatArrayRegion(env, data, offset, size, copy);
	jint done = write_frames(track_of(track), copy, (jint)bytes, channels, encoding, is_static, blocking);
	free(copy);
	return done / element_bytes;
}

JNIEXPORT jint JNICALL Java_android_media_AudioTrack_native_1write_1byte(JNIEnv *env, jclass class, jlong track, jbyteArray data, jint offset,
                                                                        jint size, jint channels, jint encoding, jboolean is_static,
                                                                        jboolean blocking)
{
	return write_array(env, track, data, offset, size, 1, channels, encoding, is_static, blocking);
}

JNIEXPORT jint JNICALL Java_android_media_AudioTrack_native_1write_1short(JNIEnv *env, jclass class, jlong track, jshortArray data, jint offset,
                                                                         jint size, jint channels, jboolean is_static, jboolean blocking)
{
	return write_array(env, track, data, offset, size, 2, channels, MEDIA_ENCODING_PCM_16, is_static, blocking);
}

JNIEXPORT jint JNICALL Java_android_media_AudioTrack_native_1write_1float(JNIEnv *env, jclass class, jlong track, jfloatArray data, jint offset,
                                                                         jint size, jint channels, jboolean is_static, jboolean blocking)
{
	return write_array(env, track, data, offset, size, 4, channels, MEDIA_ENCODING_PCM_FLOAT, is_static, blocking);
}

JNIEXPORT jint JNICALL Java_android_media_AudioTrack_native_1write_1native_1bytes(JNIEnv *env, jclass class, jlong track, jobject data,
                                                                                 jint offset, jint size, jint channels, jint encoding,
                                                                                 jboolean is_static, jboolean blocking)
{
	char *base = (*env)->GetDirectBufferAddress(env, data);
	if (!base)
		return -2; // AudioTrack.ERROR_BAD_VALUE
	return write_frames(track_of(track), base + offset, size, channels, encoding, is_static, blocking);
}

JNIEXPORT void JNICALL Java_android_media_AudioTrack_native_1start(JNIEnv *env, jclass class, jlong track)
{
	media_service_track_start(track_of(track));
}

JNIEXPORT void JNICALL Java_android_media_AudioTrack_native_1pause(JNIEnv *env, jclass class, jlong track)
{
	media_service_track_pause(track_of(track));
}

JNIEXPORT void JNICALL Java_android_media_AudioTrack_native_1stop(JNIEnv *env, jclass class, jlong track)
{
	media_service_track_stop(track_of(track));
}

JNIEXPORT void JNICALL Java_android_media_AudioTrack_native_1flush(JNIEnv *env, jclass class, jlong track)
{
	media_service_track_flush(track_of(track));
}

JNIEXPORT jlong JNICALL Java_android_media_AudioTrack_native_1played(JNIEnv *env, jclass class, jlong track)
{
	return (jlong)media_service_track_played(track_of(track));
}

JNIEXPORT jint JNICALL Java_android_media_AudioTrack_native_1frames(JNIEnv *env, jclass class, jlong track)
{
	return media_service_track_frames(track_of(track));
}

JNIEXPORT jboolean JNICALL Java_android_media_AudioTrack_native_1timestamp(JNIEnv *env, jclass class, jlong track, jlongArray stamp)
{
	uint64_t frame;
	int64_t time_ns;
	if (!media_service_track_timestamp(track_of(track), &frame, &time_ns))
		return JNI_FALSE;
	jlong pair[2] = {(jlong)frame, time_ns};
	(*env)->SetLongArrayRegion(env, stamp, 0, 2, pair);
	return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_android_media_AudioTrack_native_1set_1position(JNIEnv *env, jclass class, jlong track, jint position)
{
	return media_service_track_set_position(track_of(track), position);
}

JNIEXPORT jboolean JNICALL Java_android_media_AudioTrack_native_1set_1loop(JNIEnv *env, jclass class, jlong track, jint start, jint end,
                                                                          jint count)
{
	return media_service_track_set_loop(track_of(track), start, end, count);
}

JNIEXPORT void JNICALL Java_android_media_AudioTrack_native_1volume(JNIEnv *env, jclass class, jlong track, jfloat left, jfloat right)
{
	media_service_track_volume(track_of(track), left, right);
}

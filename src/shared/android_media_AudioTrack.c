/*
 * Portions Copyright (C) 2008 The Android Open Source Project, from
 * core/jni/android_media_AudioTrack.cpp at android-security-10.0.0_r75, Apache License 2.0; see
 * licensing/AOSP.md.
 */
#include <stdint.h>
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_media_AudioTrack.h"

#include "app.h"
#include "media_service.h"

#define ENCODING_PCM_8BIT 3 // AudioFormat's; the service takes it as 16-bit
#define ERROR_BAD_VALUE -2  // AudioTrack's

static struct media_track *track_of(jlong track)
{
	return _PTR(track);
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
	return media_service_track_played(track_of(track));
}

JNIEXPORT jint JNICALL Java_android_media_AudioTrack_native_1frames(JNIEnv *env, jclass class, jlong track)
{
	return media_service_track_frames(track_of(track));
}

JNIEXPORT jboolean JNICALL Java_android_media_AudioTrack_native_1timestamp(JNIEnv *env, jclass class, jlong track, jlongArray frame_and_time)
{
	uint64_t frame;
	int64_t time_ns;
	if (!media_service_track_timestamp(track_of(track), &frame, &time_ns))
		return JNI_FALSE;
	(*env)->SetLongArrayRegion(env, frame_and_time, 0, 2, (jlong[]){frame, time_ns});
	return JNI_TRUE;
}

JNIEXPORT void JNICALL Java_android_media_AudioTrack_native_1volume(JNIEnv *env, jclass class, jlong track, jfloat left, jfloat right)
{
	media_service_track_volume(track_of(track), left, right);
}

JNIEXPORT jint JNICALL Java_android_media_AudioTrack_native_1position(JNIEnv *env, jclass class, jlong track)
{
	return media_service_track_position(track_of(track));
}

JNIEXPORT jboolean JNICALL Java_android_media_AudioTrack_native_1set_1position(JNIEnv *env, jclass class, jlong track, jint position)
{
	return media_service_track_set_position(track_of(track), position);
}

JNIEXPORT jboolean JNICALL Java_android_media_AudioTrack_native_1set_1loop(JNIEnv *env, jclass class, jlong track, jint start, jint end, jint count)
{
	return media_service_track_set_loop(track_of(track), start, end, count);
}

static int write_frames(struct media_track *track, const void *data, int frames, bool blocking, bool is_static)
{
	return is_static ? media_service_track_load(track, data, frames) : media_service_track_write(track, data, frames, blocking);
}

/* Copyright (C) 2008 The Android Open Source Project */
// writeToTrack: whole frames only; the answer in bytes
static jint write_bytes(struct media_track *track, const void *data, size_t bytes, int channels, int encoding, bool blocking, bool is_static)
{
	int sample_bytes = encoding == ENCODING_PCM_8BIT ? 1 : encoding == MEDIA_ENCODING_PCM_FLOAT ? 4 : 2;
	int frame_bytes = channels * sample_bytes;
	int frames = (int)(bytes / frame_bytes);
	if (frames == 0)
		return 0;
	if (encoding != ENCODING_PCM_8BIT)
		return write_frames(track, data, frames, blocking, is_static) * frame_bytes;
	size_t samples = (size_t)frames * channels;
	int16_t *wide = malloc(samples * sizeof(*wide));
	if (!wide)
		return ERROR_BAD_VALUE;
	for (size_t i = 0; i < samples; i++)
		wide[i] = (int16_t)((((const uint8_t *)data)[i] - 128) * 256);
	int done = write_frames(track, wide, frames, blocking, is_static);
	free(wide);
	return done * frame_bytes;
}

static jint write_array(JNIEnv *env, jlong track, jarray data, jint offset, jint size, jint element_bytes, jint channels, jint encoding,
                        jboolean blocking, jboolean is_static)
{
	if (size == 0)
		return 0;
	// a copy: a blocking write must not pin the array
	size_t bytes = (size_t)size * element_bytes;
	void *copy = malloc(bytes);
	if (!copy)
		return ERROR_BAD_VALUE;
	if (element_bytes == 1)
		(*env)->GetByteArrayRegion(env, data, offset, size, copy);
	else if (element_bytes == 2)
		(*env)->GetShortArrayRegion(env, data, offset, size, copy);
	else
		(*env)->GetFloatArrayRegion(env, data, offset, size, copy);
	jint done = write_bytes(track_of(track), copy, bytes, channels, encoding, blocking, is_static);
	free(copy);
	return done > 0 ? done / element_bytes : done;
}

JNIEXPORT jint JNICALL Java_android_media_AudioTrack_native_1write_1byte(JNIEnv *env, jclass class, jlong track, jbyteArray data, jint offset,
                                                                         jint size, jint channels, jint encoding, jboolean blocking,
                                                                         jboolean is_static)
{
	return write_array(env, track, data, offset, size, 1, channels, encoding, blocking, is_static);
}

JNIEXPORT jint JNICALL Java_android_media_AudioTrack_native_1write_1short(JNIEnv *env, jclass class, jlong track, jshortArray data, jint offset,
                                                                          jint size, jint channels, jint encoding, jboolean blocking,
                                                                          jboolean is_static)
{
	return write_array(env, track, data, offset, size, 2, channels, encoding, blocking, is_static);
}

JNIEXPORT jint JNICALL Java_android_media_AudioTrack_native_1write_1float(JNIEnv *env, jclass class, jlong track, jfloatArray data, jint offset,
                                                                          jint size, jint channels, jint encoding, jboolean blocking,
                                                                          jboolean is_static)
{
	return write_array(env, track, data, offset, size, 4, channels, encoding, blocking, is_static);
}

JNIEXPORT jint JNICALL Java_android_media_AudioTrack_native_1write_1direct(JNIEnv *env, jclass class, jlong track, jobject data, jint offset,
                                                                           jint size, jint channels, jint encoding, jboolean blocking,
                                                                           jboolean is_static)
{
	const char *base = (*env)->GetDirectBufferAddress(env, data);
	if (!base)
		return ERROR_BAD_VALUE;
	return write_bytes(track_of(track), base + offset, size, channels, encoding, blocking, is_static);
}

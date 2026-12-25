/* SPDX-License-Identifier: MIT */
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_media_AudioManager.h"

#include "media_hooks.h"

JNIEXPORT jfloat JNICALL Java_android_media_AudioManager_nativeVolume(JNIEnv *env, jclass class)
{
	return atl_media_volume_get();
}

JNIEXPORT void JNICALL Java_android_media_AudioManager_nativeSetVolume(JNIEnv *env, jclass class, jfloat level)
{
	atl_media_volume_set(level);
}

JNIEXPORT jint JNICALL Java_android_media_AudioManager_nativeOutputRate(JNIEnv *env, jclass class)
{
	return atl_media_out_rate();
}

JNIEXPORT jint JNICALL Java_android_media_AudioManager_nativeOutputFramesPerBuffer(JNIEnv *env, jclass class)
{
	return atl_media_out_frames_per_buffer();
}

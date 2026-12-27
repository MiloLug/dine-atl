/* SPDX-License-Identifier: MIT */
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_media_SoundPool.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "app.h"
#include "media_service.h"

_Static_assert(android_media_SoundPool_STATE_LOADING == MEDIA_SERVICE_SOUND_LOADING && android_media_SoundPool_STATE_LOADED == MEDIA_SERVICE_SOUND_LOADED,
               "SoundPool.STATE_* are the service's");

JNIEXPORT jlong JNICALL Java_android_media_SoundPool_native_1load(JNIEnv *env, jclass class, jstring path, jlong key)
{
	char *path_utf8 = jstring_to_utf8(env, path);
	if (!path_utf8 && (*env)->ExceptionCheck(env))
		return 0;
	struct media_service_sound *sound = path_utf8 ? media_service_sound_load(atl_app_current(), path_utf8, key) : NULL;
	free(path_utf8);
	return _INTPTR(sound);
}

JNIEXPORT jint JNICALL Java_android_media_SoundPool_native_1state(JNIEnv *env, jclass class, jlong sound)
{
	return media_service_sound_state(_PTR(sound));
}

JNIEXPORT void JNICALL Java_android_media_SoundPool_native_1unload(JNIEnv *env, jclass class, jlong sound)
{
	media_service_sound_unload(_PTR(sound));
}

JNIEXPORT jlong JNICALL Java_android_media_SoundPool_native_1play(JNIEnv *env, jclass class, jlong sound, jfloat left, jfloat right,
                                                                 jint loops, jfloat rate)
{
	return _INTPTR(media_service_voice_play(_PTR(sound), left, right, loops, rate));
}

JNIEXPORT void JNICALL Java_android_media_SoundPool_native_1stop(JNIEnv *env, jclass class, jlong voice)
{
	media_service_voice_stop(_PTR(voice));
}

JNIEXPORT void JNICALL Java_android_media_SoundPool_native_1pause(JNIEnv *env, jclass class, jlong voice)
{
	media_service_voice_pause(_PTR(voice));
}

JNIEXPORT void JNICALL Java_android_media_SoundPool_native_1resume(JNIEnv *env, jclass class, jlong voice)
{
	media_service_voice_resume(_PTR(voice));
}

JNIEXPORT void JNICALL Java_android_media_SoundPool_native_1gain(JNIEnv *env, jclass class, jlong voice, jfloat left, jfloat right)
{
	media_service_voice_gain(_PTR(voice), left, right);
}

JNIEXPORT void JNICALL Java_android_media_SoundPool_native_1rate(JNIEnv *env, jclass class, jlong voice, jfloat rate)
{
	media_service_voice_rate(_PTR(voice), rate);
}

JNIEXPORT void JNICALL Java_android_media_SoundPool_native_1loops(JNIEnv *env, jclass class, jlong voice, jint loops)
{
	media_service_voice_loops(_PTR(voice), loops);
}

JNIEXPORT jboolean JNICALL Java_android_media_SoundPool_native_1active(JNIEnv *env, jclass class, jlong voice)
{
	return media_service_voice_active(_PTR(voice));
}

void media_service_sound_loaded(struct atl_app *app, uint64_t key, bool ok)
{
	JNIEnv *env = get_jni_env();
	jc_SoundPool_hostLoaded(env, (jlong)key, (jboolean)ok);
	exit_on_exception(env);
}

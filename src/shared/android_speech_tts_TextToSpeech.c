/* SPDX-License-Identifier: MIT */
#include <stdio.h>
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_speech_tts_TextToSpeech.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "app.h"
#include "speech_service.h"

JNIEXPORT jlong JNICALL Java_android_speech_tts_TextToSpeech_nativeOpen(JNIEnv *env, jclass class, jobject self, jobject context)
{
	struct atl_app *app = atl_app_of(env, context);
	if (!app)
		return 0;
	jobject object = _REF(self);
	struct speech_client *client = speech_service_open(app, object);
	if (!client)
		_UNREF(object);
	return _INTPTR(client);
}

JNIEXPORT void JNICALL Java_android_speech_tts_TextToSpeech_nativeShutdown(JNIEnv *env, jclass class, jlong client)
{
	speech_service_close(_PTR(client));
}

JNIEXPORT jboolean JNICALL Java_android_speech_tts_TextToSpeech_nativeSpeak(JNIEnv *env, jclass class, jlong client, jstring text,
                                                                            jint mode, jstring id, jstring voice, jint rate, jint pitch,
                                                                            jfloat volume)
{
	char *text_utf8 = jstring_to_utf8(env, text);
	char *id_utf8 = jstring_to_utf8(env, id);
	char *voice_utf8 = jstring_to_utf8(env, voice);
	if ((*env)->ExceptionCheck(env)) {
		free(text_utf8);
		free(id_utf8);
		free(voice_utf8);
		return false;
	}
	struct media_speech_params params = {voice_utf8, rate, pitch, volume};
	bool queued = speech_service_speak(_PTR(client), text_utf8, mode, id_utf8, &params);
	free(text_utf8);
	free(id_utf8);
	free(voice_utf8);
	return queued;
}

JNIEXPORT jboolean JNICALL Java_android_speech_tts_TextToSpeech_nativeSilence(JNIEnv *env, jclass class, jlong client, jlong duration_ms,
                                                                              jint mode, jstring id)
{
	char *id_utf8 = jstring_to_utf8(env, id);
	if (!id_utf8 && (*env)->ExceptionCheck(env))
		return false;
	bool queued = speech_service_silence(_PTR(client), duration_ms, mode, id_utf8);
	free(id_utf8);
	return queued;
}

JNIEXPORT jboolean JNICALL Java_android_speech_tts_TextToSpeech_nativeStop(JNIEnv *env, jclass class, jlong client)
{
	return speech_service_stop(_PTR(client));
}

JNIEXPORT jboolean JNICALL Java_android_speech_tts_TextToSpeech_nativeIsSpeaking(JNIEnv *env, jclass class, jlong client)
{
	return speech_service_speaking(_PTR(client));
}

static void set_string(JNIEnv *env, jobjectArray array, int i, const char *utf8)
{
	if ((*env)->ExceptionCheck(env)) // an OutOfMemoryError
		return;
	jstring string = utf8_to_jstring(env, utf8);
	if (!string)
		return;
	(*env)->SetObjectArrayElement(env, array, i, string);
	(*env)->DeleteLocalRef(env, string);
}

JNIEXPORT jobjectArray JNICALL Java_android_speech_tts_TextToSpeech_nativeVoices(JNIEnv *env, jclass class, jlong client)
{
	struct media_speech_voice *voices;
	int n = speech_service_voices(_PTR(client), &voices);
	jobjectArray array = (*env)->NewObjectArray(env, n * 4, jc_class(env, JC_CLASS_String), NULL);
	for (int i = 0; array && i < n; i++) {
		char quality[16];
		snprintf(quality, sizeof(quality), "%d", voices[i].quality);
		set_string(env, array, i * 4, voices[i].id);
		set_string(env, array, i * 4 + 1, voices[i].language);
		set_string(env, array, i * 4 + 2, quality);
		set_string(env, array, i * 4 + 3, voices[i].preferred ? "1" : "0");
	}
	speech_service_free_voices(voices, n);
	return array;
}

void speech_object_free(void *object)
{
	JNIEnv *env = get_jni_env();
	_UNREF(object);
}

void *speech_object_dup(void *object)
{
	JNIEnv *env = get_jni_env();
	return (*env)->NewLocalRef(env, object);
}

void speech_object_init(void *object, bool ok)
{
	JNIEnv *env = get_jni_env();
	jc_TextToSpeech_hostInit(env, object, ok);
	exit_on_exception(env);
	(*env)->DeleteLocalRef(env, object);
}

// AOSP's come in a oneway binder call, which logs what a listener throws and goes on
void speech_object_event(void *object, enum speech_event event, const char *id, int arg)
{
	JNIEnv *env = get_jni_env();
	jstring id_string = utf8_to_jstring(env, id);
	if (!(*env)->ExceptionCheck(env))
		jc_TextToSpeech_hostEvent(env, object, event, id_string, arg);
	clear_app_exception(env);
	(*env)->DeleteLocalRef(env, id_string);
	(*env)->DeleteLocalRef(env, object);
}

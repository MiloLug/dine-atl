/* SPDX-License-Identifier: MIT */
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLAudioFocus.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "app.h"
#include "media_focus.h"
#include "media_hooks.h"
#include "media_player_service.h"
#include "media_service.h"

JNIEXPORT void JNICALL Java_android_atl_ATLAudioFocus_nativeJoin(JNIEnv *env, jclass class, jlong app)
{
	if (app)
		media_focus_join(_PTR(app));
}

JNIEXPORT jintArray JNICALL Java_android_atl_ATLAudioFocus_nativeTakeHostEvents(JNIEnv *env, jclass class)
{
	int n;
	int *events = media_focus_take(&n);
	jintArray array = (*env)->NewIntArray(env, n);
	if (array && n)
		(*env)->SetIntArrayRegion(env, array, 0, n, events);
	free(events);
	return array;
}

JNIEXPORT void JNICALL Java_android_atl_ATLAudioFocus_nativeSession(JNIEnv *env, jclass class, jint policy, jboolean recording)
{
	atl_media_session_set(policy, recording);
}

JNIEXPORT jint JNICALL Java_android_atl_ATLAudioFocus_nativeTakeOver(JNIEnv *env, jclass class, jint policy, jboolean recording)
{
	return atl_media_session_try(policy, recording);
}

JNIEXPORT void JNICALL Java_android_atl_ATLAudioFocus_nativeDuck(JNIEnv *env, jclass class, jlong app, jfloat factor)
{
	if (!app)
		return;
	media_service_app_duck(_PTR(app), factor);
	media_player_service_app_duck(_PTR(app));
}

void media_focus_deliver(struct atl_app *app)
{
	JNIEnv *env = get_jni_env();
	jc_ATLAudioFocus_hostChanged(env);
	exit_on_exception(env);
}

static void at(struct atl_app *app, const char *what)
{
	atl_end_at(app, ATL_END_CLEANUP, what);
}

static void after_app(JNIEnv *env)
{
#if ATL_ONE_PROCESS // no app's thread, and the others go on, also when this app left the heap full
	clear_app_exception(env);
#else
	exit_on_exception(env);
#endif
}

void media_java_app_end(struct atl_app *app)
{
	media_focus_app_end(app);
	if (!app->record)
		return; // Java never saw it; a null app in ATLAudioFocus names the host
	JNIEnv *env = get_jni_env();
	at(app, "AudioTrack");
	jc_AudioTrack_atlAppEnded(env, app->record);
	after_app(env);
	at(app, "MediaCodec");
	jc_MediaCodec_atlAppEnded(env, app->record);
	after_app(env);
	at(app, "Ringtone");
	jc_Ringtone_atlAppEnded(env, app->record);
	after_app(env);
	at(app, "SoundPool");
	jc_SoundPool_atlAppEnded(env, app->record);
	after_app(env);
	at(app, "ATLMediaSource");
	jc_ATLMediaSource_appEnded(env, app->record);
	after_app(env);
	at(app, "ATLAudioFocus");
	jc_ATLAudioFocus_appEnded(env, app->record);
	after_app(env);
}

#ifdef ATL_TEST_HOOKS
JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_mediaHostEvent(JNIEnv *env, jclass class, jboolean began, jboolean should_resume, jint gain)
{
	media_focus_host_event(began, should_resume, gain);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_setMediaActivation(JNIEnv *env, jclass class, jint answer)
{
	atl_test_media_activation(answer);
}

JNIEXPORT jint JNICALL Java_android_atl_ATLTestHooks_mediaSession(JNIEnv *env, jclass class)
{
	return atl_test_media_session();
}

JNIEXPORT jint JNICALL Java_android_atl_ATLTestHooks_mediaSessionSets(JNIEnv *env, jclass class)
{
	return atl_test_media_session_sets();
}

JNIEXPORT jfloat JNICALL Java_android_atl_ATLTestHooks_mediaDuck(JNIEnv *env, jclass class)
{
	struct atl_app *app = atl_app_current();
	return app ? media_service_app_duck_factor(app) : 1;
}
#endif

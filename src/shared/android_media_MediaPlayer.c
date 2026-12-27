/*
 * Portions Copyright (C) 2007 The Android Open Source Project, from frameworks/base
 * media/jni/android_media_MediaPlayer.cpp at android-16.0.0_r4, Apache License 2.0; see
 * licensing/AOSP.md.
 */
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_media_MediaPlayer.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "app.h"
#include "device_delivery.h"
#include "media_player_service.h"

_Static_assert(android_media_MediaPlayer_MEDIA_PREPARED == MEDIA_PLAYER_MSG_PREPARED &&
               android_media_MediaPlayer_MEDIA_PLAYBACK_COMPLETE == MEDIA_PLAYER_MSG_COMPLETE &&
               android_media_MediaPlayer_MEDIA_BUFFERING_UPDATE == MEDIA_PLAYER_MSG_BUFFERING &&
               android_media_MediaPlayer_MEDIA_SEEK_COMPLETE == MEDIA_PLAYER_MSG_SEEK_COMPLETE &&
               android_media_MediaPlayer_MEDIA_ERROR == MEDIA_PLAYER_MSG_ERROR && android_media_MediaPlayer_MEDIA_INFO == MEDIA_PLAYER_MSG_INFO,
               "MediaPlayer.MEDIA_* are the service's messages");
_Static_assert(android_media_MediaPlayer_STATE_IDLE == MEDIA_PLAYER_STATE_IDLE && android_media_MediaPlayer_STATE_ERROR == MEDIA_PLAYER_STATE_ERROR &&
               android_media_MediaPlayer_STATE_PREPARED == MEDIA_PLAYER_STATE_PREPARED &&
               android_media_MediaPlayer_STATE_STARTED == MEDIA_PLAYER_STATE_STARTED &&
               android_media_MediaPlayer_STATE_PAUSED == MEDIA_PLAYER_STATE_PAUSED &&
               android_media_MediaPlayer_STATE_STOPPED == MEDIA_PLAYER_STATE_STOPPED &&
               android_media_MediaPlayer_STATE_COMPLETE == MEDIA_PLAYER_STATE_COMPLETE,
               "MediaPlayer.STATE_* are the service's");

/* A MediaPlayer's player (its mNativeContext): the service signals the delivery thread, which calls
 * MediaPlayer.postEvents. */
struct java_player {
	struct atl_device_delivery_job job;
	struct media_service_player *player;
	jobject weak; // MediaPlayer's WeakReference to itself
};

#define APP_ENDED (-1) // mNativeContext of one made after its app's end: its calls do nothing

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER; // the mNativeContexts

static void post_events(JNIEnv *env, struct atl_device_delivery_job *job)
{
	jc_MediaPlayer_postEvents(env, ((struct java_player *)job)->weak);
}

static void free_java_player(JNIEnv *env, struct atl_device_delivery_job *job, bool in_app)
{
	struct java_player *java_player = (struct java_player *)job;
	_UNREF(java_player->weak);
	free(java_player);
}

static void signal_events(void *data)
{
	atl_device_delivery_signal(&((struct java_player *)data)->job);
}

// held, the caller's to drop; NULL: released (*released) or its app ended
static struct media_service_player *peek_player(JNIEnv *env, jobject this, bool *released)
{
	struct media_service_player *player = NULL;
	pthread_mutex_lock(&lock);
	jlong context = jc_get_MediaPlayer_mNativeContext(env, this);
	*released = context == 0;
	if (context && context != APP_ENDED) {
		player = ((struct java_player *)_PTR(context))->player;
		media_player_service_hold(player);
	}
	pthread_mutex_unlock(&lock);
	return player;
}

// NULL: nothing to do, with an IllegalStateException pending when it is released
static struct media_service_player *get_player(JNIEnv *env, jobject this)
{
	bool released;
	struct media_service_player *player = peek_player(env, this, &released);
	if (released)
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IllegalStateException), NULL);
	return player;
}

/* Copyright (C) 2007 The Android Open Source Project */
// process_media_player_call without an exception: a failed status is a MEDIA_ERROR event
static void post_status(struct media_service_player *player, int status)
{
	if (status != MEDIA_PLAYER_OK)
		media_player_service_error(player, status);
	media_player_service_drop(player);
}

// process_media_player_call with one; failure is its text for an IOException
static void throw_status(JNIEnv *env, struct media_service_player *player, int status, const char *failure)
{
	media_player_service_drop(player);
	if (status == MEDIA_PLAYER_INVALID_OPERATION) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IllegalStateException), NULL);
	} else if (status == MEDIA_PLAYER_BAD_VALUE) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IllegalArgumentException), NULL);
	} else if (status != MEDIA_PLAYER_OK) {
		char message[64];
		snprintf(message, sizeof(message), "%s: status=0x%X", failure, (unsigned)status);
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IOException), message);
	}
}

JNIEXPORT void JNICALL Java_android_media_MediaPlayer_native_1setup(JNIEnv *env, jobject this, jobject weak)
{
	struct java_player *java_player = calloc(1, sizeof(*java_player));
	if (!java_player)
		abort();
	atl_device_delivery_init(&java_player->job, NULL, post_events);
	java_player->weak = _REF(weak);
	java_player->player = media_player_service_create(atl_app_current(), signal_events, java_player);
	if (!java_player->player) {
		_UNREF(java_player->weak);
		free(java_player);
		jc_set_MediaPlayer_mNativeContext(env, this, APP_ENDED);
		return;
	}
	jc_set_MediaPlayer_mNativeContext(env, this, _INTPTR(java_player));
}

JNIEXPORT void JNICALL Java_android_media_MediaPlayer_native_1release(JNIEnv *env, jobject this)
{
	pthread_mutex_lock(&lock);
	jlong context = jc_get_MediaPlayer_mNativeContext(env, this);
	jc_set_MediaPlayer_mNativeContext(env, this, 0);
	pthread_mutex_unlock(&lock);
	if (!context || context == APP_ENDED)
		return;
	struct java_player *java_player = _PTR(context);
	media_player_service_release(java_player->player);
	atl_device_delivery_free(&java_player->job, free_java_player);
}

JNIEXPORT void JNICALL Java_android_media_MediaPlayer_native_1setDataSource(JNIEnv *env, jobject this)
{
	struct media_service_player *player = get_player(env, this);
	if (player)
		throw_status(env, player, media_player_service_set_source(player), "setDataSource failed.");
}

JNIEXPORT jboolean JNICALL Java_android_media_MediaPlayer_native_1prepare(JNIEnv *env, jobject this, jboolean sync, jlongArray prepare_array)
{
	struct media_service_player *player = get_player(env, this);
	if (!player)
		return false;
	uint64_t prepare;
	bool wants_source;
	int status = media_player_service_prepare(player, sync, &prepare, &wants_source);
	(*env)->SetLongArrayRegion(env, prepare_array, 0, 1, &(jlong){(jlong)prepare});
	throw_status(env, player, status, "Prepare failed.");
	return wants_source;
}

JNIEXPORT jboolean JNICALL Java_android_media_MediaPlayer_native_1open(JNIEnv *env, jobject this, jlong prepare, jstring path, jstring user_agent,
                                                                       jobjectArray cookies)
{
	bool released;
	struct media_service_player *player = peek_player(env, this, &released);
	if (!player)
		return false;
	int n = cookies ? (*env)->GetArrayLength(env, cookies) : 0;
	char **cookies_utf8 = calloc(n + 1, sizeof(*cookies_utf8));
	if (!cookies_utf8)
		abort();
	for (int i = 0; i < n && !(*env)->ExceptionCheck(env); i++) {
		jstring cookie = (*env)->GetObjectArrayElement(env, cookies, i);
		cookies_utf8[i] = jstring_to_utf8(env, cookie);
		(*env)->DeleteLocalRef(env, cookie);
	}
	char *path_utf8 = jstring_to_utf8(env, path);
	char *user_agent_utf8 = jstring_to_utf8(env, user_agent);
	struct media_player_source source = {path_utf8, user_agent_utf8, n ? (const char *const *)cookies_utf8 : NULL};
	bool opened = !(*env)->ExceptionCheck(env) && media_player_service_open(player, (uint64_t)prepare, path_utf8 ? &source : NULL);
	media_player_service_drop(player);
	free(path_utf8);
	free(user_agent_utf8);
	for (int i = 0; i < n; i++)
		free(cookies_utf8[i]);
	free(cookies_utf8);
	return opened;
}

JNIEXPORT void JNICALL Java_android_media_MediaPlayer_native_1wait(JNIEnv *env, jobject this, jlong prepare)
{
	bool released;
	struct media_service_player *player = peek_player(env, this, &released);
	if (player)
		throw_status(env, player, media_player_service_wait(player, (uint64_t)prepare), "Prepare failed.");
	else
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IOException), "Prepare failed.");
}

JNIEXPORT void JNICALL Java_android_media_MediaPlayer_native_1start(JNIEnv *env, jobject this)
{
	struct media_service_player *player = get_player(env, this);
	if (player)
		post_status(player, media_player_service_start(player));
}

JNIEXPORT void JNICALL Java_android_media_MediaPlayer_native_1stop(JNIEnv *env, jobject this)
{
	struct media_service_player *player = get_player(env, this);
	if (player)
		post_status(player, media_player_service_stop(player));
}

JNIEXPORT void JNICALL Java_android_media_MediaPlayer_native_1pause(JNIEnv *env, jobject this)
{
	struct media_service_player *player = get_player(env, this);
	if (player)
		post_status(player, media_player_service_pause(player));
}

JNIEXPORT jboolean JNICALL Java_android_media_MediaPlayer_native_1isPlaying(JNIEnv *env, jobject this)
{
	struct media_service_player *player = get_player(env, this);
	if (!player)
		return false;
	bool playing = media_player_service_playing(player);
	media_player_service_drop(player);
	return playing;
}

JNIEXPORT void JNICALL Java_android_media_MediaPlayer_native_1seekTo(JNIEnv *env, jobject this, jint ms, jint mode)
{
	struct media_service_player *player = get_player(env, this);
	if (player)
		post_status(player, media_player_service_seek(player, ms, mode));
}

JNIEXPORT jint JNICALL Java_android_media_MediaPlayer_native_1getCurrentPosition(JNIEnv *env, jobject this)
{
	struct media_service_player *player = get_player(env, this);
	if (!player)
		return 0;
	int ms;
	post_status(player, media_player_service_position(player, &ms));
	return ms;
}

JNIEXPORT jint JNICALL Java_android_media_MediaPlayer_getDuration(JNIEnv *env, jobject this)
{
	struct media_service_player *player = get_player(env, this);
	if (!player)
		return 0;
	int ms;
	post_status(player, media_player_service_duration(player, &ms));
	return ms;
}

JNIEXPORT void JNICALL Java_android_media_MediaPlayer_native_1reset(JNIEnv *env, jobject this)
{
	struct media_service_player *player = get_player(env, this);
	if (player)
		post_status(player, media_player_service_reset(player));
}

JNIEXPORT void JNICALL Java_android_media_MediaPlayer_native_1setSpeed(JNIEnv *env, jobject this, jfloat speed, jfloat pitch)
{
	struct media_service_player *player = get_player(env, this);
	if (player)
		throw_status(env, player, media_player_service_set_speed(player, speed, pitch), "unexpected error");
}

JNIEXPORT jfloat JNICALL Java_android_media_MediaPlayer_native_1getSpeed(JNIEnv *env, jobject this)
{
	struct media_service_player *player = get_player(env, this);
	if (!player)
		return 0;
	float speed;
	throw_status(env, player, media_player_service_speed(player, &speed), "unexpected error");
	return speed;
}

JNIEXPORT void JNICALL Java_android_media_MediaPlayer_setLooping(JNIEnv *env, jobject this, jboolean looping)
{
	struct media_service_player *player = get_player(env, this);
	if (!player)
		return;
	media_player_service_set_looping(player, looping);
	media_player_service_drop(player);
}

JNIEXPORT jboolean JNICALL Java_android_media_MediaPlayer_isLooping(JNIEnv *env, jobject this)
{
	struct media_service_player *player = get_player(env, this);
	if (!player)
		return false;
	bool looping = media_player_service_looping(player);
	media_player_service_drop(player);
	return looping;
}

JNIEXPORT void JNICALL Java_android_media_MediaPlayer_setVolume(JNIEnv *env, jobject this, jfloat left, jfloat right)
{
	struct media_service_player *player = get_player(env, this);
	if (!player)
		return;
	media_player_service_volume(player, left, right);
	media_player_service_drop(player);
}

JNIEXPORT void JNICALL Java_android_media_MediaPlayer_setNextMediaPlayer(JNIEnv *env, jobject this, jobject next_object)
{
	struct media_service_player *player = get_player(env, this);
	if (!player)
		return;
	struct media_service_player *next = NULL;
	if (next_object) {
		next = get_player(env, next_object);
		if (!next) {
			media_player_service_drop(player);
			return;
		}
	}
	if (next == player) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IllegalArgumentException), "Next player can't be self");
		media_player_service_drop(player);
	} else {
		int status = media_player_service_set_next(player, next);
		// AOSP throws IllegalArgumentException for the statuses that aren't IllegalStateException
		throw_status(env, player, status == MEDIA_PLAYER_NO_INIT ? MEDIA_PLAYER_BAD_VALUE : status, "setNextMediaPlayer failed.");
	}
	if (next)
		media_player_service_drop(next);
}

JNIEXPORT jint JNICALL Java_android_media_MediaPlayer_native_1getState(JNIEnv *env, jobject this)
{
	struct media_service_player *player = get_player(env, this);
	if (!player)
		return MEDIA_PLAYER_STATE_IDLE;
	enum media_player_state state = media_player_service_state(player);
	media_player_service_drop(player);
	return state;
}

JNIEXPORT void JNICALL Java_android_media_MediaPlayer_native_1error(JNIEnv *env, jobject this, jint status)
{
	struct media_service_player *player = get_player(env, this);
	if (player)
		post_status(player, status);
}

JNIEXPORT jboolean JNICALL Java_android_media_MediaPlayer_native_1next(JNIEnv *env, jobject this, jintArray event)
{
	bool released;
	struct media_service_player *player = peek_player(env, this, &released);
	if (!player)
		return false;
	struct media_player_message message;
	bool more = media_player_service_next(player, &message);
	media_player_service_drop(player);
	if (more)
		(*env)->SetIntArrayRegion(env, event, 0, 3, (jint[]){message.what, message.arg1, message.arg2});
	return more;
}

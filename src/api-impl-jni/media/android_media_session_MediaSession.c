/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdlib.h>

#include "../defines.h"
#include "../generated_headers/android_media_session_MediaSession.h"
#include "../util.h"
#include "src/shared/upcall.h"
#include "jni_calls.h"

#include "mpris-dbus.h"

// PlaybackState.STATE_*
enum {
	STATE_NONE = 0,
	STATE_STOPPED = 1,
	STATE_PAUSED = 2,
	STATE_PLAYING = 3,
	STATE_ERROR = 7,
};
// PlaybackState.ACTION_*
enum {
	ACTION_PAUSE = 1 << 1,
	ACTION_PLAY = 1 << 2,
	ACTION_SKIP_TO_PREVIOUS = 1 << 4,
	ACTION_SKIP_TO_NEXT = 1 << 5,
	ACTION_SEEK_TO = 1 << 8,
	ACTION_PLAY_PAUSE = 1 << 9,
};

MediaPlayer2Player *mpris_player; // android_app_NotificationManager.c exports it

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER; // the rest; no JNI call that runs Java under it
static struct {
	int state;
	jlong actions;
	jlong position, updated; // ms, updated on atl_elapsed_ns's clock
} playback;
static char *track[3]; // title, artist, art URL
static char *track_id;
static jobject callback; // a global ref

static jlong now_ms(void)
{
	return atl_elapsed_ns() / 1000000;
}

// under the lock
static jlong place_ms(void)
{
	jlong place = playback.position;
	if (playback.state == STATE_PLAYING && playback.updated > 0)
		place += now_ms() - playback.updated;
	return MAX(place, 0);
}

// The generated skeleton answers Position with the value last set, and clients poll it.
typedef MediaPlayer2PlayerSkeleton AtlMprisPlayer;
typedef MediaPlayer2PlayerSkeletonClass AtlMprisPlayerClass;
G_DEFINE_TYPE(AtlMprisPlayer, atl_mpris_player, TYPE_MEDIA_PLAYER2_PLAYER_SKELETON)

enum { PROP_POSITION = 1 };

static void get_property(GObject *object, guint id, GValue *value, GParamSpec *pspec)
{
	pthread_mutex_lock(&lock);
	g_value_set_int64(value, place_ms() * 1000);
	pthread_mutex_unlock(&lock);
}

// GObject wants one, as the skeleton's property is writable; the place is playback's alone
static void set_property(GObject *object, guint id, const GValue *value, GParamSpec *pspec)
{
}

static void atl_mpris_player_class_init(AtlMprisPlayerClass *class)
{
	G_OBJECT_CLASS(class)->get_property = get_property;
	G_OBJECT_CLASS(class)->set_property = set_property;
	g_object_class_override_property(G_OBJECT_CLASS(class), PROP_POSITION, "position");
}

static void atl_mpris_player_init(AtlMprisPlayer *player)
{
}

static bool can(jlong actions)
{
	pthread_mutex_lock(&lock);
	bool can = playback.actions & actions;
	pthread_mutex_unlock(&lock);
	return can;
}

// a local ref, or NULL
static jobject current_callback(JNIEnv *env)
{
	pthread_mutex_lock(&lock);
	jobject current = callback ? (*env)->NewLocalRef(env, callback) : NULL;
	pthread_mutex_unlock(&lock);
	return current;
}

static void call(void (*method)(JNIEnv *env, jobject callback))
{
	JNIEnv *env = get_jni_env();
	jobject current = current_callback(env);
	if (!current)
		return;
	method(env, current);
	clear_app_exception(env);
	(*env)->DeleteLocalRef(env, current);
}

static void seek_to(jlong ms)
{
	JNIEnv *env = get_jni_env();
	jobject current = current_callback(env);
	if (!current)
		return;
	jc_MediaSession_Callback_onSeekTo(env, current, ms);
	clear_app_exception(env);
	(*env)->DeleteLocalRef(env, current);
}

static gboolean on_play(MediaPlayer2Player *player, GDBusMethodInvocation *invocation, gpointer data)
{
	if (can(ACTION_PLAY | ACTION_PLAY_PAUSE))
		call(jc_MediaSession_Callback_onPlay);
	media_player2_player_complete_play(player, invocation);
	return TRUE;
}

static gboolean on_pause(MediaPlayer2Player *player, GDBusMethodInvocation *invocation, gpointer data)
{
	if (can(ACTION_PAUSE | ACTION_PLAY_PAUSE))
		call(jc_MediaSession_Callback_onPause);
	media_player2_player_complete_pause(player, invocation);
	return TRUE;
}

static bool active(int state)
{
	return state != STATE_NONE && state != STATE_STOPPED && state != STATE_PAUSED && state != STATE_ERROR;
}

static gboolean on_play_pause(MediaPlayer2Player *player, GDBusMethodInvocation *invocation, gpointer data)
{
	pthread_mutex_lock(&lock);
	bool pause = active(playback.state);
	pthread_mutex_unlock(&lock);
	if (!can(ACTION_PLAY_PAUSE | (pause ? ACTION_PAUSE : ACTION_PLAY))) {
		g_dbus_method_invocation_return_error(invocation, G_DBUS_ERROR, G_DBUS_ERROR_NOT_SUPPORTED,
		                                      "The app can't %s now", pause ? "pause" : "play");
		return TRUE;
	}
	call(pause ? jc_MediaSession_Callback_onPause : jc_MediaSession_Callback_onPlay);
	media_player2_player_complete_play_pause(player, invocation);
	return TRUE;
}

static gboolean on_next(MediaPlayer2Player *player, GDBusMethodInvocation *invocation, gpointer data)
{
	if (can(ACTION_SKIP_TO_NEXT))
		call(jc_MediaSession_Callback_onSkipToNext);
	media_player2_player_complete_next(player, invocation);
	return TRUE;
}

static gboolean on_previous(MediaPlayer2Player *player, GDBusMethodInvocation *invocation, gpointer data)
{
	if (can(ACTION_SKIP_TO_PREVIOUS))
		call(jc_MediaSession_Callback_onSkipToPrevious);
	media_player2_player_complete_previous(player, invocation);
	return TRUE;
}

static gboolean on_seek(MediaPlayer2Player *player, GDBusMethodInvocation *invocation, gint64 offset_us, gpointer data)
{
	pthread_mutex_lock(&lock);
	jlong place = place_ms();
	pthread_mutex_unlock(&lock);
	if (can(ACTION_SEEK_TO))
		seek_to(MAX(place + offset_us / 1000, 0));
	media_player2_player_complete_seek(player, invocation);
	return TRUE;
}

static gboolean on_set_position(MediaPlayer2Player *player, GDBusMethodInvocation *invocation, const char *id,
                                gint64 position_us, gpointer data)
{
	pthread_mutex_lock(&lock);
	bool current = !g_strcmp0(id, track_id);
	pthread_mutex_unlock(&lock);
	if (current && position_us >= 0 && can(ACTION_SEEK_TO))
		seek_to(position_us / 1000);
	media_player2_player_complete_set_position(player, invocation);
	return TRUE;
}

static MediaPlayer2Player *new_player(void)
{
	MediaPlayer2Player *player = g_object_new(atl_mpris_player_get_type(), NULL);
	g_signal_connect(player, "handle-play", G_CALLBACK(on_play), NULL);
	g_signal_connect(player, "handle-pause", G_CALLBACK(on_pause), NULL);
	g_signal_connect(player, "handle-play-pause", G_CALLBACK(on_play_pause), NULL);
	g_signal_connect(player, "handle-next", G_CALLBACK(on_next), NULL);
	g_signal_connect(player, "handle-previous", G_CALLBACK(on_previous), NULL);
	g_signal_connect(player, "handle-seek", G_CALLBACK(on_seek), NULL);
	g_signal_connect(player, "handle-set-position", G_CALLBACK(on_set_position), NULL);
	media_player2_player_set_can_control(player, TRUE);
	return player;
}

// under the lock; takes texts. Another track gets another id, which ends a late SetPosition for the one before.
static void set_track(MediaPlayer2Player *player, char *texts[3])
{
	static unsigned tracks;
	bool same = track_id;
	for (int i = 0; i < 3; i++) {
		same = same && !g_strcmp0(track[i], texts[i]);
		free(track[i]);
		track[i] = texts[i];
	}
	if (same)
		return;
	g_free(track_id);
	track_id = g_strdup_printf("/dev/dine/track/%u", ++tracks);

	GVariantBuilder metadata;
	g_variant_builder_init(&metadata, G_VARIANT_TYPE_VARDICT);
	g_variant_builder_add(&metadata, "{sv}", "mpris:trackid", g_variant_new_object_path(track_id));
	if (track[0])
		g_variant_builder_add(&metadata, "{sv}", "xesam:title", g_variant_new_string(track[0]));
	if (track[1])
		g_variant_builder_add(&metadata, "{sv}", "xesam:artist", g_variant_new_strv((const char *const *)&track[1], 1));
	if (track[2])
		g_variant_builder_add(&metadata, "{sv}", "mpris:artUrl", g_variant_new_string(track[2]));
	media_player2_player_set_metadata(player, g_variant_builder_end(&metadata));
}

JNIEXPORT void JNICALL Java_android_media_session_MediaSession_nativeSetState(JNIEnv *env, jobject this, jint state, jlong actions, jlong position, jlong update_time, jstring title, jstring subtitle, jstring icon_uri)
{
	char *texts[] = {jstring_to_utf8(env, title), jstring_to_utf8(env, subtitle), jstring_to_utf8(env, icon_uri)};
	if ((*env)->ExceptionCheck(env)) {
		free(texts[0]);
		free(texts[1]);
		free(texts[2]);
		return;
	}
	pthread_mutex_lock(&lock);
	MediaPlayer2Player *player = mpris_player ? mpris_player : new_player();
	playback.state = state;
	playback.actions = actions;
	playback.position = position;
	playback.updated = update_time;
	set_track(player, texts);
	media_player2_player_set_playback_status(player, active(state) ? "Playing" : state == STATE_PAUSED ? "Paused" : "Stopped");
	media_player2_player_set_can_play(player, (actions & (ACTION_PLAY | ACTION_PLAY_PAUSE)) != 0);
	media_player2_player_set_can_pause(player, (actions & (ACTION_PAUSE | ACTION_PLAY_PAUSE)) != 0);
	media_player2_player_set_can_go_next(player, (actions & ACTION_SKIP_TO_NEXT) != 0);
	media_player2_player_set_can_go_previous(player, (actions & ACTION_SKIP_TO_PREVIOUS) != 0);
	media_player2_player_set_can_seek(player, (actions & ACTION_SEEK_TO) != 0);
	mpris_player = player;
	pthread_mutex_unlock(&lock);
}

JNIEXPORT void JNICALL Java_android_media_session_MediaSession_nativeSetCallback(JNIEnv *env, jobject this, jobject new_callback)
{
	jobject ref = new_callback ? (*env)->NewGlobalRef(env, new_callback) : NULL;
	pthread_mutex_lock(&lock);
	jobject old = callback;
	callback = ref;
	pthread_mutex_unlock(&lock);
	if (old)
		(*env)->DeleteGlobalRef(env, old);
}

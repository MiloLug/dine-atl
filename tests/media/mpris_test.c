/* SPDX-License-Identifier: MIT */
/* The media session's MPRIS player on a private bus (under dbus-run-session with device/portal-bus.conf): what a
 * desktop's media controls read and which of the app's callbacks their calls reach. */
#include <gio/gio.h>
#include <stdarg.h>
#include <stdio.h>
#include <string.h>

#include "src/api-impl-jni/generated_headers/android_media_session_MediaSession.h"
#include "jni_calls.h"
#include "mpris-dbus.h"

#define PATH "/org/mpris/MediaPlayer2"
#define INTERFACE "org.mpris.MediaPlayer2.Player"

// PlaybackState's
enum { STOPPED = 1, PAUSED = 2, PLAYING = 3, BUFFERING = 6 };
enum { PAUSE = 1 << 1, PLAY = 1 << 2, PREVIOUS = 1 << 4, NEXT = 1 << 5, SEEK = 1 << 8, PLAY_PAUSE = 1 << 9 };

extern MediaPlayer2Player *mpris_player;

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

static int64_t clock_ms = 100000;

int64_t atl_elapsed_ns(void)
{
	return clock_ms * 1000000;
}

/* A Java side of one callback object; strings are char pointers. */

static GString *called;

void *jcrt_find_member(JNIEnv *env, int member)
{
	return GINT_TO_POINTER(member + 1);
}

static void call_void(JNIEnv *env, jobject self, jmethodID method, ...)
{
	va_list args;
	va_start(args, method);
	switch (GPOINTER_TO_INT(method) - 1) {
		case JC_MediaSession_Callback_onPlay:
			g_string_append(called, "play ");
			break;
		case JC_MediaSession_Callback_onPause:
			g_string_append(called, "pause ");
			break;
		case JC_MediaSession_Callback_onSkipToNext:
			g_string_append(called, "next ");
			break;
		case JC_MediaSession_Callback_onSkipToPrevious:
			g_string_append(called, "previous ");
			break;
		case JC_MediaSession_Callback_onSeekTo:
			g_string_append_printf(called, "seek %lld ", (long long)va_arg(args, jlong));
			break;
	}
	va_end(args);
}

static jobject same_ref(JNIEnv *env, jobject object)
{
	return object;
}

static void drop_ref(JNIEnv *env, jobject object)
{
}

static jboolean nothing_pending(JNIEnv *env)
{
	return JNI_FALSE;
}

static const struct JNINativeInterface_ functions = {
	.ExceptionCheck = nothing_pending,
	.CallVoidMethod = call_void,
	.NewLocalRef = same_ref,
	.DeleteLocalRef = drop_ref,
	.NewGlobalRef = same_ref,
	.DeleteGlobalRef = drop_ref,
};
static JNIEnv java = &functions;

JNIEnv *get_jni_env(void)
{
	return &java;
}

char *jstring_to_utf8(JNIEnv *env, jstring string)
{
	return string ? strdup((const char *)string) : NULL;
}

void clear_app_exception(JNIEnv *env)
{
}

static void set_state(int state, jlong actions, jlong position, const char *title)
{
	Java_android_media_session_MediaSession_nativeSetState(&java, NULL, state, actions, position, clock_ms, (jstring)title, (jstring) "Someone", NULL);
}

/* The desktop's side. */

static GDBusConnection *desktop;
static const char *service;

static void take_result(GObject *source, GAsyncResult *result, gpointer data)
{
	*(GAsyncResult **)data = g_object_ref(result);
}

// NULL: an error, in *error
static GVariant *request(const char *interface, const char *method, GVariant *parameters, GError **error)
{
	GAsyncResult *result = NULL;
	g_dbus_connection_call(desktop, service, PATH, interface, method, parameters, NULL, G_DBUS_CALL_FLAGS_NONE, 5000, NULL, take_result, &result);
	while (!result)
		g_main_context_iteration(NULL, TRUE);
	GVariant *answer = g_dbus_connection_call_finish(desktop, result, error);
	g_object_unref(result);
	return answer;
}

// whether the call was answered and reached what is wanted
static bool reaches(const char *method, GVariant *parameters, const char *wanted)
{
	g_string_truncate(called, 0);
	GVariant *answer = request(INTERFACE, method, parameters, NULL);
	bool ok = answer && !strcmp(called->str, wanted);
	if (answer)
		g_variant_unref(answer);
	return ok;
}

static bool not_supported(const char *method)
{
	GError *error = NULL;
	g_string_truncate(called, 0);
	GVariant *answer = request(INTERFACE, method, NULL, &error);
	bool ok = !answer && g_error_matches(error, G_DBUS_ERROR, G_DBUS_ERROR_NOT_SUPPORTED) && !called->len;
	if (answer)
		g_variant_unref(answer);
	g_clear_error(&error);
	return ok;
}

static GVariant *property(const char *name)
{
	GVariant *answer = request("org.freedesktop.DBus.Properties", "Get", g_variant_new("(ss)", INTERFACE, name), NULL), *value;
	if (!answer) {
		printf("FAIL: no property %s\n", name);
		exit(1);
	}
	g_variant_get(answer, "(v)", &value);
	g_variant_unref(answer);
	return value;
}

static bool is(const char *name, GVariant *wanted)
{
	GVariant *value = property(name);
	g_variant_ref_sink(wanted);
	bool ok = g_variant_equal(value, wanted);
	g_variant_unref(value);
	g_variant_unref(wanted);
	return ok;
}

static char *track_id(void)
{
	GVariant *metadata = property("Metadata");
	char *id = NULL;
	g_variant_lookup(metadata, "mpris:trackid", "o", &id);
	g_variant_unref(metadata);
	return id;
}

static void test_properties(void)
{
	check(is("CanControl", g_variant_new_boolean(TRUE)), "CanControl");
	check(is("PlaybackStatus", g_variant_new_string("Playing")), "a playing session's status");
	check(is("Position", g_variant_new_int64(5000000)), "the place in microseconds");
	clock_ms += 1500;
	check(is("Position", g_variant_new_int64(6500000)), "the place goes on while it plays");
	const struct {
		const char *name;
		jlong action;
	} can[] = {{"CanPlay", PLAY}, {"CanPause", PAUSE}, {"CanGoNext", NEXT}, {"CanGoPrevious", PREVIOUS}, {"CanSeek", SEEK}};
	for (unsigned i = 0; i < G_N_ELEMENTS(can); i++) {
		set_state(PLAYING, can[i].action, 5000, "One");
		for (unsigned k = 0; k < G_N_ELEMENTS(can); k++)
			check(is(can[k].name, g_variant_new_boolean(i == k)), can[k].name);
	}
	set_state(BUFFERING, PLAY_PAUSE, 0, "One");
	check(is("PlaybackStatus", g_variant_new_string("Playing")) && is("CanPlay", g_variant_new_boolean(TRUE))
	          && is("CanPause", g_variant_new_boolean(TRUE)), "a buffering session with PLAY_PAUSE");
	set_state(STOPPED, 0, 0, "One");
	check(is("PlaybackStatus", g_variant_new_string("Stopped")), "a stopped session's status");
	set_state(PAUSED, SEEK, 7000, "One");
	clock_ms += 1500;
	check(is("PlaybackStatus", g_variant_new_string("Paused")) && is("Position", g_variant_new_int64(7000000)), "a paused session stands");
}

static void test_track(void)
{
	GVariant *metadata = property("Metadata");
	const char *title = NULL, **artists = NULL;
	g_variant_lookup(metadata, "xesam:title", "&s", &title);
	g_variant_lookup(metadata, "xesam:artist", "^a&s", &artists);
	check(!g_strcmp0(title, "One") && artists && !g_strcmp0(artists[0], "Someone") && !artists[1], "the track's texts");
	GVariant *art = g_variant_lookup_value(metadata, "mpris:artUrl", NULL);
	check(!art, "no art URL without one");
	g_free(artists);
	g_variant_unref(metadata);

	char *before = track_id();
	set_state(PAUSED, SEEK, 8000, "One");
	char *same = track_id();
	check(before && !g_strcmp0(before, same), "the same track keeps its id");
	check(reaches("SetPosition", g_variant_new("(ox)", before, (gint64)3000000), "seek 3000 "), "SetPosition");
	check(reaches("SetPosition", g_variant_new("(ox)", before, (gint64)-1), ""), "SetPosition before the start");
	set_state(PAUSED, SEEK, 0, "Two");
	char *other = track_id();
	check(g_strcmp0(before, other), "another track has another id");
	check(reaches("SetPosition", g_variant_new("(ox)", before, (gint64)3000000), ""), "a late SetPosition for the track before");
	g_free(before);
	g_free(same);
	g_free(other);
}

static void test_methods(void)
{
	const jlong all = PLAY | PAUSE | NEXT | PREVIOUS | SEEK;
	set_state(PLAYING, all, 5000, "Two");
	check(reaches("Play", NULL, "play "), "Play");
	check(reaches("Pause", NULL, "pause "), "Pause");
	check(reaches("Next", NULL, "next "), "Next");
	check(reaches("Previous", NULL, "previous "), "Previous");
	check(reaches("PlayPause", NULL, "pause "), "PlayPause while it plays");
	clock_ms += 1000;
	check(reaches("Seek", g_variant_new("(x)", (gint64)2000000), "seek 8000 "), "Seek goes on from the place now");
	check(reaches("Seek", g_variant_new("(x)", (gint64)-60000000), "seek 0 "), "Seek before the start");
	set_state(PAUSED, all, 5000, "Two");
	check(reaches("PlayPause", NULL, "play "), "PlayPause while it is paused");

	set_state(PLAYING, 0, 5000, "Two");
	static const char *const METHODS[] = {"Play", "Pause", "Next", "Previous"};
	for (unsigned i = 0; i < G_N_ELEMENTS(METHODS); i++)
		check(reaches(METHODS[i], NULL, ""), METHODS[i]);
	check(reaches("Seek", g_variant_new("(x)", (gint64)2000000), ""), "Seek without the action");
	check(not_supported("PlayPause"), "PlayPause without the action");
	set_state(PLAYING, PLAY, 5000, "Two");
	check(not_supported("PlayPause"), "PlayPause of a session that can't pause");

	set_state(PLAYING, all, 5000, "Two");
	Java_android_media_session_MediaSession_nativeSetCallback(&java, NULL, NULL);
	check(reaches("Play", NULL, ""), "Play after the callback went");
}

int main(void)
{
	GError *error = NULL;
	called = g_string_new(NULL);
	char *address = g_dbus_address_get_for_bus_sync(G_BUS_TYPE_SESSION, NULL, NULL);
	const GDBusConnectionFlags flags = G_DBUS_CONNECTION_FLAGS_AUTHENTICATION_CLIENT | G_DBUS_CONNECTION_FLAGS_MESSAGE_BUS_CONNECTION;
	GDBusConnection *app = g_dbus_connection_new_for_address_sync(address, flags, NULL, NULL, &error);
	desktop = app ? g_dbus_connection_new_for_address_sync(address, flags, NULL, NULL, &error) : NULL;
	if (!desktop) {
		printf("FAIL: no bus: %s\n", error->message);
		return 1;
	}
	service = g_dbus_connection_get_unique_name(app);
	Java_android_media_session_MediaSession_nativeSetCallback(&java, NULL, (jobject)called);
	set_state(PLAYING, PLAY, 5000, "One");
	if (!mpris_player || !g_dbus_interface_skeleton_export(G_DBUS_INTERFACE_SKELETON(mpris_player), app, PATH, &error)) {
		printf("FAIL: no player: %s\n", error ? error->message : "NULL");
		return 1;
	}
	test_properties();
	test_track();
	test_methods();
	printf("ok: %d failure(s)\n", failures);
	return failures != 0;
}

// SPDX-License-Identifier: MIT
#include <gio/gdesktopappinfo.h>
#include <gtk/gtk.h>

#include "../defines.h"
#include "../util.h"
#include "jni_calls.h"
#include "mpris-dbus.h"
#include "src/backends/host/gtk/intents.h"
#include "src/shared/app.h"

#include "../generated_headers/android_app_NotificationManager.h"

#define DEFAULT_APPLICATION_ID "com.example.demo_application" // main.c's, for an app started by path
#define SEND_INTERVAL_MS       100

extern GtkWidget *window;
extern MediaPlayer2Player *mpris_player;

/* Any thread queues, GTK's main thread sends. The queue has one entry per id, the newest state, so that a
 * burst of updates costs the desktop one per interval. */
static struct {
	GMutex mutex;
	GHashTable *unsent;  // id -> GNotification, or NULL to withdraw it
	GHashTable *ongoing; // ids
	guint source;
	gint64 last_send_us; // the monotonic clock
} queue;

static char *notification_name(gpointer id)
{
	return g_strdup_printf("atl-notification-%d", GPOINTER_TO_INT(id));
}

static void unref_notification(gpointer notification)
{
	if (notification)
		g_object_unref(notification);
}

/* GNOME's own notification service drops what comes from an application with no .desktop file; the
 * freedesktop one takes it. GIO reads this when the first notification makes its backend. */
static void choose_backend(GApplication *application)
{
	char *desktop_id = g_strdup_printf("%s.desktop", g_application_get_application_id(application));
	GDesktopAppInfo *info = g_desktop_app_info_new(desktop_id);
	if (info)
		g_object_unref(info);
	else
		g_setenv("GNOTIFICATION_BACKEND", "freedesktop", FALSE);
	g_free(desktop_id);
}

void remove_ongoing_notifications(void);

static void send_queued(void)
{
	static bool prepared;
	GApplication *application = g_application_get_default();
	g_mutex_lock(&queue.mutex);
	GHashTable *unsent = queue.unsent;
	queue.unsent = NULL;
	queue.last_send_us = g_get_monotonic_time();
	g_mutex_unlock(&queue.mutex);
	if (!unsent)
		return;

	if (!prepared) {
		prepared = true;
		choose_backend(application);
		// the last moment at which the application can send
		g_signal_connect(application, "shutdown", G_CALLBACK(remove_ongoing_notifications), NULL);
	}
	GHashTableIter iter;
	gpointer id, notification;
	g_hash_table_iter_init(&iter, unsent);
	while (g_hash_table_iter_next(&iter, &id, &notification)) {
		char *name = notification_name(id);
		if (notification)
			g_application_send_notification(application, name, notification);
		else
			g_application_withdraw_notification(application, name);
		g_free(name);
	}
	g_hash_table_unref(unsent);
}

static gboolean on_send_time(gpointer unused)
{
	g_mutex_lock(&queue.mutex);
	queue.source = 0;
	g_mutex_unlock(&queue.mutex);
	send_queued();
	return G_SOURCE_REMOVE;
}

/** Takes the notification over; NULL withdraws. */
static void enqueue(int id, GNotification *notification, bool ongoing)
{
	g_mutex_lock(&queue.mutex);
	if (!queue.unsent)
		queue.unsent = g_hash_table_new_full(NULL, NULL, NULL, unref_notification);
	if (!queue.ongoing)
		queue.ongoing = g_hash_table_new(NULL, NULL);
	g_hash_table_replace(queue.unsent, GINT_TO_POINTER(id), notification);
	if (ongoing)
		g_hash_table_add(queue.ongoing, GINT_TO_POINTER(id));
	else
		g_hash_table_remove(queue.ongoing, GINT_TO_POINTER(id));
	if (!queue.source) {
		gint64 wait_ms = SEND_INTERVAL_MS - (g_get_monotonic_time() - queue.last_send_us) / 1000;
		queue.source = g_timeout_add(queue.last_send_us ? CLAMP(wait_ms, 0, SEND_INTERVAL_MS) : 0, on_send_time, NULL);
	}
	g_mutex_unlock(&queue.mutex);
}

/** On GTK's main thread. The host calls it after the application's shutdown, when nothing can be sent. */
void remove_ongoing_notifications(void)
{
	GApplication *application = g_application_get_default();
	if (!application || !g_application_get_is_registered(application))
		return;
	g_mutex_lock(&queue.mutex);
	if (queue.ongoing) {
		GHashTableIter iter;
		gpointer id;
		if (!queue.unsent)
			queue.unsent = g_hash_table_new_full(NULL, NULL, NULL, unref_notification);
		g_hash_table_iter_init(&iter, queue.ongoing);
		while (g_hash_table_iter_next(&iter, &id, NULL))
			g_hash_table_replace(queue.unsent, id, NULL);
		g_hash_table_remove_all(queue.ongoing);
	}
	bool any = queue.unsent != NULL;
	g_mutex_unlock(&queue.mutex);
	if (!any)
		return;
	send_queued();
	GDBusConnection *connection = g_application_get_dbus_connection(application);
	if (connection)
		g_dbus_connection_flush_sync(connection, NULL, NULL);
}

JNIEXPORT jlong JNICALL Java_android_app_NotificationManager_nativeInitBuilder(JNIEnv *env, jobject this)
{
	return _INTPTR(g_notification_new(""));
}

JNIEXPORT void JNICALL Java_android_app_NotificationManager_nativeAddAction(JNIEnv *env, jobject this, jlong builder, jstring title_jstr, jint type, jobject intent)
{
	const char *action = intent_actionname_from_type(type);
	if (!action)
		return;
	char *title = jstring_to_utf8(env, title_jstr);
	if (!title && (*env)->ExceptionCheck(env))
		return;
	GVariant *target = intent_serialize(env, intent);
	if ((*env)->ExceptionCheck(env)) {
		free(title);
		return;
	}
	g_notification_add_button_with_target_value(_PTR(builder), title ?: "", action, target);
	free(title);
}

/* The icon at path in app's APKs, copied once into its data dir; NULL when it can't be decoded (an
 * XML drawable). Any thread. */
static GIcon *apk_icon(struct atl_app *app, const char *path)
{
	static GMutex mutex;
	static GHashTable *copies; // a copy's path -> whether it can be decoded
	char *target = g_strdup_printf("cache/notification-icons/%s", path);
	char *copy = g_build_filename(app->data_dir, target, NULL);
	g_mutex_lock(&mutex);
	if (!copies)
		copies = g_hash_table_new_full(g_str_hash, g_str_equal, g_free, NULL);
	gpointer decodes;
	// the app may have cleared its cache since
	if (!g_hash_table_lookup_extended(copies, copy, NULL, &decodes) || (decodes && !g_file_test(copy, G_FILE_TEST_IS_REGULAR))) {
		extract_from_apk(app, path, target);
		GdkTexture *texture = gdk_texture_new_from_filename(copy, NULL);
		decodes = GINT_TO_POINTER(texture != NULL);
		g_clear_object(&texture);
		g_hash_table_replace(copies, g_strdup(copy), decodes);
	}
	g_mutex_unlock(&mutex);
	GIcon *icon = NULL;
	if (decodes) {
		GFile *file = g_file_new_for_path(copy);
		icon = g_file_icon_new(file);
		g_object_unref(file);
	}
	g_free(copy);
	g_free(target);
	return icon;
}

JNIEXPORT void JNICALL Java_android_app_NotificationManager_nativeShowNotification(JNIEnv *env, jobject this, jobject context, jlong builder, jint id, jstring title_jstr, jstring text_jstr, jstring icon_jstr, jboolean ongoing, jint type, jobject intent)
{
	GNotification *notification = _PTR(builder);
	const char *action = intent_actionname_from_type(type);
	char *title = jstring_to_utf8(env, title_jstr);
	char *text = jstring_to_utf8(env, text_jstr);
	char *icon_path = jstring_to_utf8(env, icon_jstr);
	GVariant *target = action && !(*env)->ExceptionCheck(env) ? intent_serialize(env, intent) : NULL;
	if ((*env)->ExceptionCheck(env)) {
		free(title);
		free(text);
		free(icon_path);
		g_clear_object(&notification);
		return;
	}

	g_notification_set_title(notification, title ?: "");
	if (text)
		g_notification_set_body(notification, text);
	struct atl_app *app = atl_app_of(env, context);
	GIcon *icon = app && icon_path && *icon_path ? apk_icon(app, icon_path) : NULL;
	if (icon) {
		g_notification_set_icon(notification, icon);
		g_object_unref(icon);
	}
	if (action)
		g_notification_set_default_action_and_target_value(notification, action, target);
	enqueue(id, notification, ongoing);

	free(title);
	free(text);
	free(icon_path);
}

JNIEXPORT void JNICALL Java_android_app_NotificationManager_nativeCancel(JNIEnv *env, jobject this, jint id)
{
	enqueue(id, NULL, false);
}

/* The media player on the session bus; GTK's main thread only. */
static struct {
	guint name;
	MediaPlayer2 *root;
	MediaPlayer2Player *player;
} mpris;

struct mpris_show {
	char *package;
	char *identity;
};

static gboolean on_raise(MediaPlayer2 *root, GDBusMethodInvocation *invocation, gpointer unused)
{
	if (window)
		gtk_window_present(GTK_WINDOW(window));
	media_player2_complete_raise(root, invocation);
	return TRUE;
}

static void export_player(GDBusInterfaceSkeleton *skeleton, GDBusConnection *connection)
{
	GError *error = NULL;
	if (!g_dbus_interface_skeleton_export(skeleton, connection, "/org/mpris/MediaPlayer2", &error)) {
		fprintf(stderr, "MPRIS: %s\n", error->message);
		g_error_free(error);
	}
}

static void on_bus_acquired(GDBusConnection *connection, const char *name, gpointer unused)
{
	export_player(G_DBUS_INTERFACE_SKELETON(mpris.root), connection);
	export_player(G_DBUS_INTERFACE_SKELETON(mpris.player), connection);
}

// the bus may not have been there yet
static void unexport_player(GDBusInterfaceSkeleton *skeleton)
{
	if (g_dbus_interface_skeleton_get_connection(skeleton))
		g_dbus_interface_skeleton_unexport(skeleton);
}

static gboolean hide_mpris(gpointer unused)
{
	if (!mpris.name)
		return G_SOURCE_REMOVE;
	g_bus_unown_name(mpris.name);
	mpris.name = 0;
	unexport_player(G_DBUS_INTERFACE_SKELETON(mpris.root));
	unexport_player(G_DBUS_INTERFACE_SKELETON(mpris.player));
	g_clear_object(&mpris.root);
	g_clear_object(&mpris.player);
	return G_SOURCE_REMOVE;
}

static gboolean show_mpris(gpointer data)
{
	struct mpris_show *show = data;
	hide_mpris(NULL);
	if (!mpris_player) { // no MediaSession: nothing to control
		fprintf(stderr, "MPRIS: a media notification without a MediaSession isn't shown\n");
		return G_SOURCE_REMOVE;
	}

	const char *application_id = g_application_get_application_id(g_application_get_default());
	if (!application_id || !strcmp(application_id, DEFAULT_APPLICATION_ID))
		application_id = show->package;
	mpris.root = media_player2_skeleton_new();
	media_player2_set_can_raise(mpris.root, TRUE);
	media_player2_set_identity(mpris.root, show->identity ?: application_id);
	media_player2_set_desktop_entry(mpris.root, application_id);
	g_signal_connect(mpris.root, "handle-raise", G_CALLBACK(on_raise), NULL);
	mpris.player = g_object_ref(mpris_player);

	char *name = g_strdup_printf("org.mpris.MediaPlayer2.%s", application_id);
	mpris.name = g_bus_own_name(G_BUS_TYPE_SESSION, name, G_BUS_NAME_OWNER_FLAGS_NONE, on_bus_acquired, NULL, NULL, NULL, NULL);
	g_free(name);
	return G_SOURCE_REMOVE;
}

static void free_mpris_show(gpointer data)
{
	struct mpris_show *show = data;
	free(show->package);
	free(show->identity);
	g_free(show);
}

JNIEXPORT void JNICALL Java_android_app_NotificationManager_nativeShowMPRIS(JNIEnv *env, jobject this, jstring package_jstr, jstring identity_jstr)
{
	struct mpris_show *show = g_new(struct mpris_show, 1);
	show->package = jstring_to_utf8(env, package_jstr);
	show->identity = jstring_to_utf8(env, identity_jstr);
	if ((*env)->ExceptionCheck(env)) {
		free_mpris_show(show);
		return;
	}
	g_idle_add_full(G_PRIORITY_DEFAULT, show_mpris, show, free_mpris_show);
}

JNIEXPORT void JNICALL Java_android_app_NotificationManager_nativeCancelMPRIS(JNIEnv *env, jobject this)
{
	g_idle_add_full(G_PRIORITY_DEFAULT, hide_mpris, NULL, NULL);
}

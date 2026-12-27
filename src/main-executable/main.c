/* SPDX-License-Identifier: MIT */
#include <errno.h>
#include <gdk/wayland/gdkwayland.h>
#include <gtk/gtk.h>
#include <libportal/portal.h>
#include <locale.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <unistd.h>

#include "src/api-impl-jni/app/android_app_Activity.h"
#include "src/api-impl-jni/content/android_content_Context.h"
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/util.h"
#include "src/backends/gfx/gsk/text.h"
#include "src/backends/host/gtk/crash_window.h"
#include "src/backends/host/gtk/host_gtk.h"
#include "src/backends/ui/gtk/gtk_ui.h"
#include "src/shared/app.h"
#include "src/shared/host_linux.h"
#include "src/shared/startup.h"
#include "jni_calls.h"

#include "actions.h"
#include "back_button.h"
#include "libc_bio_path_overrides.h"

#define DEFAULT_ID    "com.example.demo_application"
#define ENTRY_ICON_PX 256 // the portal takes a square icon of at most 512 px

void dl_parse_library_path(const char *path, char *delim);                   // bionic_translation's linker
void libc_bio_set_apply_path_overrides_func(bool (*apply_overrides)(char **)); // bionic_translation's libc
void remove_ongoing_notifications(void);                                     // android_app_NotificationManager.c

GtkWidget *window;
struct atl_app *host_app;

static struct {
	char **apks;
	char *activity, *instrumentation, *package, *uninstall, *uri;
	int width, height;
	gboolean install, install_internal, allow_fake_signature;
	char **jvm_options, **extras;
} options = {.width = ATL_WINDOW_WIDTH_DEFAULT, .height = ATL_WINDOW_HEIGHT_DEFAULT};

static JNIEnv *env; // NULL until the VM runs
static int status;

static gboolean set_uri(const char *name, const char *value, gpointer data, GError **error)
{
	g_free(options.uri);
	options.uri = value && *value ? g_strdup(value) : NULL;
	return TRUE;
}

static const GOptionEntry entries[] = {
	{"launch-activity", 'l', 0, G_OPTION_ARG_STRING, &options.activity, "Start this activity in place of the launcher's", "CLASS"},
	{"instrument", 0, 0, G_OPTION_ARG_STRING, &options.instrumentation, "Run this Instrumentation in place of an activity", "CLASS"},
	{"window-width", 'w', 0, G_OPTION_ARG_INT, &options.width, "The window's width", "WIDTH"},
	{"window-height", 'h', 0, G_OPTION_ARG_INT, &options.height, "The window's height", "HEIGHT"},
	{"install", 'i', 0, G_OPTION_ARG_NONE, &options.install, "Install the APKs with a desktop entry", NULL},
	{"install-internal", 0, 0, G_OPTION_ARG_NONE, &options.install_internal, "Install the APKs without a desktop entry", NULL},
	{"allow-fake-signature", 0, 0, G_OPTION_ARG_NONE, &options.allow_fake_signature, "With an install: grant the package's fake signature", NULL},
	{"package", 0, 0, G_OPTION_ARG_STRING, &options.package, "Run this installed package", "PACKAGE"},
	{"uninstall", 0, 0, G_OPTION_ARG_STRING, &options.uninstall, "Remove this package, its data and its desktop entry", "PACKAGE"},
	{"extra-jvm-option", 'X', 0, G_OPTION_ARG_STRING_ARRAY, &options.jvm_options, "Pass this option to the VM", "OPTION"},
	{"extra-string-key", 'e', 0, G_OPTION_ARG_STRING_ARRAY, &options.extras, "A string extra of the first activity's intent; \\= is a = in the key", "KEY=VALUE"},
	{"uri", 'u', G_OPTION_FLAG_OPTIONAL_ARG, G_OPTION_ARG_CALLBACK, set_uri, "The URI to start the main activity with", "URI"},
	{G_OPTION_REMAINING, 0, 0, G_OPTION_ARG_FILENAME_ARRAY, &options.apks, NULL, "APK..."},
	{0},
};

static const char *extra_separator(const char *extra)
{
	const char *at = extra;
	while ((at = strchr(at, '=')) && at > extra && at[-1] == '\\')
		at++;
	return at;
}

// what is wrong with the command line; NULL: nothing
static const char *usage_error(void)
{
	bool install = options.install || options.install_internal, apks = options.apks && options.apks[0];
	if (options.package && (install || options.uninstall))
		return "--package goes with no install or uninstall";
	if (install && options.uninstall)
		return "install or uninstall, not both";
	if (options.package && apks)
		return "--package goes with no APK path";
	if (!options.package && !options.uninstall && !apks)
		return "no APK path and no --package";
	if (options.instrumentation && (options.activity || options.install))
		return "--instrument goes with neither --launch-activity nor --install";
	if (options.width <= 0 || options.height <= 0)
		return "the window's size has to be positive";
	for (char **extra = options.extras; extra && *extra; extra++) {
		if (!extra_separator(*extra))
			return "--extra-string-key takes KEY=VALUE";
	}
	return NULL;
}

static bool apks_readable(void)
{
	for (char **apk = options.apks; apk && *apk; apk++) {
		if (!g_file_test(*apk, G_FILE_TEST_IS_REGULAR) || access(*apk, R_OK)) {
			fprintf(stderr, "error: %s is no readable file\n", *apk);
			return false;
		}
	}
	return true;
}

static void start_vm(bool instrument)
{
	struct atl_paths paths;
	atl_prepare(&paths, instrument);
	const struct atl_window_config config = {options.width, options.height, ATL_DENSITY_DPI_DEFAULT, UI_DISPLAY_UNKNOWN};
	env = atl_vm_start(&paths, options.jvm_options, &config);
}

static void prepare_app(void)
{
	struct atl_app *app = atl_app_new();
	if (atl_app_prepare(env, app, options.apks, options.apks ? g_strv_length(options.apks) : 0, options.package) < 0)
		atl_exit(env, 1);
	host_app = app;
	atl_app_take_attaches(env, app);
}

static GdkTexture *render(GdkPaintable *paintable, int width, int height)
{
	GtkSnapshot *snapshot = gtk_snapshot_new();
	gdk_paintable_snapshot(paintable, snapshot, width, height);
	GskRenderNode *node = gtk_snapshot_free_to_node(snapshot);
	GskRenderer *renderer = gsk_cairo_renderer_new();
	GdkTexture *texture = NULL;
	if (node && gsk_renderer_realize(renderer, NULL, NULL)) {
		texture = gsk_renderer_render_texture(renderer, node, &GRAPHENE_RECT_INIT(0, 0, width, height));
		gsk_renderer_unrealize(renderer);
	}
	g_object_unref(renderer);
	g_clear_pointer(&node, gsk_render_node_unref);
	return texture;
}

// NULL: none that can be read; the app's own code may throw while it is made or drawn
static GdkTexture *app_icon(jobject application)
{
	jstring path_string = jc_Application_get_app_icon_path(env, application);
	char *path = clear_app_exception(env) ? NULL : jstring_to_utf8(env, path_string);
	clear_app_exception(env);
	(*env)->DeleteLocalRef(env, path_string);
	GdkTexture *icon = NULL;
	if (path) {
		extract_from_apk(host_app, path, "cache/atl-icon");
		char *file = g_build_filename(host_app->data_dir, "cache/atl-icon", NULL);
		icon = gdk_texture_new_from_filename(file, NULL);
		g_free(file);
		free(path);
	}
	if (icon)
		return icon;
	jc_set_VectorDrawable_direct_draw_override(env, JNI_TRUE); // no bitmap of the drawable's own size between
	GdkPaintable *paintable = _PTR(jc_Application_get_app_icon_paintable(env, application));
	if (!clear_app_exception(env) && paintable)
		icon = render(paintable, ENTRY_ICON_PX, ENTRY_ICON_PX);
	clear_app_exception(env);
	jc_set_VectorDrawable_direct_draw_override(env, JNI_FALSE);
	return icon;
}

static char *entry_path(const char *package)
{
	char *file = g_strconcat(package, ".desktop", NULL);
	char *path = g_build_filename(g_get_user_data_dir(), "applications", file, NULL);
	g_free(file);
	return path;
}

static char *service_path(const char *package)
{
	char *file = g_strconcat(package, ".service", NULL);
	char *path = g_build_filename(g_get_user_data_dir(), "dbus-1/services", file, NULL);
	g_free(file);
	return path;
}

static void append_argument(GString *command, const char *argument, bool field_codes)
{
	if (command->len)
		g_string_append_c(command, ' ');
	g_string_append_c(command, '"');
	for (const char *c = argument; *c; c++) {
		if (strchr("\"`$\\", *c))
			g_string_append_c(command, '\\');
		if (field_codes && *c == '%')
			g_string_append_c(command, '%');
		g_string_append_c(command, *c);
	}
	g_string_append_c(command, '"');
}

// for a desktop entry (its field codes start with a %) or a service file
static char *run_command(const char *package, bool entry)
{
	static const char *const kept[] = {
		"ATL_CRASH_WINDOW", "ATL_DISABLE_WINDOW_DECORATIONS", "ATL_FORCE_FULLSCREEN", "ATL_IS_AUTOMOTIVE", "ATL_IS_TELEVISION", "ATL_IS_WATCH", "ATL_UGLY_ENABLE_LOCATION",
		"ATL_UGLY_ENABLE_MICROPHONE", "ATL_UGLY_ENABLE_WEBVIEW", "DINE_PREFIX", "LD_LIBRARY_PATH", "RUN_FROM_BUILDDIR",
	};
	char *env_program = g_find_program_in_path("env"); // dbus-daemon runs no name from PATH
	GString *command = g_string_new(env_program);
	g_free(env_program);
	if (getenv("RUN_FROM_BUILDDIR")) {
		char *here = g_get_current_dir();
		append_argument(command, "-C", entry);
		append_argument(command, here, entry);
		g_free(here);
	}
	for (size_t i = 0; i < G_N_ELEMENTS(kept); i++) {
		const char *value = getenv(kept[i]);
		if (!value)
			continue;
		char *absolute = g_str_equal(kept[i], "DINE_PREFIX") && *value ? g_canonicalize_filename(value, NULL) : NULL;
		char *assignment = g_strdup_printf("%s=%s", kept[i], absolute ?: value);
		append_argument(command, assignment, entry);
		g_free(assignment);
		g_free(absolute);
	}
	char *executable = g_file_read_link("/proc/self/exe", NULL);
	append_argument(command, executable, entry);
	g_free(executable);
	if (options.activity) {
		append_argument(command, "-l", entry);
		append_argument(command, options.activity, entry);
	}
	if (options.width != ATL_WINDOW_WIDTH_DEFAULT)
		g_string_append_printf(command, " -w %d", options.width);
	if (options.height != ATL_WINDOW_HEIGHT_DEFAULT)
		g_string_append_printf(command, " -h %d", options.height);
	g_string_append_printf(command, " --package %s", package);
	if (entry)
		g_string_append(command, " --uri %u");
	return g_string_free(command, FALSE);
}

static bool write_service(const char *package)
{
	if (getenv("FLATPAK_ID") || !g_dbus_is_name(package))
		return false;
	GKeyFile *service = g_key_file_new();
	char *command = run_command(package, false), *path = service_path(package), *dir = g_path_get_dirname(path);
	g_key_file_set_string(service, "D-BUS Service", "Name", package);
	g_key_file_set_string(service, "D-BUS Service", "Exec", command);
	GError *error = NULL;
	bool written = !g_mkdir_with_parents(dir, 0700) && g_key_file_save_to_file(service, path, &error);
	if (!written)
		fprintf(stderr, "warning: can't write %s: %s\n", path, error ? error->message : g_strerror(errno));
	g_clear_error(&error);
	g_free(dir);
	g_free(path);
	g_free(command);
	g_key_file_unref(service);
	return written;
}

static void remove_service(const char *package)
{
	char *path = service_path(package);
	unlink(path);
	g_free(path);
}

static void update_desktop_database(void)
{
	char *dir = g_build_filename(g_get_user_data_dir(), "applications", NULL);
	char *argv[] = {"update-desktop-database", dir, NULL};
	g_spawn_sync(NULL, argv, NULL, G_SPAWN_SEARCH_PATH, NULL, NULL, NULL, NULL, NULL, NULL); // not on every desktop
	g_free(dir);
}

struct entry {
	GApplication *application;
	char *package, *mime_types;
};

static bool install_entry(XdpPortal *portal, const struct entry *entry, const char *token, GError **error)
{
	GKeyFile *file = g_key_file_new();
	char *command = run_command(entry->package, true);
	char *old_service = service_path(entry->package);
	bool had_service = g_file_test(old_service, G_FILE_TEST_EXISTS), service = write_service(entry->package);
	g_free(old_service);
	g_key_file_set_string(file, G_KEY_FILE_DESKTOP_GROUP, G_KEY_FILE_DESKTOP_KEY_TYPE, G_KEY_FILE_DESKTOP_TYPE_APPLICATION);
	g_key_file_set_string(file, G_KEY_FILE_DESKTOP_GROUP, G_KEY_FILE_DESKTOP_KEY_EXEC, command);
	g_key_file_set_string(file, G_KEY_FILE_DESKTOP_GROUP, G_KEY_FILE_DESKTOP_KEY_STARTUP_WM_CLASS, entry->package);
	g_key_file_set_boolean(file, G_KEY_FILE_DESKTOP_GROUP, G_KEY_FILE_DESKTOP_KEY_STARTUP_NOTIFY, TRUE);
	g_key_file_set_value(file, G_KEY_FILE_DESKTOP_GROUP, "X-Purism-FormFactor", "Workstation;Mobile;");
	if (entry->mime_types)
		g_key_file_set_value(file, G_KEY_FILE_DESKTOP_GROUP, G_KEY_FILE_DESKTOP_KEY_MIME_TYPE, entry->mime_types);
	if (service)
		g_key_file_set_boolean(file, G_KEY_FILE_DESKTOP_GROUP, G_KEY_FILE_DESKTOP_KEY_DBUS_ACTIVATABLE, TRUE);
	char *text = g_key_file_to_data(file, NULL, NULL), *id = g_strconcat(entry->package, ".desktop", NULL);
	bool installed = xdp_portal_dynamic_launcher_install(portal, token, id, text, error);
	if (installed)
		update_desktop_database();
	else if (service && !had_service) // an older entry needs it
		remove_service(entry->package);
	g_free(id);
	g_free(text);
	g_free(command);
	g_key_file_unref(file);
	return installed;
}

static void entry_answered(GObject *portal, GAsyncResult *result, gpointer data)
{
	struct entry *entry = data;
	GError *error = NULL;
	GVariant *answer = xdp_portal_dynamic_launcher_prepare_install_finish(XDP_PORTAL(portal), result, &error);
	const char *token;
	if (answer && !g_variant_lookup(answer, "token", "&s", &token))
		g_set_error(&error, G_IO_ERROR, G_IO_ERROR_FAILED, "the portal gave no token");
	else if (answer)
		install_entry(XDP_PORTAL(portal), entry, token, &error);
	if (g_error_matches(error, G_IO_ERROR, G_IO_ERROR_CANCELLED)) {
		printf("%s is installed without a desktop entry\n", entry->package);
	} else if (error) {
		fprintf(stderr, "error: can't make the desktop entry of %s: %s\n", entry->package, error->message);
		status = 1;
	}
	g_clear_error(&error);
	g_clear_pointer(&answer, g_variant_unref);
	g_object_unref(portal);
	g_application_release(entry->application);
	g_free(entry->package);
	g_free(entry->mime_types);
	g_free(entry);
}

// ends the process if the call that gave string threw
static char *take_string(jstring string)
{
	exit_on_exception(env);
	char *utf8 = jstring_to_utf8(env, string);
	exit_on_exception(env);
	char *copy = g_strdup(utf8);
	free(utf8);
	(*env)->DeleteLocalRef(env, string);
	return copy;
}

static void install(GApplication *application)
{
	start_vm(false);
	status = atl_install(env, options.apks, g_strv_length(options.apks), options.allow_fake_signature);
	if (status)
		return;
	prepare_app();
	(*env)->PushLocalFrame(env, 16);
	jobject app = atl_app_application(env, host_app);
	exit_on_exception(env);
	struct entry *entry = g_new(struct entry, 1);
	*entry = (struct entry){application, take_string(jc_Context_getPackageName(env, app)), take_string(jc_Application_get_supported_mime_types(env, app))};
	char *label = take_string(jc_Application_get_app_label(env, app));
	GdkTexture *texture = app_icon(app);
	GdkTexture *icon = texture ? render(GDK_PAINTABLE(texture), ENTRY_ICON_PX, ENTRY_ICON_PX) : NULL;
	(*env)->PopLocalFrame(env, NULL);
	GError *error = NULL;
	XdpPortal *portal = icon ? xdp_portal_initable_new(&error) : NULL;
	if (!icon) {
		fprintf(stderr, "error: can't draw the icon for the desktop entry of %s\n", entry->package);
		status = 1;
	} else if (!portal) {
		fprintf(stderr, "error: can't make the desktop entry of %s: %s\n", entry->package, error->message);
		g_error_free(error);
		status = 1;
	} else {
		GBytes *png = gdk_texture_save_to_png_bytes(icon);
		GIcon *bytes_icon = g_bytes_icon_new(png);
		GVariant *serialized = g_icon_serialize(bytes_icon);
		g_application_hold(application);
		xdp_portal_dynamic_launcher_prepare_install(portal, NULL, label, serialized, XDP_LAUNCHER_APPLICATION, NULL, TRUE, FALSE, NULL,
		                                            entry_answered, entry);
		g_variant_unref(serialized);
		g_object_unref(bytes_icon);
		g_bytes_unref(png);
	}
	g_clear_object(&icon);
	g_clear_object(&texture);
	g_free(label);
}

static void remove_entry(const char *package)
{
	if (strchr(package, '/'))
		return;
	remove_service(package);
	char *path = entry_path(package);
	if (g_file_test(path, G_FILE_TEST_EXISTS)) {
		XdpPortal *portal = xdp_portal_initable_new(NULL); // NULL: no session bus
		char *id = g_strconcat(package, ".desktop", NULL);
		if (!portal || !xdp_portal_dynamic_launcher_uninstall(portal, id, NULL)) // it knows only its own entries
			unlink(path);
		g_free(id);
		g_clear_object(&portal);
		update_desktop_database();
	}
	g_free(path);
}

static bool decorated(void)
{
	const char *disable = getenv("ATL_DISABLE_WINDOW_DECORATIONS");
	if (disable)
		return g_str_equal(disable, "0") || g_str_equal(disable, "false");
	char *layout;
	g_object_get(gtk_settings_get_default(), "gtk-decoration-layout", &layout, NULL);
	bool buttons = !layout || strstr(layout, "close") || strstr(layout, "minimize") || strstr(layout, "maximize");
	g_free(layout);
	return buttons;
}

static void open_uri(const char *uri)
{
	(*env)->PushLocalFrame(env, 16);
	jobject activity = atl_activity_create_main(env, host_app, options.activity, uri);
	if (activity)
		activity_start(env, host_app, activity);
	(*env)->PopLocalFrame(env, NULL);
}

static gboolean dropped(GtkDropTarget *target, const GValue *value, double x, double y, gpointer data)
{
	const char *text = g_value_get_string(value);
	if (!text || !host_app->running)
		return FALSE;
	(*env)->PushLocalFrame(env, 16);
	jobject intent = jc_Intent_new(env), activity = NULL;
	jstring action = intent ? _JSTRING("android.intent.action.SEND") : NULL;
	jstring data_string = action ? utf8_to_jstring(env, text) : NULL;
	jobject uri = data_string ? jc_Uri_parse(env, data_string) : NULL;
	if (uri) {
		jc_set_Intent_action(env, intent, action);
		jc_set_Intent_data(env, intent, uri);
		activity = jc_Context_resolveActivityInternal(env, host_app->record, intent);
	}
	exit_on_exception(env);
	if (activity)
		activity_start(env, host_app, activity);
	(*env)->PopLocalFrame(env, NULL);
	return activity != NULL;
}

static gboolean close_requested(GtkWindow *closing, gpointer data)
{
	static bool closed;
	if (closed)
		return FALSE;
	closed = true;
	activity_close_all(host_app);
	atl_app_end(host_app, ATL_END_FINISHED, 0);
	return TRUE; // main destroys it
}

static void make_window(GtkApplication *application)
{
	window = g_object_ref(gtk_application_window_new(application)); // Java's calls may follow its close
	gtk_window_set_default_size(GTK_WINDOW(window), options.width, options.height);
	GtkWidget *header = gtk_header_bar_new();
	gtk_header_bar_pack_start(GTK_HEADER_BAR(header), back_button_new());
	gtk_window_set_titlebar(GTK_WINDOW(window), header);
	gtk_window_set_decorated(GTK_WINDOW(window), decorated());
	if (getenv("ATL_FORCE_FULLSCREEN"))
		gtk_window_fullscreen(GTK_WINDOW(window));
	window_attach_stack(GTK_WINDOW(window), gtk_stack_new());
	g_signal_connect(window, "close-request", G_CALLBACK(close_requested), NULL);
	GtkDropTarget *drop = gtk_drop_target_new(G_TYPE_STRING, GDK_ACTION_COPY);
	g_signal_connect(drop, "drop", G_CALLBACK(dropped), NULL);
	gtk_widget_add_controller(window, GTK_EVENT_CONTROLLER(drop));
}

static void present_window(GApplication *application, jobject app)
{
	GdkTexture *icon = app_icon(app);
	gtk_window_present(GTK_WINDOW(window));
	GdkSurface *surface = gtk_native_get_surface(GTK_NATIVE(window));
	if (icon) {
		GList icons = {.data = icon};
		gdk_toplevel_set_icon_list(GDK_TOPLEVEL(surface), &icons);
		g_object_unref(icon);
	}
	if (GDK_IS_WAYLAND_TOPLEVEL(surface) && g_str_equal(g_application_get_application_id(application), DEFAULT_ID)) {
		char *package = take_string(jc_Context_getPackageName(env, app));
		gdk_wayland_toplevel_set_application_id(GDK_TOPLEVEL(surface), package);
		g_free(package);
	}
	update_config_for_window(GTK_WINDOW(window));
}

static gboolean wait_for_layout(GtkWidget *widget, GdkFrameClock *clock, gpointer data)
{
	if (gtk_widget_get_width(widget) <= 0)
		return G_SOURCE_CONTINUE;
	activity_window_ready(host_app);
#ifdef ATL_TEST_HOOKS
	agent_start();
#endif
	return G_SOURCE_REMOVE;
}

static void set_library_path(void)
{
	// an app may unpack libraries anywhere below its data directory; the linker's "*" also matches "/"
	GString *path = g_string_new(NULL);
	g_string_printf(path, "%s/lib:%s/*", host_app->data_dir, host_app->data_dir);
	const char *more = getenv("BIONIC_LD_LIBRARY_PATH");
	if (more && *more)
		g_string_append_printf(path, ":%s", more);
	dl_parse_library_path(path->str, ":");
	g_string_free(path, TRUE);
}

static void extract_libraries(void)
{
#if defined(__x86_64__)
	extract_from_apk(host_app, "lib/x86_64/", "lib/");
#elif defined(__i386__)
	extract_from_apk(host_app, "lib/x86/", "lib/");
#elif defined(__aarch64__)
	extract_from_apk(host_app, "lib/arm64-v8a/", "lib/");
#elif defined(__arm__)
	extract_from_apk(host_app, "lib/armeabi-v7a/", "lib/");
	extract_from_apk(host_app, "lib/armeabi/", "lib/"); // never over a file of the first
#else
#error "Android has no ABI for this machine"
#endif
}

static void put_extras(jobject activity)
{
	jobject intent = jc_get_Activity_intent(env, activity);
	for (char **extra = options.extras; extra && *extra; extra++) {
		const char *separator = extra_separator(*extra);
		char *escaped = g_strndup(*extra, separator - *extra);
		char **parts = g_strsplit(escaped, "\\=", -1);
		char *key = g_strjoinv("=", parts);
		jstring key_string = utf8_to_jstring(env, key);
		jstring value = key_string ? utf8_to_jstring(env, separator + 1) : NULL;
		if (value)
			(*env)->DeleteLocalRef(env, jc_Intent_putExtraCharSequence(env, intent, key_string, value));
		exit_on_exception(env);
		(*env)->DeleteLocalRef(env, value);
		(*env)->DeleteLocalRef(env, key_string);
		g_free(key);
		g_strfreev(parts);
		g_free(escaped);
	}
	(*env)->DeleteLocalRef(env, intent);
}

// false: the app has ended
static bool start_main_activity(void)
{
	jobject activity = atl_activity_create_main(env, host_app, options.activity, options.uri);
	if (!activity)
		return false;
	put_extras(activity);
	activity_start(env, host_app, activity);
	jobject callback = g_object_get_data(G_OBJECT(window), "input_queue_callback");
	jobject queue = g_object_get_data(G_OBJECT(window), "input_queue");
	if (callback && queue) {
		jc_InputQueue_Callback_onInputQueueCreated(env, callback, queue);
		exit_on_exception(env);
	}
	return true;
}

static bool start_app(GApplication *application)
{
	jobject app = atl_app_create(env, host_app, (struct ui_window *)window);
	if (!app)
		return false;
	present_window(application, app);
	return options.instrumentation ? atl_instrumentation_create(env, host_app, options.instrumentation) : start_main_activity();
}

static void own_name(GApplication *application)
{
	const char *id = g_application_get_application_id(application);
	GDBusConnection *bus = g_application_get_dbus_connection(application);
	if (bus && !g_str_equal(id, DEFAULT_ID))
		g_bus_own_name_on_connection(bus, id, G_BUS_NAME_OWNER_FLAGS_NONE, NULL, NULL, NULL, NULL);
}

static void run(GApplication *application)
{
	GtkCssProvider *style = gtk_css_provider_new();
	gtk_css_provider_load_from_resource(style, "/dine/atl/stylesheet.css");
	gtk_style_context_add_provider_for_display(gdk_display_get_default(), GTK_STYLE_PROVIDER(style), GTK_STYLE_PROVIDER_PRIORITY_APPLICATION);
	g_object_unref(style);
	gsk_text_follow_gtk();
	libc_bio_set_apply_path_overrides_func(libc_bio_path_override);

	start_vm(options.instrumentation != NULL);
	prepare_app();
	if (!getenv("ATL_SKIP_NATIVES_EXTRACTION"))
		extract_libraries();
	set_library_path();

	(*env)->PushLocalFrame(env, 16);
	make_window(GTK_APPLICATION(application));
	bool started = start_app(application);
	(*env)->PopLocalFrame(env, NULL);
	if (!started) {
		g_application_quit(application);
		return;
	}
	gtk_widget_add_tick_callback(window, wait_for_layout, NULL, NULL);
	own_name(application);
}

static int handle_local_options(GApplication *application, GVariantDict *dict, gpointer data)
{
	const char *wrong = usage_error();
	if (wrong) {
		fprintf(stderr, "error: %s; see --help\n", wrong);
		return 1;
	}
	if (!apks_readable())
		return 1;
	if (options.uninstall || (options.install_internal && !options.install))
		gtk_init_check(); // before "startup" does it: the VM's start asks for the display's size
	if (options.uninstall) {
		start_vm(false);
		int result = atl_uninstall(env, options.uninstall);
		remove_entry(options.uninstall);
		return result;
	}
	if (options.install_internal && !options.install) {
		start_vm(false);
		return atl_install(env, options.apks, g_strv_length(options.apks), options.allow_fake_signature);
	}
	const char *id = g_application_get_application_id(application);
	if (options.package && g_str_equal(id, DEFAULT_ID) && g_application_id_is_valid(options.package))
		g_application_set_application_id(application, options.package);
	return -1;
}

static void activate(GApplication *application, gpointer data)
{
	if (window)
		gtk_window_present(GTK_WINDOW(window));
	else if (options.install && !env)
		install(application);
	else if (!env)
		run(application);
}

static void open_files(GApplication *application, GFile **files, int count, const char *hint, gpointer data)
{
	if (!window || !host_app->running)
		return;
	for (int i = 0; i < count; i++) {
		char *uri = g_file_get_uri(files[i]);
		open_uri(uri);
		g_free(uri);
	}
	gtk_window_present(GTK_WINDOW(window));
}

int main(int argc, char **argv)
{
	if (argc > 1 && g_str_equal(argv[1], CRASH_WINDOW_OPTION))
		return crash_window_main(argc - 2, argv + 2);
	crash_window_init();
	atl_linux_host_init();
	setlocale(LC_ALL, ""); // GLib converts the options' values from the locale
#ifdef ATL_TEST_HOOKS
	if (getenv("ATL_DBG_AGENT")) // Yama lets only ancestors attach otherwise; the debug server's lldb is a sibling
		prctl(PR_SET_PTRACER, PR_SET_PTRACER_ANY);
#endif
	GApplication *application = G_APPLICATION(gtk_application_new(DEFAULT_ID, G_APPLICATION_NON_UNIQUE | G_APPLICATION_HANDLES_OPEN | G_APPLICATION_CAN_OVERRIDE_APP_ID));
	g_application_add_main_option_entries(application, entries);
	g_application_set_option_context_parameter_string(application, "- runs an Android app");
	g_signal_connect(application, "handle-local-options", G_CALLBACK(handle_local_options), NULL);
	g_signal_connect(application, "activate", G_CALLBACK(activate), NULL);
	g_signal_connect(application, "open", G_CALLBACK(open_files), NULL);
	actions_add(application);
	host_gtk_init(application);

	int run_status = g_application_run(application, argc, argv);
	if (!status)
		status = run_status;
	if (window)
		atl_app_main_over(host_app);
	remove_ongoing_notifications();
	if (host_gtk_end_status() == ATL_FAILED_STATUS) { // as Android ends a crashed process, without its shutdown hooks
		fflush(stdout);
		_exit(ATL_FAILED_STATUS);
	}
	if (!status)
		status = host_gtk_end_status();
	if (env)
		atl_exit(env, status);
	return status;
}

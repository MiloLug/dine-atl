/* SPDX-License-Identifier: MIT */
/* GTK's color scheme and the app's night (display.c) against a fake settings portal on a private bus (run
 * under dbus-run-session with portal-bus.conf): the scheme is the shown theme's, the night the desktop's. */

#include <gtk/gtk.h>
#include <stdio.h>
#include <stdlib.h>

#include "src/backends/ui/gtk/gtk_ui.h"
#include "src/shared/nav.h"
#include "src/shared/upcall.h"
#include "src/slots/ui.h"

#define NIGHT_NO    0x10 // Configuration.UI_MODE_NIGHT_*
#define NIGHT_YES   0x20
#define PREFER_DARK 1 // the portal's
#define PREFER_LIGHT 2
#define BRIGHT      0xffffffff
#define DARK        0xde000000 // Material's, translucent
#define TIMEOUT     (5 * G_TIME_SPAN_SECOND)

static int failed;
#define CHECK(condition) do { \
		if (!(condition)) { \
			printf("%s:%d: %s\n", __FILE__, __LINE__, #condition); \
			failed = 1; \
		} \
	} while (0)

struct atl_app *host_app = (struct atl_app *)1;
static int night_told;

void atl_nav_set_night(struct atl_app *app, int night) { night_told = night; }
void atl_upcall_display_changed(const struct ui_display *display) {}

#define SETTINGS "org.freedesktop.portal.Settings"
#define PATH     "/org/freedesktop/portal/desktop"

static GDBusConnection *bus; // the fake portal's own connection
static _Atomic bool ready;

static void read_setting(GDBusConnection *connection, const char *sender, const char *path, const char *interface,
                         const char *method, GVariant *parameters, GDBusMethodInvocation *invocation, gpointer data)
{
	g_dbus_method_invocation_return_value(invocation, g_variant_new("(v)", g_variant_new_variant(g_variant_new_uint32(PREFER_DARK))));
}

static void *serve(void *data)
{
	GMainContext *context = g_main_context_new();
	g_main_context_push_thread_default(context);
	bus = g_dbus_connection_new_for_address_sync(g_getenv("DBUS_SESSION_BUS_ADDRESS"),
	                                             G_DBUS_CONNECTION_FLAGS_AUTHENTICATION_CLIENT | G_DBUS_CONNECTION_FLAGS_MESSAGE_BUS_CONNECTION,
	                                             NULL, NULL, NULL);
	if (!bus) {
		printf("no private bus (run under dbus-run-session)\n");
		exit(1);
	}
	GDBusNodeInfo *node = g_dbus_node_info_new_for_xml("<node><interface name='" SETTINGS "'><method name='Read'>"
	                                                   "<arg type='s' direction='in'/><arg type='s' direction='in'/>"
	                                                   "<arg type='v' direction='out'/></method></interface></node>", NULL);
	static const GDBusInterfaceVTable vtable = {read_setting};
	g_dbus_connection_register_object(bus, PATH, node->interfaces[0], &vtable, NULL, NULL, NULL);
	g_variant_unref(g_dbus_connection_call_sync(bus, "org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus", "RequestName",
	                                            g_variant_new("(su)", "org.freedesktop.portal.Desktop", 4), G_VARIANT_TYPE("(u)"), 0, -1, NULL, NULL));
	ready = true;
	g_main_loop_run(g_main_loop_new(context, FALSE));
	return NULL;
}

static GtkInterfaceColorScheme scheme(void)
{
	GtkInterfaceColorScheme scheme;
	g_object_get(gtk_settings_get_default(), "gtk-interface-color-scheme", &scheme, NULL);
	return scheme;
}

static int night(void)
{
	struct ui_display display = {UI_DISPLAY_UNKNOWN, UI_DISPLAY_UNKNOWN, UI_DISPLAY_UNKNOWN, UI_DISPLAY_UNKNOWN};
	ui_display_get(&display);
	return display.night;
}

static void desktop_changes(guint32 value, int wanted)
{
	night_told = 0;
	g_dbus_connection_emit_signal(bus, NULL, PATH, SETTINGS, "SettingChanged",
	                              g_variant_new("(ssv)", "org.freedesktop.appearance", "color-scheme", g_variant_new_uint32(value)), NULL);
	for (gint64 end = g_get_monotonic_time() + TIMEOUT; !night_told && g_get_monotonic_time() < end; g_usleep(1000))
		while (g_main_context_iteration(NULL, FALSE)) {
		}
	CHECK(night_told == wanted);
	CHECK(night() == wanted);
}

int main(void)
{
	g_thread_new("portal", serve, NULL);
	while (!ready)
		g_usleep(1000);
	if (!gtk_init_check()) {
		printf("no display\n");
		return 77; // meson's skip
	}

	CHECK(night() == NIGHT_YES);
	CHECK(scheme() == GTK_INTERFACE_COLOR_SCHEME_DARK); // no activity yet

	display_follow_text(DARK);
	CHECK(scheme() == GTK_INTERFACE_COLOR_SCHEME_LIGHT);
	CHECK(night() == NIGHT_YES);

	desktop_changes(PREFER_LIGHT, NIGHT_NO);
	display_follow_text(BRIGHT);
	CHECK(scheme() == GTK_INTERFACE_COLOR_SCHEME_DARK);
	CHECK(night() == NIGHT_NO);

	desktop_changes(PREFER_DARK, NIGHT_YES);
	desktop_changes(PREFER_LIGHT, NIGHT_NO);
	CHECK(scheme() == GTK_INTERFACE_COLOR_SCHEME_DARK);

	display_follow_text(0); // a theme without a text color
	CHECK(scheme() == GTK_INTERFACE_COLOR_SCHEME_LIGHT);
	return failed;
}

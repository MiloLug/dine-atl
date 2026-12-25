// SPDX-License-Identifier: MIT
#include <gtk/gtk.h>

#include "src/api-impl-jni/content/android_content_Context.h"
#include "src/shared/nav.h"
#include "src/shared/upcall.h"
#include "src/slots/ui.h"

#include "gtk_ui.h"

#define PORTAL_WAIT_MS 1000

// Configuration.UI_MODE_NIGHT_*
#define NIGHT_UNDEFINED 0x00
#define NIGHT_NO        0x10
#define NIGHT_YES       0x20

static int night = UI_DISPLAY_UNKNOWN;

// the portal's color-scheme, in as many variants as the call wraps it
static int night_of(GVariant *value)
{
	g_variant_ref(value);
	while (g_variant_is_of_type(value, G_VARIANT_TYPE_VARIANT)) {
		GVariant *inner = g_variant_get_variant(value);
		g_variant_unref(value);
		value = inner;
	}
	guint32 scheme = g_variant_is_of_type(value, G_VARIANT_TYPE_UINT32) ? g_variant_get_uint32(value) : 0;
	g_variant_unref(value);
	return scheme == 1 ? NIGHT_YES : scheme == 2 ? NIGHT_NO : NIGHT_UNDEFINED;
}

static uint32_t app_text; // display_follow_text's

static void color_gtk(void)
{
	int wanted = !app_text ? night : color_is_bright(app_text, app_text) ? NIGHT_YES : NIGHT_NO;
	if (wanted == UI_DISPLAY_UNKNOWN) { // no portal: GTK's own guess
		gtk_settings_reset_property(gtk_settings_get_default(), "gtk-interface-color-scheme");
		return;
	}
	GtkInterfaceColorScheme scheme = wanted == NIGHT_YES ? GTK_INTERFACE_COLOR_SCHEME_DARK
	                                 : wanted == NIGHT_NO ? GTK_INTERFACE_COLOR_SCHEME_LIGHT
	                                                      : GTK_INTERFACE_COLOR_SCHEME_DEFAULT;
	g_object_set(gtk_settings_get_default(), "gtk-interface-color-scheme", scheme, NULL);
}

// GTK has one scheme for all its windows, so the shown activity's theme decides for its dialogs too
void display_follow_text(uint32_t text)
{
	if (text == app_text)
		return;
	app_text = text;
	color_gtk();
}

static void on_setting(GDBusConnection *bus, const char *sender, const char *path, const char *interface, const char *signal, GVariant *parameters, gpointer data)
{
	const char *name;
	GVariant *value;
	if (!g_variant_is_of_type(parameters, G_VARIANT_TYPE("(ssv)")))
		return;
	g_variant_get(parameters, "(&s&sv)", NULL, &name, &value);
	if (!strcmp(name, "color-scheme")) {
		night = night_of(value);
		color_gtk();
		if (host_app)
			atl_nav_set_night(host_app, night);
	}
	g_variant_unref(value);
}

// over D-Bus itself: libportal has the call from 0.8 on only
static void watch_night(void)
{
	static bool watching;
	if (watching)
		return;
	watching = true;
	GDBusConnection *bus = g_bus_get_sync(G_BUS_TYPE_SESSION, NULL, NULL); // kept: the subscription lives on it
	if (!bus)
		return;
	const char *name = "org.freedesktop.portal.Desktop", *path = "/org/freedesktop/portal/desktop";
	const char *interface = "org.freedesktop.portal.Settings", *space = "org.freedesktop.appearance";
	g_dbus_connection_signal_subscribe(bus, name, interface, "SettingChanged", path, space, G_DBUS_SIGNAL_FLAGS_NONE, on_setting, NULL, NULL);
	GVariant *reply = g_dbus_connection_call_sync(bus, name, path, interface, "Read", g_variant_new("(ss)", space, "color-scheme"), G_VARIANT_TYPE("(v)"),
	                                              G_DBUS_CALL_FLAGS_NONE, PORTAL_WAIT_MS, NULL, NULL);
	if (!reply)
		return;
	GVariant *value = g_variant_get_child_value(reply, 0);
	night = night_of(value);
	g_variant_unref(value);
	g_variant_unref(reply);
	color_gtk();
}

void ui_display_get(struct ui_display *display)
{
	GdkDisplay *gdk = gdk_display_get_default();
	GdkMonitor *monitor = gdk ? g_list_model_get_item(gdk_display_get_monitors(gdk), 0) : NULL;
	if (monitor) {
		GdkRectangle geometry;
		gdk_monitor_get_geometry(monitor, &geometry);
		display->width = geometry.width;
		display->height = geometry.height;
		g_object_unref(monitor);
	}
	display->keys = UI_DISPLAY_KEYS_HARD;
	watch_night();
	display->night = night;
}

static GdkMonitor *shown_on; // the monitor whose size was sent, a ref

static void send_size(GdkMonitor *monitor)
{
	GdkRectangle geometry;
	gdk_monitor_get_geometry(monitor, &geometry);
	atl_upcall_display_changed(&(struct ui_display){geometry.width, geometry.height, UI_DISPLAY_UNKNOWN, UI_DISPLAY_UNKNOWN});
}

static void on_geometry(GdkMonitor *monitor, GParamSpec *property, gpointer data)
{
	send_size(monitor);
}

static void on_monitor(GdkSurface *surface, GdkMonitor *monitor, gpointer data)
{
	if (monitor == shown_on)
		return;
	if (shown_on)
		g_signal_handlers_disconnect_by_func(shown_on, on_geometry, NULL);
	g_set_object(&shown_on, monitor);
	g_signal_connect(monitor, "notify::geometry", G_CALLBACK(on_geometry), NULL);
	send_size(monitor);
}

// off one of two monitors: the size is that of the one left
static void on_monitor_left(GdkSurface *surface, GdkMonitor *left, gpointer data)
{
	GdkMonitor *monitor = gdk_display_get_monitor_at_surface(gdk_surface_get_display(surface), surface);
	if (left == shown_on && monitor)
		on_monitor(surface, monitor, NULL);
}

void update_config_for_window(GtkWindow *window)
{
	GdkSurface *surface = gtk_native_get_surface(GTK_NATIVE(window));
	g_signal_connect(surface, "enter-monitor", G_CALLBACK(on_monitor), NULL);
	g_signal_connect(surface, "leave-monitor", G_CALLBACK(on_monitor_left), NULL);
	// some compositors name the monitor only later
	GdkMonitor *monitor = gdk_display_get_monitor_at_surface(gdk_surface_get_display(surface), surface);
	if (monitor)
		on_monitor(surface, monitor, NULL);
}

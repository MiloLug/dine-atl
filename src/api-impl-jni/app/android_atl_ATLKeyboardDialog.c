// SPDX-License-Identifier: MIT
#include <gtk/gtk.h>

#include <gtk4-layer-shell.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLKeyboardDialog.h"
#include "src/backends/ui/gtk/gtk_ui.h"
#include "jni_calls.h"

#define OSK_NAME      "sm.puri.OSK0"
#define OSK_PATH      "/sm/puri/OSK0"
#define OSK_INTERFACE "sm.puri.OSK0"

static const char osk_xml[] =
	"<node>"
	"<interface name='" OSK_INTERFACE "'>"
	"<method name='SetVisible'><arg type='b' name='visible' direction='in'/></method>"
	"<property name='Visible' type='b' access='read'/>"
	"</interface>"
	"</node>";

static GtkWindow *keyboard;
static bool presented;      // Java's wish
static bool visible = true; // the shell's and the input method's
static GDBusConnection *session;

static void update(void)
{
	if (!keyboard)
		return;
	if (presented && visible)
		gtk_window_present(keyboard);
	else
		gtk_widget_set_visible(GTK_WIDGET(keyboard), FALSE);
}

// src/api-impl-jni/android_inputmethodservice_InputMethodService.c calls it too
void atlosk_set_visible(gboolean new_visible)
{
	if (visible == !!new_visible)
		return;
	visible = new_visible;
	update();
	if (!session)
		return;
	GVariantBuilder changed;
	g_variant_builder_init(&changed, G_VARIANT_TYPE("a{sv}"));
	g_variant_builder_add(&changed, "{sv}", "Visible", g_variant_new_boolean(visible));
	g_dbus_connection_emit_signal(session, NULL, OSK_PATH, "org.freedesktop.DBus.Properties", "PropertiesChanged",
	                              g_variant_new("(sa{sv}as)", OSK_INTERFACE, &changed, NULL), NULL);
}

static void on_method(GDBusConnection *connection, const char *sender, const char *path, const char *interface, const char *method,
                      GVariant *parameters, GDBusMethodInvocation *invocation, gpointer data)
{
	gboolean wanted;
	g_variant_get(parameters, "(b)", &wanted); // SetVisible is the only method GDBus lets through
	atlosk_set_visible(wanted);
	g_dbus_method_invocation_return_value(invocation, NULL);
}

static GVariant *on_get_property(GDBusConnection *connection, const char *sender, const char *path, const char *interface, const char *property,
                                 GError **error, gpointer data)
{
	return g_variant_new_boolean(visible);
}

static void on_bus(GDBusConnection *connection, const char *name, gpointer data)
{
	static const GDBusInterfaceVTable vtable = {.method_call = on_method, .get_property = on_get_property};
	GDBusNodeInfo *node = g_dbus_node_info_new_for_xml(osk_xml, NULL);
	if (g_dbus_connection_register_object(connection, OSK_PATH, node->interfaces[0], &vtable, NULL, NULL, NULL))
		session = g_object_ref(connection);
	g_dbus_node_info_unref(node);
}

JNIEXPORT jlong JNICALL Java_android_atl_ATLKeyboardDialog_nativeInit(JNIEnv *env, jobject this)
{
	jobject window = jc_get_Dialog_window(env, this);
	jobject decor = jc_get_Window_decorView(env, window);
	GtkWidget *root = gtk_widget_get_parent(GTK_WIDGET(_PTR(jc_get_View_widget(env, decor))));
	(*env)->DeleteLocalRef(env, decor);
	(*env)->DeleteLocalRef(env, window);

	keyboard = GTK_WINDOW(gtk_window_new());
	gtk_window_set_child(keyboard, root);
	input_attach_window(keyboard);
	if (gtk_layer_is_supported()) {
		gtk_layer_init_for_window(keyboard);
		gtk_layer_set_namespace(keyboard, "osk");
		gtk_layer_set_layer(keyboard, GTK_LAYER_SHELL_LAYER_TOP);
		gtk_layer_set_anchor(keyboard, GTK_LAYER_SHELL_EDGE_LEFT, TRUE);
		gtk_layer_set_anchor(keyboard, GTK_LAYER_SHELL_EDGE_RIGHT, TRUE);
		gtk_layer_set_anchor(keyboard, GTK_LAYER_SHELL_EDGE_BOTTOM, TRUE);
		gtk_layer_auto_exclusive_zone_enable(keyboard);
	}
	static guint name;
	if (!name)
		name = g_bus_own_name(G_BUS_TYPE_SESSION, OSK_NAME, G_BUS_NAME_OWNER_FLAGS_NONE, on_bus, NULL, NULL, NULL, NULL);
	return _INTPTR(keyboard);
}

JNIEXPORT void JNICALL Java_android_atl_ATLKeyboardDialog_nativePresent(JNIEnv *env, jobject this, jlong window)
{
	presented = true;
	update();
}

JNIEXPORT void JNICALL Java_android_atl_ATLKeyboardDialog_nativeHide(JNIEnv *env, jobject this, jlong window)
{
	presented = false;
	update();
}

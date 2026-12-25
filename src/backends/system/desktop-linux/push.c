/* SPDX-License-Identifier: MIT */
#include <gio/gio.h>
#include <stdio.h>

#include "src/shared/upcall.h"
#include "src/slots/system.h"
#include "unifiedpush-connector.h"

/* UnifiedPush over D-Bus with KDE's distributor. D-Bus objects belong to the main loop. */

#define DISTRIBUTOR "org.unifiedpush.Distributor.kde"

bool system_push_available(void)
{
	return true;
}

static gboolean message(Connector1 *connector, GDBusMethodInvocation *invocation, const char *token, const char *text, const char *id,
                        gpointer pkg)
{
	// text ends at the first zero byte
	GVariant *bytes = g_variant_get_child_value(g_dbus_method_invocation_get_parameters(invocation), 1);
	gsize length;
	const void *data = g_variant_get_fixed_array(bytes, &length, 1);
	atl_upcall_push_message(pkg, token, data, length);
	g_variant_unref(bytes);
	connector1_complete_message(connector, invocation);
	return TRUE;
}

static gboolean new_endpoint(Connector1 *connector, GDBusMethodInvocation *invocation, const char *token, const char *endpoint, gpointer pkg)
{
	atl_upcall_push_endpoint(pkg, token, endpoint);
	connector1_complete_new_endpoint(connector, invocation);
	return TRUE;
}

static GDBusConnection *session_bus(void)
{
	GError *error = NULL;
	GDBusConnection *bus = g_bus_get_sync(G_BUS_TYPE_SESSION, NULL, &error);
	if (!bus) {
		fprintf(stderr, "push: no session bus: %s\n", error->message);
		g_error_free(error);
	}
	return bus;
}

static gboolean export(gpointer data)
{
	char *pkg = data; // the connector's for good
	GDBusConnection *bus = session_bus();
	if (!bus) {
		g_free(pkg);
		return G_SOURCE_REMOVE;
	}
	Connector1 *connector = connector1_skeleton_new();
	g_signal_connect(connector, "handle-message", G_CALLBACK(message), pkg);
	g_signal_connect(connector, "handle-new-endpoint", G_CALLBACK(new_endpoint), pkg);
	GError *error = NULL;
	if (g_dbus_interface_skeleton_export(G_DBUS_INTERFACE_SKELETON(connector), bus, "/org/unifiedpush/Connector", &error)) {
		g_bus_own_name_on_connection(bus, pkg, G_BUS_NAME_OWNER_FLAGS_NONE, NULL, NULL, NULL, NULL);
	} else {
		fprintf(stderr, "push: can't serve %s: %s\n", pkg, error->message);
		g_error_free(error);
	}
	g_object_unref(bus);
	return G_SOURCE_REMOVE;
}

void system_push_export(const char *pkg)
{
	if (!g_dbus_is_name(pkg) || g_dbus_is_unique_name(pkg)) {
		fprintf(stderr, "push: %s is no bus name\n", pkg);
		return;
	}
	g_idle_add(export, g_strdup(pkg));
}

static void registered(GObject *bus, GAsyncResult *result, gpointer data)
{
	GError *error = NULL;
	GVariant *reply = g_dbus_connection_call_finish(G_DBUS_CONNECTION(bus), result, &error);
	if (!reply) {
		fprintf(stderr, "push: can't register: %s\n", error->message);
		g_error_free(error);
		return;
	}
	const char *answer, *reason;
	g_variant_get(reply, "(&s&s)", &answer, &reason);
	if (!g_str_equal(answer, "REGISTRATION_SUCCEEDED"))
		fprintf(stderr, "push: the distributor answered %s: %s\n", answer, reason);
	g_variant_unref(reply);
}

struct registration {
	char *pkg, *token;
};

static gboolean ask(gpointer data)
{
	struct registration *registration = data;
	GDBusConnection *bus = session_bus();
	if (bus) {
		g_dbus_connection_call(bus, DISTRIBUTOR, "/org/unifiedpush/Distributor", "org.unifiedpush.Distributor1", "Register",
		                       g_variant_new("(sss)", registration->pkg, registration->token, ""), G_VARIANT_TYPE("(ss)"),
		                       G_DBUS_CALL_FLAGS_NONE, -1, NULL, registered, NULL);
		g_object_unref(bus);
	}
	g_free(registration->pkg);
	g_free(registration->token);
	g_free(registration);
	return G_SOURCE_REMOVE;
}

// after the export it follows: both go through the main loop in the order of the calls
void system_push_register(const char *pkg, const char *token)
{
	struct registration *registration = g_new(struct registration, 1);
	*registration = (struct registration){g_strdup(pkg), g_strdup(token)};
	g_idle_add(ask, registration);
}

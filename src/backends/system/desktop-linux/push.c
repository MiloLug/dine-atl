#include <gio/gio.h>
#include <stdio.h>

#include "src/shared/upcall.h"
#include "src/slots/system.h"

#include "unifiedpush-connector.h"
#include "unifiedpush-distributor.h"

/* UnifiedPush over D-Bus: a package owns its name on the session bus and serves the connector
 * there; KDE's distributor calls it. */

bool system_push_available(void)
{
	return true;
}

static void on_bus_acquired(GDBusConnection *connection, const char *name, gpointer user_data)
{
	g_dbus_interface_skeleton_export(G_DBUS_INTERFACE_SKELETON(user_data), connection, "/org/unifiedpush/Connector", NULL);
}

static gboolean on_new_endpoint(Connector1 *connector, GDBusMethodInvocation *invocation, const char *token,
                                const char *endpoint, gpointer pkg)
{
	atl_upcall_push_endpoint(pkg, token, endpoint);
	connector1_complete_new_endpoint(connector, invocation);
	return TRUE;
}

// the generated code hands `ay` over as a NUL-ended string: the bytes come from the call itself
static gboolean on_message(Connector1 *connector, GDBusMethodInvocation *invocation, const char *token,
                           const char *as_string, const char *id, gpointer pkg)
{
	GVariant *message = g_variant_get_child_value(g_dbus_method_invocation_get_parameters(invocation), 1);
	gsize size;
	const void *bytes = g_variant_get_fixed_array(message, &size, 1);
	atl_upcall_push_message(pkg, token, bytes, size);
	g_variant_unref(message);
	connector1_complete_message(connector, invocation);
	return TRUE;
}

// the connector and its package string live as long as the process
void system_push_export(const char *pkg)
{
	Connector1 *connector = connector1_skeleton_new();
	char *name = g_strdup(pkg);
	g_signal_connect(connector, "handle-new-endpoint", G_CALLBACK(on_new_endpoint), name);
	g_signal_connect(connector, "handle-message", G_CALLBACK(on_message), name);
	g_bus_own_name(G_BUS_TYPE_SESSION, name, G_BUS_NAME_OWNER_FLAGS_NONE, on_bus_acquired, NULL, NULL, connector, NULL);
}

static void registered(GObject *proxy, GAsyncResult *res, gpointer user_data)
{
	char *result = NULL, *reason = NULL;
	GError *error = NULL;
	if (distributor1_call_register_finish(DISTRIBUTOR1(proxy), &result, &reason, res, &error)) {
		printf("system: push register: %s %s\n", result, reason);
		g_free(result);
		g_free(reason);
	} else {
		printf("system: push register: %s\n", error->message);
		g_error_free(error);
	}
	fflush(stdout);
	g_object_unref(proxy);
}

void system_push_register(const char *pkg, const char *token)
{
	GError *error = NULL;
	GDBusConnection *connection = g_bus_get_sync(G_BUS_TYPE_SESSION, NULL, &error);
	Distributor1 *distributor = connection ? distributor1_proxy_new_sync(connection, 0, "org.unifiedpush.Distributor.kde",
	                                                                     "/org/unifiedpush/Distributor", NULL, &error)
	                                       : NULL;
	if (distributor)
		distributor1_call_register(distributor, pkg, token, "", NULL, registered, NULL);
	else {
		printf("system: push register: %s\n", error->message);
		fflush(stdout);
		g_error_free(error);
	}
	if (connection)
		g_object_unref(connection);
}

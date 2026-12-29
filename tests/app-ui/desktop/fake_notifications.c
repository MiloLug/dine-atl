/* SPDX-License-Identifier: MIT */
/* fake_notifications COMMAND...: runs COMMAND with a notification server on the session bus that shows
 * nothing and prints what it is told, and when a media player comes and goes. For a private bus
 * (private-bus.conf): it refuses a bus that already has a server. */

#include <gio/gio.h>
#include <signal.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/wait.h>
#include <unistd.h>

#define MPRIS "org.mpris.MediaPlayer2."

static const char xml[] =
    "<node><interface name='org.freedesktop.Notifications'>"
    "<method name='GetCapabilities'><arg type='as' direction='out'/></method>"
    "<method name='GetServerInformation'><arg type='s' direction='out'/><arg type='s' direction='out'/>"
    "<arg type='s' direction='out'/><arg type='s' direction='out'/></method>"
    "<method name='Notify'><arg type='s' direction='in'/><arg type='u' direction='in'/><arg type='s' direction='in'/>"
    "<arg type='s' direction='in'/><arg type='s' direction='in'/><arg type='as' direction='in'/>"
    "<arg type='a{sv}' direction='in'/><arg type='i' direction='in'/><arg type='u' direction='out'/></method>"
    "<method name='CloseNotification'><arg type='u' direction='in'/></method>"
    "<signal name='NotificationClosed'><arg type='u'/><arg type='u'/></signal>"
    "</interface></node>";

static guint32 last;

static void called(GDBusConnection *bus, const char *sender, const char *path, const char *interface, const char *method,
                   GVariant *args, GDBusMethodInvocation *invocation, gpointer data)
{
	GVariant *reply = NULL;
	if (g_str_equal(method, "GetCapabilities")) {
		const char *body[] = {"body", NULL};
		reply = g_variant_new("(^as)", body);
	} else if (g_str_equal(method, "GetServerInformation")) {
		reply = g_variant_new("(ssss)", "fake", "dine", "1", "1.2");
	} else if (g_str_equal(method, "Notify")) {
		guint32 replaces;
		const char *title;
		g_variant_get_child(args, 1, "u", &replaces);
		g_variant_get_child(args, 3, "&s", &title);
		guint32 id = replaces ? replaces : ++last;
		char *image = NULL, *icon = NULL;
		GVariant *hints = g_variant_get_child_value(args, 6);
		if (g_variant_lookup(hints, "image-path", "s", &image) && g_file_test(image, G_FILE_TEST_IS_REGULAR))
			icon = g_path_get_basename(image);
		printf("desktop: notify %u %s %s%s%s\n", id, replaces ? "replaces" : "new", title, icon ? " icon=" : "", icon ?: "");
		g_free(icon);
		g_free(image);
		g_variant_unref(hints);
		reply = g_variant_new("(u)", id);
	} else {
		guint32 id;
		g_variant_get(args, "(u)", &id);
		printf("desktop: close %u\n", id);
	}
	g_dbus_method_invocation_return_value(invocation, reply);
}

static void owner_changed(GDBusConnection *bus, const char *sender, const char *path, const char *interface, const char *signal,
                          GVariant *args, gpointer data)
{
	const char *name, *old, *new;
	g_variant_get(args, "(&s&s&s)", &name, &old, &new);
	if (g_str_has_prefix(name, MPRIS))
		printf("desktop: player %s %s\n", name + strlen(MPRIS), *new ? "shown" : "gone");
}

static void acquired(GDBusConnection *bus, const char *name, gpointer ready)
{
	if (write(GPOINTER_TO_INT(ready), "1", 1) != 1)
		_exit(1);
}

static void lost(GDBusConnection *bus, const char *name, gpointer ready)
{
	fprintf(stderr, "fake_notifications: no session bus, or one with a notification server\n");
	_exit(1);
}

static bool alone(GDBusConnection *bus)
{
	GVariant *reply = g_dbus_connection_call_sync(bus, "org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus", "ListNames",
	                                              NULL, G_VARIANT_TYPE("(as)"), G_DBUS_CALL_FLAGS_NONE, -1, NULL, NULL);
	if (!reply)
		return true;
	char **names;
	bool others = false;
	g_variant_get(reply, "(^as)", &names);
	for (char **name = names; *name; name++)
		others |= **name == ':' && !g_str_equal(*name, g_dbus_connection_get_unique_name(bus));
	g_strfreev(names);
	g_variant_unref(reply);
	return !others;
}

// The bus tells of a client's end only after it has passed on all that the client sent.
static void ended(GPid pid, int status, gpointer bus)
{
	for (int i = 0; i < 200 && !alone(bus); i++)
		g_usleep(10000);
	while (g_main_context_iteration(NULL, FALSE))
		;
	if (WIFSIGNALED(status)) {
		signal(WTERMSIG(status), SIG_DFL);
		raise(WTERMSIG(status));
	}
	exit(WEXITSTATUS(status));
}

static void serve(int ready, pid_t command)
{
	static const GDBusInterfaceVTable vtable = {.method_call = called};
	setvbuf(stdout, NULL, _IOLBF, 0);
	GDBusConnection *bus = g_bus_get_sync(G_BUS_TYPE_SESSION, NULL, NULL);
	if (!bus)
		lost(NULL, NULL, NULL);
	GDBusNodeInfo *info = g_dbus_node_info_new_for_xml(xml, NULL);
	g_dbus_connection_register_object(bus, "/org/freedesktop/Notifications", info->interfaces[0], &vtable, NULL, NULL, NULL);
	g_dbus_connection_signal_subscribe(bus, "org.freedesktop.DBus", "org.freedesktop.DBus", "NameOwnerChanged",
	                                   "/org/freedesktop/DBus", NULL, G_DBUS_SIGNAL_FLAGS_NONE, owner_changed, NULL, NULL);
	g_bus_own_name_on_connection(bus, "org.freedesktop.Notifications", G_BUS_NAME_OWNER_FLAGS_DO_NOT_QUEUE, acquired, lost,
	                             GINT_TO_POINTER(ready), NULL);
	g_child_watch_add(command, ended, bus);
	g_main_loop_run(g_main_loop_new(NULL, FALSE));
}

int main(int argc, char **argv)
{
	int ready[2];
	char byte;
	if (argc < 2 || pipe(ready))
		return 2;
	pid_t parent = getpid(), command = fork();
	if (command < 0)
		return 2;
	if (command) {
		close(ready[0]);
		serve(ready[1], command);
	}
	close(ready[1]);
	prctl(PR_SET_PDEATHSIG, SIGKILL); // COMMAND must not outlive its desktop
	if (getppid() != parent)
		return 1;
	if (read(ready[0], &byte, 1) != 1)
		return 1;
	close(ready[0]);
	execvp(argv[1], argv + 1);
	perror(argv[1]);
	return 1;
}

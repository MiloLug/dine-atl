/* SPDX-License-Identifier: MIT */
/* The desktop-linux location backend against a fake location portal on a private bus (run under
 * dbus-run-session with portal-bus.conf): one session at EXACT while gps runs, else NEIGHBORHOOD, at
 * the smallest interval in seconds, clamped, restarted when that changes, not while a start is in
 * flight; fixes to every running provider, their time and unknowns; NotAllowed at CreateSession or
 * Start turning the switch off, the failed session asked again only after a stop, then turning it on. */

#include <float.h>
#include <gio/gio.h>
#include <stdarg.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/upcall.h"
#include "src/slots/device.h"

#define ELAPSED_NOW 5000000000000LL

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static int fixes[2], changes;
static struct device_location_fix got[2];
static GString *calls; // the fake portal's: "create <accuracy> <time> <distance>", "start", "close", "denied"
enum { ALLOW, DENY_CREATE, DENY_START };
static _Atomic int deny;

void atl_upcall_location_fix(int index, const struct device_location_fix *fix)
{
	pthread_mutex_lock(&lock);
	fixes[index]++;
	got[index] = *fix;
	pthread_mutex_unlock(&lock);
}

void atl_upcall_location_changed(void)
{
	pthread_mutex_lock(&lock);
	changes++;
	pthread_mutex_unlock(&lock);
}

int64_t atl_elapsed_ns(void)
{
	return ELAPSED_NOW;
}

static GDBusConnection *bus; // the fake portal's own connection
static char *client, *session;
static GDBusNodeInfo *node;

static const char XML[] =
	"<node>"
	"<interface name='org.freedesktop.portal.Location'>"
	"<method name='CreateSession'><arg type='a{sv}' direction='in'/><arg type='o' direction='out'/></method>"
	"<method name='Start'><arg type='o' direction='in'/><arg type='s' direction='in'/>"
	"<arg type='a{sv}' direction='in'/><arg type='o' direction='out'/></method>"
	"</interface>"
	"<interface name='org.freedesktop.portal.Session'><method name='Close'/></interface>"
	"</node>";

static void log_call(const char *format, ...)
{
	va_list args;
	va_start(args, format);
	pthread_mutex_lock(&lock);
	g_string_append_vprintf(calls, format, args);
	pthread_mutex_unlock(&lock);
	va_end(args);
}

// libportal's object paths: the client's unique name without ':', '.' as '_'
static char *path_of(const char *prefix, const char *sender, const char *token)
{
	char *name = g_strdup(sender + 1);
	g_strdelimit(name, ".", '_');
	char *path = g_strconcat(prefix, name, "/", token, NULL);
	g_free(name);
	return path;
}

static guint session_object; // libportal keeps one session at a time

static void session_call(GDBusConnection *connection, const char *sender, const char *path, const char *interface,
                         const char *method, GVariant *parameters, GDBusMethodInvocation *invocation, gpointer data)
{
	log_call("close\n");
	g_dbus_connection_unregister_object(connection, session_object);
	g_dbus_method_invocation_return_value(invocation, NULL);
}

static _Atomic bool hold; // Start's answer waits for release()
static GDBusMethodInvocation *held;
static char *held_request;

static void answer(GDBusMethodInvocation *invocation, char *request)
{
	g_dbus_method_invocation_return_value(invocation, g_variant_new("(o)", request));
	// libportal adds no match rules: both signals go to the client by name
	g_dbus_connection_emit_signal(bus, client, request, "org.freedesktop.portal.Request", "Response",
	                              g_variant_new("(u@a{sv})", 0, g_variant_new_array(G_VARIANT_TYPE("{sv}"), NULL, 0)),
	                              NULL);
	g_free(request);
}

static void release(bool denied)
{
	pthread_mutex_lock(&lock);
	hold = false;
	GDBusMethodInvocation *invocation = held;
	char *request = held_request;
	held = NULL;
	pthread_mutex_unlock(&lock);
	if (!invocation)
		return;
	if (!denied) {
		answer(invocation, request);
		return;
	}
	log_call("denied\n");
	g_dbus_method_invocation_return_dbus_error(invocation, "org.freedesktop.portal.Error.NotAllowed",
	                                           "Location services disabled");
	g_free(request);
}

static void location_call(GDBusConnection *connection, const char *sender, const char *path, const char *interface,
                          const char *method, GVariant *parameters, GDBusMethodInvocation *invocation, gpointer data)
{
	GVariant *options = g_variant_get_child_value(parameters, !strcmp(method, "Start") ? 2 : 0);
	if (!strcmp(method, "CreateSession")) {
		if (deny == DENY_CREATE) {
			log_call("denied\n");
			g_dbus_method_invocation_return_dbus_error(invocation, "org.freedesktop.portal.Error.NotAllowed",
			                                           "Location services disabled");
			g_variant_unref(options);
			return;
		}
		const char *token;
		guint32 accuracy, time, distance;
		g_variant_lookup(options, "session_handle_token", "&s", &token);
		g_variant_lookup(options, "accuracy", "u", &accuracy);
		g_variant_lookup(options, "time-threshold", "u", &time);
		g_variant_lookup(options, "distance-threshold", "u", &distance);
		log_call("create %u %u %u\n", accuracy, time, distance);
		char *created = path_of("/org/freedesktop/portal/desktop/session/", sender, token);
		static const GDBusInterfaceVTable vtable = {session_call};
		session_object = g_dbus_connection_register_object(connection, created, node->interfaces[1], &vtable, NULL, NULL, NULL);
		g_dbus_method_invocation_return_value(invocation, g_variant_new("(o)", created));
		g_free(created);
	} else {
		const char *token;
		g_variant_lookup(options, "handle_token", "&s", &token);
		char *request = path_of("/org/freedesktop/portal/desktop/request/", sender, token);
		if (deny == DENY_START) {
			log_call("denied\n");
			g_dbus_method_invocation_return_dbus_error(invocation, "org.freedesktop.portal.Error.NotAllowed",
			                                           "Location services disabled");
			g_free(request);
			g_variant_unref(options);
			return;
		}
		log_call("start\n");
		pthread_mutex_lock(&lock);
		g_free(client);
		client = g_strdup(sender);
		g_free(session);
		g_variant_get_child(parameters, 0, "o", &session);
		bool holding = hold;
		if (holding) {
			held = invocation;
			held_request = request;
		}
		pthread_mutex_unlock(&lock);
		if (!holding)
			answer(invocation, request);
	}
	g_variant_unref(options);
}

static pthread_mutex_t ready_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t ready_cond = PTHREAD_COND_INITIALIZER;
static bool ready;

static void *serve(void *data)
{
	GMainContext *context = g_main_context_new();
	g_main_context_push_thread_default(context);
	GError *error = NULL;
	bus = g_dbus_connection_new_for_address_sync(g_getenv("DBUS_SESSION_BUS_ADDRESS"),
	                                             G_DBUS_CONNECTION_FLAGS_AUTHENTICATION_CLIENT
	                                                     | G_DBUS_CONNECTION_FLAGS_MESSAGE_BUS_CONNECTION,
	                                             NULL, NULL, &error);
	if (!bus) {
		printf("FAIL: no private bus (run under dbus-run-session): %s\n", error->message);
		exit(1);
	}
	node = g_dbus_node_info_new_for_xml(XML, NULL);
	static const GDBusInterfaceVTable vtable = {location_call};
	g_dbus_connection_register_object(bus, "/org/freedesktop/portal/desktop", node->interfaces[0], &vtable, NULL,
	                                  NULL, NULL);
	GVariant *reply = g_dbus_connection_call_sync(bus, "org.freedesktop.DBus", "/org/freedesktop/DBus",
	                                              "org.freedesktop.DBus", "RequestName",
	                                              g_variant_new("(su)", "org.freedesktop.portal.Desktop", 4),
	                                              G_VARIANT_TYPE("(u)"), 0, -1, NULL, NULL);
	guint32 owned = 0;
	if (reply)
		g_variant_get(reply, "(u)", &owned);
	if (owned != 1) {
		printf("FAIL: the fake portal didn't get its name\n");
		exit(1);
	}
	pthread_mutex_lock(&ready_lock);
	ready = true;
	pthread_cond_broadcast(&ready_cond);
	pthread_mutex_unlock(&ready_lock);
	g_main_loop_run(g_main_loop_new(context, FALSE));
	return NULL;
}

static void emit_fix(double altitude, double speed, double heading, gint64 seconds, gint64 microseconds)
{
	GVariantBuilder location;
	g_variant_builder_init(&location, G_VARIANT_TYPE_VARDICT);
	g_variant_builder_add(&location, "{sv}", "Latitude", g_variant_new_double(50.1));
	g_variant_builder_add(&location, "{sv}", "Longitude", g_variant_new_double(14.4));
	g_variant_builder_add(&location, "{sv}", "Accuracy", g_variant_new_double(10));
	g_variant_builder_add(&location, "{sv}", "Altitude", g_variant_new_double(altitude));
	g_variant_builder_add(&location, "{sv}", "Speed", g_variant_new_double(speed));
	g_variant_builder_add(&location, "{sv}", "Heading", g_variant_new_double(heading));
	g_variant_builder_add(&location, "{sv}", "Description", g_variant_new_string(""));
	g_variant_builder_add(&location, "{sv}", "Timestamp", g_variant_new("(tt)", seconds, microseconds));
	pthread_mutex_lock(&lock);
	g_dbus_connection_emit_signal(bus, client, "/org/freedesktop/portal/desktop", "org.freedesktop.portal.Location",
	                              "LocationUpdated", g_variant_new("(oa{sv})", session, &location), NULL);
	pthread_mutex_unlock(&lock);
}

static bool calls_end(const char *tail)
{
	pthread_mutex_lock(&lock);
	bool ends = g_str_has_suffix(calls->str, tail);
	pthread_mutex_unlock(&lock);
	return ends;
}

static bool wait_calls(const char *tail)
{
	for (int i = 0; i < 500 && !calls_end(tail); i++)
		g_usleep(10000);
	return calls_end(tail);
}

static bool wait_counts(int gps, int network, int changed)
{
	for (int i = 0; i < 500; i++) {
		pthread_mutex_lock(&lock);
		bool now = fixes[0] == gps && fixes[1] == network && changes == changed;
		pthread_mutex_unlock(&lock);
		if (now)
			return true;
		g_usleep(10000);
	}
	return false;
}

static int count(const char *line)
{
	pthread_mutex_lock(&lock);
	int n = 0;
	for (const char *at = calls->str; (at = strstr(at, line)); at += strlen(line))
		n++;
	pthread_mutex_unlock(&lock);
	return n;
}

int main(void)
{
	alarm(30);
	setvbuf(stdout, NULL, _IOLBF, 0); // a SIGALRM keeps the failures printed before it
	calls = g_string_new("");
	pthread_t thread;
	pthread_create(&thread, NULL, serve, NULL);
	pthread_mutex_lock(&ready_lock);
	while (!ready)
		pthread_cond_wait(&ready_cond, &ready_lock);
	pthread_mutex_unlock(&ready_lock);

	const struct device_location_provider *providers;
	check(device_location_providers(&providers) == 2 && !strcmp(providers[0].name, "gps")
	              && !strcmp(providers[1].name, "network"),
	      "gps, then network");
	check(device_location_enabled(), "the switch on before the portal says otherwise");

	device_location_start(0, 1500);
	check(wait_calls("create 5 1 0\nstart\n"), "gps: a session at EXACT, the interval in whole seconds, no distance");
	gint64 now_s = g_get_real_time() / G_USEC_PER_SEC;
	emit_fix(300, -1, -1, now_s - 1, 250000);
	check(wait_counts(1, 0, 0), "the fix reaches gps only");
	struct device_location_fix fix = got[0];
	check(fix.latitude == 50.1 && fix.longitude == 14.4 && fix.altitude == 300 && fix.accuracy == 10,
	      "the fix's values");
	check(fix.has == (DEVICE_FIX_ACCURACY | DEVICE_FIX_ALTITUDE), "unknown speed and heading (-1) left out");
	check(fix.time_ms == (now_s - 1) * 1000 + 250, "its time from seconds and microseconds");
	check(fix.elapsed_ns < ELAPSED_NOW - 500000000LL && fix.elapsed_ns > ELAPSED_NOW - 5000000000LL,
	      "its elapsed time less its age");
	struct device_location_fix last;
	check(device_location_last(0, &last) && last.time_ms == fix.time_ms && !device_location_last(1, &last),
	      "the last fix of the running provider only");

	device_location_start(1, 5000);
	g_usleep(300000);
	check(count("create") == 1, "network beside gps: the same session");
	emit_fix(-DBL_MAX, 3, 90, now_s, 0);
	check(wait_counts(2, 1, 0), "a fix reaches both");
	check(got[1].has == (DEVICE_FIX_ACCURACY | DEVICE_FIX_SPEED | DEVICE_FIX_BEARING) && got[1].bearing == 90,
	      "unknown altitude (-DBL_MAX) left out");

	device_location_stop(0);
	check(wait_calls("start\nclose\ncreate 3 5 0\nstart\n"), "without gps: a new session at NEIGHBORHOOD");
	device_location_stop(1);
	check(wait_calls("start\nclose\n"), "the last stop closes it");

	hold = true;
	device_location_start(0, 1000);
	check(wait_calls("close\ncreate 5 1 0\nstart\n"), "a start");
	device_location_start(0, 3000);
	g_usleep(300000);
	check(calls_end("close\ncreate 5 1 0\nstart\n"), "a change while it's in flight waits for its answer");
	release(false);
	check(wait_calls("close\ncreate 5 1 0\nstart\nclose\ncreate 5 3 0\nstart\n"), "then that session closes for the new one");
	device_location_stop(0);
	check(wait_calls("start\nclose\n"), "and closes at the stop");
	device_location_start(0, INT64_MAX);
	check(wait_calls("close\ncreate 5 4294967295 0\nstart\n"), "an interval past the portal's: its largest");
	device_location_stop(0);
	check(wait_calls("4294967295 0\nstart\nclose\n"), "a stop");

	deny = DENY_CREATE;
	device_location_start(0, 1000);
	check(wait_counts(2, 1, 1) && !device_location_enabled(), "NotAllowed turns the switch off");
	device_location_start(1, 5000);
	g_usleep(300000);
	check(count("denied") == 1, "a start that leaves the failed session as it was doesn't ask again");
	device_location_stop(1);
	device_location_stop(0);
	deny = ALLOW;
	device_location_start(0, 1000);
	check(wait_calls("denied\ncreate 5 1 0\nstart\n") && wait_counts(2, 1, 2) && device_location_enabled(),
	      "after a stop the same session is asked again, and turns the switch on");
	device_location_stop(0);
	check(wait_calls("start\nclose\n"), "a stop closes it");

	deny = DENY_START;
	device_location_start(0, 1000);
	check(wait_calls("create 5 1 0\ndenied\nclose\n") && wait_counts(2, 1, 3) && !device_location_enabled(),
	      "NotAllowed at Start: the switch off, the session closed");
	deny = ALLOW;
	device_location_start(0, 3000);
	check(wait_calls("create 5 3 0\nstart\n") && wait_counts(2, 1, 4), "libportal forgets that session: a new one starts");
	device_location_stop(0);
	check(wait_calls("start\nclose\n"), "and closes at the stop");

	hold = true;
	device_location_start(0, 1000);
	check(wait_calls("close\ncreate 5 1 0\nstart\n"), "a start held");
	device_location_stop(0);
	device_location_start(0, 1000);
	g_usleep(300000);
	release(true);
	check(wait_calls("start\ndenied\nclose\ncreate 5 1 0\nstart\n") && wait_counts(2, 1, 6) && device_location_enabled(),
	      "a stop while a start is in flight: its failed session asked again at once");
	device_location_stop(0);

	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}

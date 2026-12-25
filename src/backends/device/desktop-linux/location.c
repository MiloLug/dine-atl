/*
 * Portions Copyright (C) 2008 The Android Open Source Project, from frameworks/base
 * services/core/java/com/android/server/location/GnssLocationProvider.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md.
 */
#include <float.h>
#include <libportal/portal.h>
#include <pthread.h>
#include <stdio.h>
#include <string.h>

#include "src/shared/upcall.h"
#include "src/slots/device.h"

/* Both providers are one session of the location portal, at EXACT while gps runs: libportal keeps
 * one session per XdpPortal, and its LocationUpdated subscription doesn't tell sessions apart. The
 * portal and its session live on a thread of their own; start and stop only ask it to apply. */

enum { GPS, NETWORK, PROVIDERS };

static const struct device_location_provider providers[] = {
	/* Copyright (C) 2008 The Android Open Source Project: GnssLocationProvider's PROPERTIES */
	[GPS] = {.name = "gps", .accuracy = 1, .power = 3, // Criteria.ACCURACY_FINE, POWER_HIGH
	         .requires_network = true, .requires_satellite = true,
	         .supports_altitude = true, .supports_speed = true, .supports_bearing = true},
	[NETWORK] = {.name = "network", .accuracy = 2, .power = 1, // Criteria.ACCURACY_COARSE, POWER_LOW
	             .requires_network = true, .requires_cell = true},
};

static pthread_once_t once = PTHREAD_ONCE_INIT;
static GMainContext *context;

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static int64_t wanted[PROVIDERS] = {-1, -1}; // under lock; the interval each runs at, -1: stopped
static bool enabled = true;                  // under lock; NotAllowed says the switch is off
// under lock; a stop that left no provider: apply may run only after the start that follows it
static bool all_stopped;
static struct device_location_fix last[PROVIDERS]; // under lock
static bool has_last[PROVIDERS];                   // under lock

// on the thread
struct session {
	bool on;
	XdpLocationAccuracy accuracy;
	guint time_s;
};
static XdpPortal *portal;
static struct session session, failed;
static bool starting; // a start's answer hasn't come: libportal can't stop or restart a session before it

static void set_enabled(bool now)
{
	pthread_mutex_lock(&lock);
	bool changed = enabled != now;
	enabled = now;
	pthread_mutex_unlock(&lock);
	if (changed)
		atl_upcall_location_changed();
}

static bool same(const struct session *a, const struct session *b)
{
	return a->on == b->on && (!a->on || (a->accuracy == b->accuracy && a->time_s == b->time_s));
}

static gboolean apply(gpointer data);

// on the thread
static void started(GObject *source, GAsyncResult *result, gpointer data)
{
	GError *error = NULL;
	starting = false;
	if (xdp_portal_location_monitor_start_finish(portal, result, &error)) {
		set_enabled(true);
	} else {
		fprintf(stderr, "device: location portal: %s\n", error->message);
		g_autofree char *name = g_dbus_error_get_remote_error(error);
		g_error_free(error);
		// libportal keeps a session whose Start failed, and would answer every later start with it
		xdp_portal_location_monitor_stop(portal);
		failed = session;
		session.on = false;
		if (name && !strcmp(name, "org.freedesktop.portal.Error.NotAllowed"))
			set_enabled(false);
	}
	apply(NULL);
}

// on the thread
static gboolean apply(gpointer data)
{
	if (!portal || starting)
		return G_SOURCE_REMOVE;
	struct session want = {.on = false};
	int64_t interval = -1;
	pthread_mutex_lock(&lock);
	for (int i = 0; i < PROVIDERS; i++) {
		if (wanted[i] >= 0 && (interval < 0 || wanted[i] < interval))
			interval = wanted[i];
	}
	if (interval >= 0)
		want = (struct session){true, wanted[GPS] >= 0 ? XDP_LOCATION_ACCURACY_EXACT : XDP_LOCATION_ACCURACY_NEIGHBORHOOD,
		                        MIN(interval / 1000, G_MAXUINT)};
	// a failed session is asked again only after every provider stopped, or for another session
	if (all_stopped)
		failed = (struct session){.on = false};
	all_stopped = false;
	pthread_mutex_unlock(&lock);
	if (same(&want, &session) || (want.on && same(&want, &failed)))
		return G_SOURCE_REMOVE;
	if (session.on)
		xdp_portal_location_monitor_stop(portal);
	session = want;
	failed = (struct session){.on = false};
	if (want.on) {
		starting = true;
		xdp_portal_location_monitor_start(portal, NULL, 0, want.time_s, want.accuracy, XDP_LOCATION_MONITOR_FLAG_NONE,
		                                  NULL, started, NULL);
	}
	return G_SOURCE_REMOVE;
}

// on the thread
static void updated(XdpPortal *self, gdouble latitude, gdouble longitude, gdouble altitude, gdouble accuracy,
                    gdouble speed, gdouble heading, gchar *description, gint64 timestamp_s, gint64 timestamp_us,
                    gpointer data)
{
	// the portal passes GeoClue's location on: unknown altitude -DBL_MAX, speed and heading -1
	struct device_location_fix fix = {
		.latitude = latitude,
		.longitude = longitude,
		.altitude = altitude,
		.speed = speed,
		.bearing = heading,
		.accuracy = accuracy,
		.has = (accuracy >= 0 ? DEVICE_FIX_ACCURACY : 0) | (altitude > -DBL_MAX ? DEVICE_FIX_ALTITUDE : 0)
		       | (speed >= 0 ? DEVICE_FIX_SPEED : 0) | (heading >= 0 ? DEVICE_FIX_BEARING : 0),
		.time_ms = timestamp_s * 1000 + timestamp_us / 1000,
	};
	int64_t age_ns = (g_get_real_time() - (timestamp_s * G_USEC_PER_SEC + timestamp_us)) * 1000;
	fix.elapsed_ns = atl_elapsed_ns() - (age_ns > 0 ? age_ns : 0);
	bool to[PROVIDERS];
	pthread_mutex_lock(&lock);
	for (int i = 0; i < PROVIDERS; i++) {
		to[i] = wanted[i] >= 0;
		if (to[i]) {
			last[i] = fix;
			has_last[i] = true;
		}
	}
	pthread_mutex_unlock(&lock);
	for (int i = 0; i < PROVIDERS; i++) {
		if (to[i])
			atl_upcall_location_fix(i, &fix);
	}
}

static void *run(void *data)
{
	g_main_context_push_thread_default(context);
	GError *error = NULL;
	portal = xdp_portal_initable_new(&error);
	if (!portal) {
		fprintf(stderr, "device: no location portal: %s\n", error->message);
		g_error_free(error);
	} else {
		g_signal_connect(portal, "location-updated", G_CALLBACK(updated), NULL);
	}
	g_main_loop_run(g_main_loop_new(context, FALSE));
	return NULL;
}

static void start_thread(void)
{
	context = g_main_context_new();
	pthread_t thread;
	if (pthread_create(&thread, NULL, run, NULL))
		fprintf(stderr, "device: no location thread\n");
	else
		pthread_detach(thread);
}

static void want(int index, int64_t interval_ms)
{
	pthread_once(&once, start_thread);
	pthread_mutex_lock(&lock);
	wanted[index] = interval_ms;
	if (wanted[GPS] < 0 && wanted[NETWORK] < 0)
		all_stopped = true;
	pthread_mutex_unlock(&lock);
	g_main_context_invoke(context, apply, NULL);
}

int device_location_providers(const struct device_location_provider **list)
{
	*list = providers;
	return PROVIDERS;
}

bool device_location_enabled(void)
{
	pthread_mutex_lock(&lock);
	bool now = enabled;
	pthread_mutex_unlock(&lock);
	return now;
}

void device_location_start(int index, int64_t interval_ms)
{
	want(index, interval_ms);
}

void device_location_stop(int index)
{
	want(index, -1);
}

bool device_location_last(int index, struct device_location_fix *out)
{
	pthread_mutex_lock(&lock);
	bool has = has_last[index];
	if (has)
		*out = last[index];
	pthread_mutex_unlock(&lock);
	return has;
}

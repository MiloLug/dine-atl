/* SPDX-License-Identifier: MIT */
#include <gio/gio.h>
#include <pthread.h>
#include <stdio.h>
#include <time.h>

#include "src/shared/upcall.h"
#include "src/slots/device.h"

#define FIRST_ANSWER_WAIT_S 2
#define SILENT_MONITOR_MS 1000 // before the first answer's deadline

static pthread_once_t once = PTHREAD_ONCE_INIT;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t answered;
static struct timespec first_answer_deadline; // CLOCK_MONOTONIC
static bool have_answer;                     // under lock
static struct device_network network;        // under lock
// under lock; GNetworkMonitor names no network: a new id at each turn to available
static uint32_t id = DEVICE_FIRST_NETWORK_ID - 1;

// on the monitor's thread
static void update(GNetworkMonitor *monitor)
{
	bool available = g_network_monitor_get_network_available(monitor);
	bool full = g_network_monitor_get_connectivity(monitor) == G_NETWORK_CONNECTIVITY_FULL;
	bool metered = g_network_monitor_get_network_metered(monitor);
	pthread_mutex_lock(&lock);
	if (available && !network.connected)
		id++;
	network = (struct device_network){
		.connected = available,
		.validated = available && full,
		.metered = metered,
		.transports = 1u << DEVICE_TRANSPORT_WIFI,
		.id = id,
	};
	have_answer = true;
	pthread_cond_broadcast(&answered);
	pthread_mutex_unlock(&lock);
	atl_upcall_network_changed();
}

static void changed(GNetworkMonitor *monitor, gboolean available, gpointer data)
{
	update(monitor);
}

static void property_changed(GObject *monitor, GParamSpec *spec, gpointer data)
{
	update(G_NETWORK_MONITOR(monitor));
}

// a monitor that settles at its init and emits nothing answers from its state
static gboolean answer_if_silent(gpointer monitor)
{
	pthread_mutex_lock(&lock);
	bool silent = !have_answer;
	pthread_mutex_unlock(&lock);
	if (silent)
		update(monitor);
	return G_SOURCE_REMOVE;
}

/* A monitor and main context of our own: the default monitor answers "unavailable" until its
 * first network-changed runs on the context that made it, which may be the asking thread's. */
static void *run(void *data)
{
	GType type = G_OBJECT_TYPE(g_network_monitor_get_default());
	GMainContext *context = g_main_context_new();
	g_main_context_push_thread_default(context);
	GError *error = NULL;
	GNetworkMonitor *monitor = g_initable_new(type, NULL, &error, NULL);
	if (!monitor) {
		fprintf(stderr, "device: no network monitor: %s\n", error->message);
		g_error_free(error);
		return NULL;
	}
	g_signal_connect(monitor, "network-changed", G_CALLBACK(changed), NULL);
	g_signal_connect(monitor, "notify::connectivity", G_CALLBACK(property_changed), NULL);
	g_signal_connect(monitor, "notify::network-metered", G_CALLBACK(property_changed), NULL);
	GSource *silent = g_timeout_source_new(SILENT_MONITOR_MS);
	g_source_set_callback(silent, answer_if_silent, monitor, NULL);
	g_source_attach(silent, context);
	g_source_unref(silent);
	g_main_loop_run(g_main_loop_new(context, FALSE));
	return NULL;
}

static void start(void)
{
	pthread_condattr_t attr;
	pthread_condattr_init(&attr);
	pthread_condattr_setclock(&attr, CLOCK_MONOTONIC);
	pthread_cond_init(&answered, &attr);
	pthread_condattr_destroy(&attr);
	clock_gettime(CLOCK_MONOTONIC, &first_answer_deadline);
	first_answer_deadline.tv_sec += FIRST_ANSWER_WAIT_S;
	pthread_t thread;
	if (pthread_create(&thread, NULL, run, NULL))
		fprintf(stderr, "device: no network monitor thread\n");
	else
		pthread_detach(thread);
}

void device_connectivity_get(struct device_network *out)
{
	pthread_once(&once, start);
	pthread_mutex_lock(&lock);
	while (!have_answer && pthread_cond_timedwait(&answered, &lock, &first_answer_deadline) == 0)
		;
	*out = network;
	pthread_mutex_unlock(&lock);
}

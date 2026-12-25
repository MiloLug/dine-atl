/* SPDX-License-Identifier: MIT */
#import <Network/Network.h>
#include <pthread.h>
#include <stdio.h>
#include <string.h>
#include <time.h>

#include "src/shared/upcall.h"
#include "src/slots/device.h"

#define FIRST_PATH_WAIT_S 2

static dispatch_once_t once;
static nw_path_monitor_t monitor;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t path_came = PTHREAD_COND_INITIALIZER;
static struct timespec first_path_deadline;         // CLOCK_REALTIME, Darwin condvars' clock
static bool have_path;                             // under lock
static struct device_network network;              // under lock
static uint32_t next_id = DEVICE_FIRST_NETWORK_ID; // under lock

// on the monitor's queue
static void update(nw_path_t path)
{
	struct device_network now = {
		.connected = nw_path_get_status(path) == nw_path_status_satisfied,
		.metered = nw_path_is_expensive(path),
		.restricted = nw_path_is_constrained(path),
	};
	now.validated = now.connected;
	__block bool first = true;
	__block unsigned transports = 0;
	char *name = now.interface; // a block can't capture an array
	// the path's interfaces in the order it uses them: the first names the network, the first of
	// a known kind gives its transport
	nw_path_enumerate_interfaces(path, ^bool(nw_interface_t interface) {
		if (first)
			snprintf(name, sizeof(now.interface), "%s", nw_interface_get_name(interface));
		first = false;
		switch (nw_interface_get_type(interface)) {
			case nw_interface_type_wifi:
				transports = 1u << DEVICE_TRANSPORT_WIFI;
				return false;
			case nw_interface_type_cellular:
				transports = 1u << DEVICE_TRANSPORT_CELLULAR;
				return false;
			case nw_interface_type_wired:
				transports = 1u << DEVICE_TRANSPORT_ETHERNET;
				return false;
			default:
				return true;
		}
	});
	now.transports = transports;

	pthread_mutex_lock(&lock);
	bool replaced = now.connected
	                && (!network.connected || strcmp(network.interface, now.interface) != 0);
	now.id = replaced ? next_id++ : network.id;
	network = now;
	have_path = true;
	pthread_cond_broadcast(&path_came);
	pthread_mutex_unlock(&lock);
	atl_upcall_network_changed();
}

static void start(void *context)
{
	clock_gettime(CLOCK_REALTIME, &first_path_deadline);
	first_path_deadline.tv_sec += FIRST_PATH_WAIT_S;
	monitor = nw_path_monitor_create();
	dispatch_queue_t queue = dispatch_queue_create("dine.device.connectivity", DISPATCH_QUEUE_SERIAL);
	nw_path_monitor_set_queue(monitor, queue);
	nw_path_monitor_set_update_handler(monitor, ^(nw_path_t path) {
		update(path);
	});
	nw_path_monitor_start(monitor);
}

void device_connectivity_get(struct device_network *out)
{
	@autoreleasepool {
		dispatch_once_f(&once, NULL, start);
		pthread_mutex_lock(&lock);
		while (!have_path && pthread_cond_timedwait(&path_came, &lock, &first_path_deadline) == 0)
			;
		*out = network;
		pthread_mutex_unlock(&lock);
	}
}

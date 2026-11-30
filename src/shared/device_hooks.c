#include <pthread.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>

#include "device_hooks.h"

#define TEST_SENSORS 8

static pthread_once_t list_once = PTHREAD_ONCE_INIT;
// the machine's sensors, then the tests': never moved, as callers keep the list
static struct device_sensor *sensors;
static int n_machine;
static atomic_int n_sensors;

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static bool network_set;
static struct device_network network;

static void list_init(void)
{
	const struct device_sensor *machine;
	n_machine = device_sensors_list(&machine);
	sensors = calloc(n_machine + TEST_SENSORS, sizeof(*sensors));
	if (n_machine)
		memcpy(sensors, machine, n_machine * sizeof(*sensors));
	atomic_store(&n_sensors, n_machine);
}

int atl_device_sensors_list(const struct device_sensor **list)
{
	pthread_once(&list_once, list_init);
	*list = sensors;
	return atomic_load(&n_sensors);
}

void atl_device_sensors_start(int index, int period_us)
{
	pthread_once(&list_once, list_init);
	if (index < n_machine)
		device_sensors_start(index, period_us);
}

void atl_device_sensors_stop(int index)
{
	pthread_once(&list_once, list_init);
	if (index < n_machine)
		device_sensors_stop(index);
}

void atl_device_connectivity_get(struct device_network *out)
{
	pthread_mutex_lock(&lock);
	bool set = network_set;
	if (set)
		*out = network;
	pthread_mutex_unlock(&lock);
	if (!set)
		device_connectivity_get(out);
}

int atl_test_device_add_sensor(const struct device_sensor *sensor)
{
	pthread_once(&list_once, list_init);
	pthread_mutex_lock(&lock);
	int index = atomic_load(&n_sensors);
	if (index == n_machine + TEST_SENSORS) {
		index = -1;
	} else {
		sensors[index] = *sensor;
		sensors[index].name = sensor->name ? strdup(sensor->name) : NULL;
		sensors[index].vendor = sensor->vendor ? strdup(sensor->vendor) : NULL;
		atomic_store(&n_sensors, index + 1);
	}
	pthread_mutex_unlock(&lock);
	return index;
}

void atl_test_device_set_network(const struct device_network *test_network)
{
	pthread_mutex_lock(&lock);
	network_set = test_network != NULL;
	if (test_network)
		network = *test_network;
	pthread_mutex_unlock(&lock);
}

/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "device_hooks.h"
#include "upcall.h"

#define TEST_SENSORS 16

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

static bool vibrator_set;
static struct atl_test_vibrator vibrator;
static char vibrator_log[ATL_TEST_VIBRATOR_LOG];
static size_t vibrator_log_len;
static bool vibrator_log_overflow;

// under lock
static void log_call(const char *format, int a, int b)
{
	char line[64];
	int len = snprintf(line, sizeof(line), format, a, b);
	if (vibrator_log_len + len > sizeof(vibrator_log)) {
		vibrator_log_overflow = true;
		return;
	}
	memcpy(vibrator_log + vibrator_log_len, line, len);
	vibrator_log_len += len;
}

bool atl_device_vibrator_present(void)
{
	pthread_mutex_lock(&lock);
	bool set = vibrator_set;
	pthread_mutex_unlock(&lock);
	return set || device_vibrator_present();
}

bool atl_device_vibrator_amplitude_control(void)
{
	pthread_mutex_lock(&lock);
	bool set = vibrator_set, control = vibrator.amplitude_control;
	pthread_mutex_unlock(&lock);
	return set ? control : device_vibrator_amplitude_control();
}

void atl_device_vibrator_on(int ms)
{
	pthread_mutex_lock(&lock);
	bool set = vibrator_set;
	if (set)
		log_call("on %d\n", ms, 0);
	pthread_mutex_unlock(&lock);
	if (!set)
		device_vibrator_on(ms);
}

void atl_device_vibrator_off(void)
{
	pthread_mutex_lock(&lock);
	bool set = vibrator_set;
	if (set)
		log_call("off\n", 0, 0);
	pthread_mutex_unlock(&lock);
	if (!set)
		device_vibrator_off();
}

void atl_device_vibrator_set_amplitude(int amplitude)
{
	pthread_mutex_lock(&lock);
	bool set = vibrator_set;
	if (set)
		log_call("amplitude %d\n", amplitude, 0);
	pthread_mutex_unlock(&lock);
	if (!set)
		device_vibrator_set_amplitude(amplitude);
}

int atl_device_vibrator_perform(int effect, int strength)
{
	pthread_mutex_lock(&lock);
	bool set = vibrator_set;
	int ms = vibrator.perform_ms;
	if (set)
		log_call("perform %d %d\n", effect, strength);
	pthread_mutex_unlock(&lock);
	return set ? ms : device_vibrator_perform(effect, strength);
}

void atl_test_device_set_vibrator(const struct atl_test_vibrator *test_vibrator)
{
	pthread_mutex_lock(&lock);
	vibrator_set = test_vibrator != NULL;
	if (test_vibrator)
		vibrator = *test_vibrator;
	vibrator_log_len = 0;
	vibrator_log_overflow = false;
	pthread_mutex_unlock(&lock);
}

void atl_test_device_take_vibrator_log(char *out, size_t size)
{
	pthread_mutex_lock(&lock);
	snprintf(out, size, "%.*s%s", (int)vibrator_log_len, vibrator_log, vibrator_log_overflow ? "overflow\n" : "");
	vibrator_log_len = 0;
	vibrator_log_overflow = false;
	pthread_mutex_unlock(&lock);
}

static bool access_set[DEVICE_ACCESS_KINDS];
static enum device_access access[DEVICE_ACCESS_KINDS];
static int access_waiting[DEVICE_ACCESS_KINDS];
static int access_requests[DEVICE_ACCESS_KINDS];
static bool background;

enum device_access atl_device_access_get(enum device_access_kind kind)
{
	pthread_mutex_lock(&lock);
	bool set = access_set[kind];
	enum device_access now = access[kind];
	pthread_mutex_unlock(&lock);
	return set ? now : device_access_get(kind);
}

// outside the lock: the upcall's shared code may call these hooks
static void end_waiting(enum device_access_kind kind, int n)
{
	while (n--)
		atl_upcall_device_access_changed(kind);
}

void atl_device_access_request(enum device_access_kind kind)
{
	pthread_mutex_lock(&lock);
	bool set = access_set[kind], waits = set && access[kind] == DEVICE_ACCESS_UNDETERMINED && !background;
	if (set)
		access_requests[kind]++;
	if (waits)
		access_waiting[kind]++;
	pthread_mutex_unlock(&lock);
	if (!set)
		device_access_request(kind);
	else if (!waits)
		end_waiting(kind, 1);
}

void atl_test_device_set_access(enum device_access_kind kind, enum device_access test_access)
{
	pthread_mutex_lock(&lock);
	access_set[kind] = true;
	access[kind] = test_access;
	int ended = test_access != DEVICE_ACCESS_UNDETERMINED ? access_waiting[kind] : 0;
	access_waiting[kind] -= ended;
	pthread_mutex_unlock(&lock);
	end_waiting(kind, ended);
	if (kind == DEVICE_ACCESS_LOCATION)
		atl_upcall_location_changed();
}

void atl_test_device_clear_access(enum device_access_kind kind)
{
	pthread_mutex_lock(&lock);
	access_set[kind] = false;
	int ended = access_waiting[kind];
	access_waiting[kind] = 0;
	pthread_mutex_unlock(&lock);
	end_waiting(kind, ended);
	if (kind == DEVICE_ACCESS_LOCATION)
		atl_upcall_location_changed();
}

void atl_test_device_set_foreground(bool foreground)
{
	int ended[DEVICE_ACCESS_KINDS] = {0};
	pthread_mutex_lock(&lock);
	background = !foreground;
	for (int kind = 0; kind < DEVICE_ACCESS_KINDS && background; kind++) {
		ended[kind] = access_waiting[kind];
		access_waiting[kind] = 0;
	}
	pthread_mutex_unlock(&lock);
	for (int kind = 0; kind < DEVICE_ACCESS_KINDS; kind++)
		end_waiting(kind, ended[kind]);
}

int atl_test_device_take_access_requests(enum device_access_kind kind)
{
	pthread_mutex_lock(&lock);
	int n = access_requests[kind];
	access_requests[kind] = 0;
	pthread_mutex_unlock(&lock);
	return n;
}

#define TEST_PROVIDERS 4
#define LOCATION_LOG 1024

static pthread_once_t providers_once = PTHREAD_ONCE_INIT;
// the machine's providers, then the tests': never moved, as callers keep the list
static struct device_location_provider *providers;
static int n_machine_providers;
static atomic_int n_providers;
static struct device_location_fix test_last[TEST_PROVIDERS];
static bool test_has_last[TEST_PROVIDERS];
static int location_enabled = -1; // -1: the machine's
static char location_log[LOCATION_LOG];
static size_t location_log_len;
static bool location_log_overflow;

static void providers_init(void)
{
	const struct device_location_provider *machine;
	n_machine_providers = device_location_providers(&machine);
	providers = calloc(n_machine_providers + TEST_PROVIDERS, sizeof(*providers));
	if (n_machine_providers)
		memcpy(providers, machine, n_machine_providers * sizeof(*providers));
	atomic_store(&n_providers, n_machine_providers);
}

int atl_device_location_providers(const struct device_location_provider **list)
{
	pthread_once(&providers_once, providers_init);
	*list = providers;
	return atomic_load(&n_providers);
}

bool atl_device_location_enabled(void)
{
	pthread_mutex_lock(&lock);
	int enabled = location_enabled;
	pthread_mutex_unlock(&lock);
	return enabled < 0 ? device_location_enabled() : enabled;
}

// under lock
static void log_location(const char *format, int index, long long interval_ms)
{
	char line[64];
	int len = snprintf(line, sizeof(line), format, index, interval_ms);
	if (location_log_len + len > sizeof(location_log)) {
		location_log_overflow = true;
		return;
	}
	memcpy(location_log + location_log_len, line, len);
	location_log_len += len;
}

void atl_device_location_start(int index, int64_t interval_ms)
{
	pthread_once(&providers_once, providers_init);
	if (index < n_machine_providers) {
		device_location_start(index, interval_ms);
		return;
	}
	pthread_mutex_lock(&lock);
	log_location("start %d %lld\n", index, interval_ms);
	pthread_mutex_unlock(&lock);
}

void atl_device_location_stop(int index)
{
	pthread_once(&providers_once, providers_init);
	if (index < n_machine_providers) {
		device_location_stop(index);
		return;
	}
	pthread_mutex_lock(&lock);
	log_location("stop %d\n", index, 0);
	pthread_mutex_unlock(&lock);
}

bool atl_device_location_last(int index, struct device_location_fix *out)
{
	pthread_once(&providers_once, providers_init);
	if (index < n_machine_providers)
		return device_location_last(index, out);
	pthread_mutex_lock(&lock);
	int test = index - n_machine_providers;
	bool has = test < TEST_PROVIDERS && test_has_last[test];
	if (has)
		*out = test_last[test];
	pthread_mutex_unlock(&lock);
	return has;
}

int atl_test_device_add_location_provider(const struct device_location_provider *provider)
{
	pthread_once(&providers_once, providers_init);
	pthread_mutex_lock(&lock);
	int index = atomic_load(&n_providers);
	if (index == n_machine_providers + TEST_PROVIDERS) {
		index = -1;
	} else {
		providers[index] = *provider;
		providers[index].name = provider->name ? strdup(provider->name) : NULL;
		atomic_store(&n_providers, index + 1);
	}
	pthread_mutex_unlock(&lock);
	return index;
}

int atl_test_device_location_fix(int index, const struct device_location_fix *fix)
{
	pthread_once(&providers_once, providers_init);
	int test = index - n_machine_providers;
	if (test < 0 || index >= atomic_load(&n_providers))
		return -1;
	pthread_mutex_lock(&lock);
	test_last[test] = *fix;
	test_has_last[test] = true;
	pthread_mutex_unlock(&lock);
	// outside the lock: the service's upcall may call these hooks
	atl_upcall_location_fix(index, fix);
	return 0;
}

void atl_test_device_set_location_enabled(int enabled)
{
	pthread_mutex_lock(&lock);
	location_enabled = enabled < 0 ? -1 : enabled != 0;
	pthread_mutex_unlock(&lock);
	atl_upcall_location_changed();
}

void atl_test_device_take_location_log(char *out, size_t size)
{
	pthread_mutex_lock(&lock);
	snprintf(out, size, "%.*s%s", (int)location_log_len, location_log, location_log_overflow ? "overflow\n" : "");
	location_log_len = 0;
	location_log_overflow = false;
	pthread_mutex_unlock(&lock);
}

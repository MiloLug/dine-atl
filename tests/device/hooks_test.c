/* SPDX-License-Identifier: MIT */
/* The device slot's test hooks in front of a fake backend with one sensor, a vibrator and one location
 * provider: test sensors and providers after the machine's, their strings copied, full lists; a test
 * sensor's or provider's start reaching no backend; the test network, the test vibrator, the test
 * host's access and the test location switch replacing the machine's, the vibrator's and location's
 * logs, the access's waiting requests, scripted fixes, and their removal. */

#include <stdio.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/device_hooks.h"
#include "src/shared/upcall.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

static const struct device_sensor machine_sensor = {.type = 1, .name = "machine", .vendor = "test"};
static int starts, stops;

int device_sensors_list(const struct device_sensor **sensors)
{
	*sensors = &machine_sensor;
	return 1;
}

void device_sensors_start(int index, int period_us)
{
	check(index == 0, "the backend starts only its own sensor");
	starts++;
}

void device_sensors_stop(int index)
{
	check(index == 0, "the backend stops only its own sensor");
	stops++;
}

void device_connectivity_get(struct device_network *out)
{
	*out = (struct device_network){.connected = true, .id = 7};
}

static int machine_vibrator_calls;

bool device_vibrator_present(void)
{
	return false;
}

bool device_vibrator_amplitude_control(void)
{
	return false;
}

void device_vibrator_on(int ms)
{
	machine_vibrator_calls++;
}

void device_vibrator_off(void)
{
	machine_vibrator_calls++;
}

void device_vibrator_set_amplitude(int amplitude)
{
	machine_vibrator_calls++;
}

int device_vibrator_perform(int effect, int strength)
{
	machine_vibrator_calls++;
	return -1;
}

static void vibrator(void)
{
	char log[ATL_TEST_VIBRATOR_LOG + 64];
	check(!atl_device_vibrator_present() && !atl_device_vibrator_amplitude_control(), "the machine's vibrator");
	atl_device_vibrator_on(5);
	check(machine_vibrator_calls == 1, "the machine's vibrator vibrates");

	atl_test_device_set_vibrator(&(struct atl_test_vibrator){.amplitude_control = true, .perform_ms = 12});
	check(atl_device_vibrator_present() && atl_device_vibrator_amplitude_control(), "the test vibrator instead");
	atl_device_vibrator_on(20);
	atl_device_vibrator_set_amplitude(255);
	check(atl_device_vibrator_perform(0, 1) == 12, "the test vibrator's effect length");
	atl_device_vibrator_off();
	atl_test_device_take_vibrator_log(log, sizeof(log));
	check(!strcmp(log, "on 20\namplitude 255\nperform 0 1\noff\n"), "the test vibrator's log");
	check(machine_vibrator_calls == 1, "the machine's vibrator rests meanwhile");
	atl_test_device_take_vibrator_log(log, sizeof(log));
	check(!strcmp(log, ""), "a take empties the log");

	for (int i = 0; i < ATL_TEST_VIBRATOR_LOG; i++)
		atl_device_vibrator_off();
	atl_test_device_take_vibrator_log(log, sizeof(log));
	size_t len = strlen(log);
	check(len > 9 && len <= ATL_TEST_VIBRATOR_LOG + 9 && !strcmp(log + len - 9, "overflow\n"), "a full log ends in overflow");

	atl_test_device_set_vibrator(NULL);
	check(!atl_device_vibrator_present(), "the machine's vibrator again");
	atl_device_vibrator_off();
	check(machine_vibrator_calls == 2, "the machine's vibrator again takes the calls");
}

static int machine_access_requests;
static int access_upcalls[DEVICE_ACCESS_KINDS];

enum device_access device_access_get(enum device_access_kind kind)
{
	return DEVICE_ACCESS_DENIED;
}

void device_access_request(enum device_access_kind kind)
{
	machine_access_requests++;
	atl_upcall_device_access_changed(kind);
}

void atl_upcall_device_access_changed(int kind)
{
	access_upcalls[kind]++;
}

static int changed_upcalls; // atl_upcall_location_changed's

static void host_access(void)
{
	const enum device_access_kind location = DEVICE_ACCESS_LOCATION, motion = DEVICE_ACCESS_MOTION, microphone = DEVICE_ACCESS_MICROPHONE;
	check(atl_device_access_get(location) == DEVICE_ACCESS_DENIED, "the machine's access");
	atl_device_access_request(location);
	check(machine_access_requests == 1 && access_upcalls[location] == 1, "the machine takes a request");

	atl_test_device_set_access(location, DEVICE_ACCESS_GRANTED);
	check(atl_device_access_get(location) == DEVICE_ACCESS_GRANTED && atl_device_access_get(motion) == DEVICE_ACCESS_DENIED,
	      "the test host's access, for its kind only");
	check(changed_upcalls == 1, "a location access set reaches the location service");
	atl_device_access_request(location);
	check(access_upcalls[location] == 2 && machine_access_requests == 1,
	      "a request while granted ends at once, the machine's untouched");

	atl_test_device_set_access(location, DEVICE_ACCESS_UNDETERMINED);
	atl_device_access_request(location);
	atl_device_access_request(location);
	check(access_upcalls[location] == 2, "requests while undetermined wait for the prompt");
	atl_test_device_set_access(location, DEVICE_ACCESS_UNDETERMINED);
	check(access_upcalls[location] == 2, "a set to undetermined leaves them waiting");
	atl_test_device_set_access(location, DEVICE_ACCESS_REDUCED);
	check(access_upcalls[location] == 4 && atl_device_access_get(location) == DEVICE_ACCESS_REDUCED,
	      "the prompt's answer ends each waiting request");
	check(atl_test_device_take_access_requests(location) == 3, "the test host counts its requests");
	check(atl_test_device_take_access_requests(location) == 0, "a take empties the count");

	atl_test_device_set_access(location, DEVICE_ACCESS_UNDETERMINED);
	atl_device_access_request(location);
	atl_test_device_set_foreground(false);
	check(access_upcalls[location] == 5, "going to the background ends a waiting request");
	atl_device_access_request(location);
	check(access_upcalls[location] == 6, "a request in the background ends at once");
	atl_test_device_set_foreground(true);
	atl_device_access_request(location);
	check(access_upcalls[location] == 6, "in the foreground again, a request waits");

	int changed = changed_upcalls;
	atl_test_device_set_access(motion, DEVICE_ACCESS_UNDETERMINED);
	check(changed_upcalls == changed, "a motion access set doesn't");
	atl_device_access_request(motion);
	atl_test_device_clear_access(location);
	check(changed_upcalls == changed + 1, "a location access clear reaches the location service");
	check(access_upcalls[location] == 7 && access_upcalls[motion] == 0, "a clear ends the waiting requests of its kind");
	check(atl_device_access_get(location) == DEVICE_ACCESS_DENIED, "the machine's access again");
	atl_device_access_request(location);
	check(machine_access_requests == 2, "the machine takes requests again");
	atl_test_device_clear_access(motion);
	check(access_upcalls[motion] == 1 && machine_access_requests == 2, "the other kind's clear ends its own");

	changed = changed_upcalls;
	atl_test_device_set_access(microphone, DEVICE_ACCESS_GRANTED);
	check(atl_device_access_get(microphone) == DEVICE_ACCESS_GRANTED && atl_device_access_get(motion) == DEVICE_ACCESS_DENIED
	          && changed_upcalls == changed,
	      "the microphone's access is its own and doesn't reach the location service");
	atl_test_device_set_access(microphone, DEVICE_ACCESS_UNDETERMINED);
	atl_device_access_request(microphone);
	check(access_upcalls[microphone] == 0 && atl_test_device_take_access_requests(microphone) == 1, "a microphone request waits");
	atl_test_device_clear_access(microphone);
	check(access_upcalls[microphone] == 1 && access_upcalls[motion] == 1 && machine_access_requests == 2,
	      "its clear ends it, the machine untouched");
}

static const struct device_location_provider machine_provider = {.name = "gps"};
static int location_starts, location_stops, fix_upcalls, last_fix_index;
static double last_fix_latitude;
static bool enabled_in_upcall;

int device_location_providers(const struct device_location_provider **providers)
{
	*providers = &machine_provider;
	return 1;
}

bool device_location_enabled(void)
{
	return true;
}

void device_location_start(int index, int64_t interval_ms)
{
	location_starts++;
}

void device_location_stop(int index)
{
	location_stops++;
}

bool device_location_last(int index, struct device_location_fix *out)
{
	out->latitude = -1;
	return true;
}

// each reads a hook, as the service's callers may: an upcall under the hooks' lock deadlocks
void atl_upcall_location_fix(int index, const struct device_location_fix *fix)
{
	fix_upcalls++;
	last_fix_index = index;
	last_fix_latitude = fix->latitude;
	struct device_location_fix last;
	atl_device_location_last(index, &last);
}

void atl_upcall_location_changed(void)
{
	changed_upcalls++;
	enabled_in_upcall = atl_device_location_enabled();
}

static void location(void)
{
	const struct device_location_provider *list;
	check(atl_device_location_providers(&list) == 1 && !strcmp(list[0].name, "gps"), "the machine's provider first");
	char name[] = "test";
	struct device_location_provider provider = {.name = name, .accuracy = 2};
	check(atl_test_device_add_location_provider(&provider) == 1, "a test provider after the machine's");
	name[0] = 'X';
	check(atl_device_location_providers(&list) == 2 && list[1].accuracy == 2 && !strcmp(list[1].name, "test"),
	      "the test provider's fields, its name copied");
	const struct device_location_provider *kept = list;
	int added = 1;
	while (atl_test_device_add_location_provider(&provider) != -1)
		added++;
	check(added > 1 && atl_device_location_providers(&list) == 1 + added && list == kept,
	      "a full list refuses more and stays where callers keep it");

	atl_device_location_start(1, 1000);
	atl_device_location_stop(1);
	atl_device_location_start(0, 500);
	atl_device_location_stop(0);
	check(location_starts == 1 && location_stops == 1, "a test provider's start and stop reach no backend");
	char log[256];
	atl_test_device_take_location_log(log, sizeof(log));
	check(!strcmp(log, "start 1 1000\nstop 1\n"), "the location log has the test provider's calls");
	atl_test_device_take_location_log(log, sizeof(log));
	check(!strcmp(log, ""), "a take empties it");

	struct device_location_fix fix;
	check(!atl_device_location_last(1, &fix), "a test provider without a fix has no last");
	check(atl_device_location_last(0, &fix) && fix.latitude == -1, "the machine's last for the machine's provider");
	check(atl_test_device_location_fix(1, &(struct device_location_fix){.latitude = 12}) == 0 && fix_upcalls == 1
	              && last_fix_index == 1 && last_fix_latitude == 12,
	      "a scripted fix reaches the service");
	check(atl_device_location_last(1, &fix) && fix.latitude == 12, "and is the test provider's last");
	check(atl_test_device_location_fix(0, &(struct device_location_fix){.latitude = 13}) == -1
	              && atl_test_device_location_fix(9, &(struct device_location_fix){.latitude = 13}) == -1
	              && fix_upcalls == 1,
	      "no scripted fix for the machine's provider or outside the list");

	check(atl_device_location_enabled(), "the machine's switch");
	int changed = changed_upcalls;
	atl_test_device_set_location_enabled(0);
	check(!atl_device_location_enabled() && changed_upcalls == changed + 1 && !enabled_in_upcall,
	      "the test switch, its upcall after the set");
	atl_test_device_set_location_enabled(-1);
	check(atl_device_location_enabled() && changed_upcalls == changed + 2, "the machine's switch again");
}

int main(void)
{
	alarm(30);
	const struct device_sensor *list;
	check(atl_device_sensors_list(&list) == 1 && list[0].type == 1, "the machine's sensor first");

	char name[] = "test gyro";
	struct device_sensor sensor = {.type = 4, .name = name, .vendor = "dine", .min_delay_us = 5000};
	check(atl_test_device_add_sensor(&sensor) == 1, "a test sensor after the machine's");
	name[0] = 'X';
	check(atl_device_sensors_list(&list) == 2, "the list holds both");
	check(list[1].type == 4 && list[1].min_delay_us == 5000 && !strcmp(list[1].name, "test gyro")
	              && !strcmp(list[1].vendor, "dine"),
	      "the test sensor's fields, its strings copied");
	const struct device_sensor *kept = list;

	int added = 1;
	while (atl_test_device_add_sensor(&sensor) != -1)
		added++;
	check(added > 1 && atl_device_sensors_list(&list) == 1 + added, "a full list refuses more");
	check(list == kept, "the list stays where callers keep it");

	atl_device_sensors_start(1, 20000);
	atl_device_sensors_stop(1);
	atl_device_sensors_start(0, 20000);
	atl_device_sensors_stop(0);
	check(starts == 1 && stops == 1, "a test sensor's start and stop reach no backend");

	struct device_network network;
	atl_device_connectivity_get(&network);
	check(network.connected && network.id == 7, "the machine's network");
	atl_test_device_set_network(&(struct device_network){.metered = true, .id = 9, .interface = "wlan9"});
	atl_device_connectivity_get(&network);
	check(!network.connected && network.metered && network.id == 9 && !strcmp(network.interface, "wlan9"),
	      "the test network instead");
	atl_test_device_set_network(NULL);
	atl_device_connectivity_get(&network);
	check(network.connected && network.id == 7, "the machine's network again");

	vibrator();
	host_access();
	location();

	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}

/* The device slot's test hooks in front of a fake backend with one sensor and a vibrator: test
 * sensors after the machine's, their strings copied, a full list; a test sensor's start reaching no
 * backend; the test network and the test vibrator replacing the machine's, the vibrator's log, and
 * their removal. */

#include <stdio.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/device_hooks.h"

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

	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}

/* SPDX-License-Identifier: MIT */
/* The none device backend: every answer, and each call's line printed once per process. */

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "src/shared/upcall.h"
#include "src/slots/device.h"

static int failures;
static int access_upcalls[DEVICE_ACCESS_KINDS];

void atl_upcall_device_access_changed(int kind)
{
	access_upcalls[kind]++;
}

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		fprintf(stderr, "FAIL: %s\n", what);
	}
}

// each call twice
static void call_all(void)
{
	for (int i = 0; i < 2; i++) {
		const struct device_sensor *sensors = (void *)1;
		check(device_sensors_list(&sensors) == 0 && sensors == NULL, "no sensors");
		device_sensors_start(0, 200000);
		device_sensors_stop(0);
		check(!device_vibrator_present(), "no vibrator");
		check(!device_vibrator_amplitude_control(), "no amplitude control");
		device_vibrator_on(10);
		device_vibrator_set_amplitude(255);
		device_vibrator_off();
		check(device_vibrator_perform(0, 1) == -1, "no predefined effect");
		struct device_network network;
		memset(&network, 0xff, sizeof(network));
		device_connectivity_get(&network);
		check(network.connected && network.validated && !network.metered && !network.restricted,
		      "a connected, validated, unmetered network without restrictions");
		check(network.transports == 1u << 1, "WIFI (NetworkCapabilities.TRANSPORT_WIFI) only");
		check(network.interface[0] == '\0', "no interface name");
		check(network.id == 100, "AOSP's first network id");
		check(device_access_get(DEVICE_ACCESS_LOCATION) == DEVICE_ACCESS_GRANTED
		              && device_access_get(DEVICE_ACCESS_MOTION) == DEVICE_ACCESS_GRANTED
		              && device_access_get(DEVICE_ACCESS_MICROPHONE) == DEVICE_ACCESS_GRANTED,
		      "every access granted");
		device_access_request(DEVICE_ACCESS_LOCATION);
		check(access_upcalls[DEVICE_ACCESS_LOCATION] == i + 1 && access_upcalls[DEVICE_ACCESS_MOTION] == 0,
		      "a request's one upcall, of its kind, before it returns");
		const struct device_location_provider *providers = (void *)1;
		check(device_location_providers(&providers) == 0 && providers == NULL, "no location provider");
		check(device_location_enabled(), "the location switch on, as Android's with no location hardware");
		device_location_start(0, 1000);
		device_location_stop(0);
		struct device_location_fix fix;
		check(!device_location_last(0, &fix), "no last fix");
	}
}

static const char *const LINES[] = {
	"device: none sensors list",
	"device: none sensors start",
	"device: none sensors stop",
	"device: none vibrator present",
	"device: none vibrator amplitude_control",
	"device: none vibrator on",
	"device: none vibrator set_amplitude",
	"device: none vibrator off",
	"device: none vibrator perform",
	"device: none connectivity get",
	"device: none access get",
	"device: none access request",
	"device: none location providers",
	"device: none location enabled",
	"device: none location start",
	"device: none location stop",
	"device: none location last",
};

int main(void)
{
	alarm(30);
	FILE *out = tmpfile();
	int saved = dup(STDOUT_FILENO);
	fflush(stdout);
	dup2(fileno(out), STDOUT_FILENO);
	call_all();
	fflush(stdout);
	dup2(saved, STDOUT_FILENO);

	rewind(out);
	char line[256];
	size_t n = 0, wanted = sizeof(LINES) / sizeof(*LINES);
	while (fgets(line, sizeof(line), out)) {
		line[strcspn(line, "\n")] = '\0';
		if (n < wanted && strcmp(line, LINES[n])) {
			fprintf(stderr, "FAIL: line %zu: \"%s\", wanted \"%s\"\n", n + 1, line, LINES[n]);
			failures++;
		}
		n++;
	}
	if (n != wanted) {
		fprintf(stderr, "FAIL: %zu lines for two rounds of calls, wanted %zu: one per call\n", n, wanted);
		failures++;
	}
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}

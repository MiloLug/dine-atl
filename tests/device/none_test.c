/* The none device backend: every answer, and each call's line printed once per process. */

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "src/slots/device.h"

static int failures;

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
		check(network.id == 100, "AOSP 10's first network id");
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

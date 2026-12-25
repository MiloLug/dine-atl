/* SPDX-License-Identifier: MIT */
/* The desktop-linux vibrator on a fake udev and event node, with rumble and with waves only. The linker's --wrap
 * puts the node's open, ioctl and write here. */
#include <fcntl.h>
#include <gudev/gudev.h>
#include <linux/input.h>
#include <stdarg.h>
#include <stdio.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <unistd.h>

#include "src/slots/device.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

/* udev lists the input device, which has no node, a node with no effect it can play, then the vibrator. */

enum { NO_EFFECT_FD = 1000, VIBRATOR_FD };
static bool waves; // the vibrator has FF_PERIODIC with FF_TRIANGLE, not FF_RUMBLE
static const char *const NODES[] = {NULL, "/fake/keys", "/fake/vibrator"};

GUdevClient *g_udev_client_new(const gchar *const *subsystems)
{
	return g_object_new(G_TYPE_OBJECT, NULL);
}

GUdevEnumerator *g_udev_enumerator_new(GUdevClient *client)
{
	return g_object_new(G_TYPE_OBJECT, NULL);
}

GUdevEnumerator *g_udev_enumerator_add_match_subsystem(GUdevEnumerator *enumerator, const gchar *subsystem)
{
	check(!strcmp(subsystem, "input"), "the subsystem");
	return enumerator;
}

GUdevEnumerator *g_udev_enumerator_add_match_property(GUdevEnumerator *enumerator, const gchar *name, const gchar *value)
{
	check(!strcmp(name, "FEEDBACKD_TYPE") && !strcmp(value, "vibra"), "the property");
	return enumerator;
}

GList *g_udev_enumerator_execute(GUdevEnumerator *enumerator)
{
	GList *devices = NULL;
	for (unsigned i = 0; i < G_N_ELEMENTS(NODES); i++) {
		GObject *device = g_object_new(G_TYPE_OBJECT, NULL);
		g_object_set_data(device, "node", (gpointer)NODES[i]);
		devices = g_list_append(devices, device);
	}
	return devices;
}

const gchar *g_udev_device_get_device_file(GUdevDevice *device)
{
	return g_object_get_data(G_OBJECT(device), "node");
}

static int closed;
static int gains, gain;
static int played[8]; // the events' values
static int n_played, n_uploads;
static struct ff_effect uploaded;

int __wrap_open(const char *path, int flags, ...)
{
	check((flags & O_ACCMODE) == O_RDWR, "opened for writing");
	return !strcmp(path, NODES[1]) ? NO_EFFECT_FD : !strcmp(path, NODES[2]) ? VIBRATOR_FD : -1;
}

// with 64-bit file offsets
int __wrap_open64(const char *path, int flags, ...) __attribute__((alias("__wrap_open")));

int __wrap_close(int fd)
{
	closed = fd;
	return 0;
}

int __wrap_ioctl(int fd, unsigned long request, ...)
{
	va_list args;
	va_start(args, request);
	void *data = va_arg(args, void *);
	va_end(args);
	if (request == EVIOCSFF) {
		struct ff_effect *effect = data;
		check(fd == VIBRATOR_FD && (effect->id == -1 || effect->id == 5), "one effect, uploaded again in its place");
		effect->id = 5;
		uploaded = *effect;
		n_uploads++;
		return 0;
	}
	check(_IOC_TYPE(request) == 'E' && _IOC_NR(request) == 0x20 + EV_FF, "asked for its effects");
	static const int RUMBLE[] = {FF_RUMBLE, FF_GAIN}, WAVES[] = {FF_PERIODIC, FF_TRIANGLE, FF_GAIN};
	const int *codes = waves ? WAVES : RUMBLE;
	for (int i = 0; fd == VIBRATOR_FD && i < (waves ? 3 : 2); i++)
		((unsigned char *)data)[codes[i] / 8] |= 1 << codes[i] % 8;
	return _IOC_SIZE(request);
}

ssize_t __wrap_write(int fd, const void *data, size_t size)
{
	const struct input_event *event = data;
	if (event->code == FF_GAIN) {
		check(fd == VIBRATOR_FD && event->type == EV_FF, "the vibrator's gain");
		gains++;
		gain = event->value;
		return size;
	}
	check(fd == VIBRATOR_FD && size == sizeof(*event) && event->type == EV_FF && event->code == 5, "an event of the effect");
	if (n_played < (int)G_N_ELEMENTS(played))
		played[n_played++] = event->value;
	return size;
}

static int run(void)
{
	device_vibrator_off();
	check(!n_played, "an off before any on is nothing");
	check(device_vibrator_present(), "the device that can vibrate is taken");
	check(closed == NO_EFFECT_FD, "the one without is closed");

	device_vibrator_on(250);
	check(n_uploads == 1 && uploaded.replay.length == 250, "an effect as long as asked");
	if (waves) {
		check(uploaded.type == FF_PERIODIC && uploaded.u.periodic.waveform == FF_TRIANGLE, "the wave it has");
		check(uploaded.u.periodic.period && uploaded.u.periodic.magnitude == 0x7fff, "at full strength");
	} else {
		check(uploaded.type == FF_RUMBLE && uploaded.u.rumble.strong_magnitude && uploaded.u.rumble.weak_magnitude, "both motors");
	}
	check(n_played == 1 && played[0] == 1, "it plays");
	device_vibrator_on(0);
	check(n_uploads == 2 && uploaded.replay.length == 1, "never 0, which plays without end");
	check(n_played == 3 && played[1] == 0 && played[2] == 1, "the one before stops first");
	device_vibrator_on(DEVICE_VIBRATOR_ON_MAX_MS + 1000);
	check(uploaded.replay.length == DEVICE_VIBRATOR_ON_MAX_MS, "at most what the slot says");
	device_vibrator_off();
	check(n_played == 6 && played[5] == 0, "an off stops it");
	check(gains == 1 && gain == 0xffff, "the gain is set once, to the full");
	return failures != 0;
}

// the backend looks for its device once in a process
static bool runs(bool with_waves)
{
	int status;
	pid_t child = fork();
	if (!child) {
		waves = with_waves;
		int failed = run();
		fflush(stdout);
		_exit(failed);
	}
	return waitpid(child, &status, 0) == child && !status;
}

int main(void)
{
	bool rumble = runs(false), periodic = runs(true);
	printf("rumble %s, waves %s\n", rumble ? "ok" : "failed", periodic ? "ok" : "failed");
	return !rumble || !periodic;
}

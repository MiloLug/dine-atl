/* SPDX-License-Identifier: MIT */
#include <errno.h>
#include <fcntl.h>
#include <gudev/gudev.h>
#include <linux/input.h>
#include <pthread.h>
#include <stdio.h>
#include <string.h>
#include <sys/ioctl.h>
#include <unistd.h>

#include "src/slots/device.h"

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER; // effect
static struct ff_effect effect = {.id = -1};

static void send(int fd, int code, int value)
{
	struct input_event event = {.type = EV_FF, .code = code, .value = value};
	if (write(fd, &event, sizeof(event)) != sizeof(event))
		perror("vibrator: write");
}

#define PERIOD_MS 10

// Fills effect with what the device can play, at full strength; false: nothing.
static bool prepare(int fd)
{
	static const int WAVEFORMS[] = {FF_SINE, FF_TRIANGLE, FF_SQUARE};
	enum { BITS = 8 * sizeof(long) };
	unsigned long can[FF_CNT / BITS + 1] = {0};
	if (ioctl(fd, EVIOCGBIT(EV_FF, sizeof(can)), can) < 0)
		return false;
#define CAN(code) (can[(code) / BITS] >> (code) % BITS & 1)
	if (CAN(FF_RUMBLE)) {
		effect.type = FF_RUMBLE;
		effect.u.rumble.strong_magnitude = effect.u.rumble.weak_magnitude = 0xffff;
	} else if (CAN(FF_PERIODIC)) {
		for (unsigned i = 0; i < G_N_ELEMENTS(WAVEFORMS) && !effect.type; i++) {
			if (!CAN(WAVEFORMS[i]))
				continue;
			effect.type = FF_PERIODIC;
			effect.u.periodic.waveform = WAVEFORMS[i];
			effect.u.periodic.period = PERIOD_MS;
			effect.u.periodic.magnitude = 0x7fff;
		}
	}
	if (effect.type && CAN(FF_GAIN))
		send(fd, FF_GAIN, 0xffff); // another program may have left it low
#undef CAN
	return effect.type;
}

static int find_vibrator(void)
{
	int fd = -1;
	GUdevClient *client = g_udev_client_new(NULL);
	GUdevEnumerator *devices = g_udev_enumerator_new(client);
	g_udev_enumerator_add_match_subsystem(devices, "input");
	g_udev_enumerator_add_match_property(devices, "FEEDBACKD_TYPE", "vibra");
	GList *found = g_udev_enumerator_execute(devices);
	for (GList *l = found; l && fd < 0; l = l->next) {
		const char *path = g_udev_device_get_device_file(l->data);
		if (!path)
			continue; // the input device over its event node
		fd = open(path, O_RDWR | O_CLOEXEC);
		if (fd < 0) {
			fprintf(stderr, "vibrator: %s: %s\n", path, strerror(errno));
		} else if (!prepare(fd)) {
			close(fd);
			fd = -1;
		}
	}
	g_list_free_full(found, g_object_unref);
	g_object_unref(devices);
	g_object_unref(client);
	return fd;
}

// kept open for the process; -1: there is none
static int vibrator(void)
{
	static gsize once;
	static int fd;
	if (g_once_init_enter(&once)) {
		fd = find_vibrator();
		g_once_init_leave(&once, 1);
	}
	return fd;
}

bool device_vibrator_present(void)
{
	return vibrator() >= 0;
}

bool device_vibrator_amplitude_control(void)
{
	return false;
}

void device_vibrator_on(int ms)
{
	int fd = vibrator();
	if (fd < 0)
		return;
	pthread_mutex_lock(&lock);
	if (effect.id >= 0)
		send(fd, effect.id, false);
	effect.replay.length = CLAMP(ms, 1, DEVICE_VIBRATOR_ON_MAX_MS); // 0 plays without end
	if (ioctl(fd, EVIOCSFF, &effect) < 0)
		perror("vibrator: EVIOCSFF");
	else
		send(fd, effect.id, true);
	pthread_mutex_unlock(&lock);
}

void device_vibrator_off(void)
{
	int fd = vibrator();
	if (fd < 0)
		return;
	pthread_mutex_lock(&lock);
	if (effect.id >= 0)
		send(fd, effect.id, false);
	pthread_mutex_unlock(&lock);
}

void device_vibrator_set_amplitude(int amplitude)
{
}

int device_vibrator_perform(int effect, int strength)
{
	return -1;
}

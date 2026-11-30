#include <gudev/gudev.h>

#include <fcntl.h>
#include <pthread.h>
#include <stdbool.h>
#include <sys/ioctl.h>
#include <unistd.h>

#include <linux/input.h>

#include "src/slots/device.h"

static pthread_once_t once = PTHREAD_ONCE_INIT;
static int fd = -1;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct ff_effect effect = {.id = -1}; // under lock: the one uploaded, for its length

/* finds a feedbackd-recognized vibrator */
static char *find_vibrator(void)
{
	char *device_file = NULL;

	GUdevClient *udev_client = g_udev_client_new(NULL);
	GList *udev_devices = g_udev_client_query_by_subsystem(udev_client, "input");
	for (GList *l = udev_devices; l != NULL; l = l->next) {
		GUdevDevice *device = l->data;
		if (!g_strcmp0(g_udev_device_get_property(device, "FEEDBACKD_TYPE"), "vibra")) {
			device_file = g_strdup(g_udev_device_get_device_file(device));
			break;
		}
	}

	g_list_free_full(udev_devices, g_object_unref);
	g_object_unref(udev_client);

	return device_file;
}

static void open_vibrator(void)
{
	char *device_file = find_vibrator();
	if (!device_file) {
		g_log(NULL, G_LOG_LEVEL_WARNING, "no feedbackd-recognized vibrator found");
		return;
	}

	fd = open(device_file, O_RDWR);
	if (fd < 0) {
		g_log(NULL, G_LOG_LEVEL_WARNING, "cannot open vibrator device '%s': %m", device_file);
		g_free(device_file);
		return;
	}
	g_free(device_file);

	struct input_event set_gain = {
		.type = EV_FF,
		.code = FF_GAIN,
		/* arbitrary, could possibly be improved */
		.value = 0xFFFFUL * 80 / 100,
	};

	if (write(fd, &set_gain, sizeof(set_gain)) < 0) {
		g_log(NULL, G_LOG_LEVEL_WARNING, "failed to set gain on vibrator: %m");
	}
}

static bool vibrator(void)
{
	pthread_once(&once, open_vibrator);
	return fd >= 0;
}

static void play(int value)
{
	struct input_event play = {
		.type = EV_FF,
		.code = effect.id,
		.value = value,
	};

	if (write(fd, (const void *)&play, sizeof(play)) < 0) {
		g_log(NULL, G_LOG_LEVEL_WARNING, "failed to play vibration: %m");
	}
}

bool device_vibrator_present(void)
{
	return vibrator();
}

bool device_vibrator_amplitude_control(void)
{
	return false;
}

void device_vibrator_on(int ms)
{
	if (!vibrator())
		return;
	pthread_mutex_lock(&lock);
	if (effect.id != -1 && effect.replay.length != ms) {
		ioctl(fd, EVIOCRMFF, effect.id);
		effect.id = -1;
	}

	if (effect.id == -1) {
		/* arbitrary, could possibly be improved */
		effect.type = FF_PERIODIC;
		effect.u.periodic.waveform = FF_SINE;
		effect.u.periodic.period = 10;
		effect.u.periodic.magnitude = 0x7fff;
		effect.u.periodic.offset = 0;
		effect.u.periodic.phase = 0;
		effect.direction = 0x4000;
		effect.u.periodic.envelope.attack_length = 1000;
		effect.u.periodic.envelope.attack_level = 0x7fff;
		effect.u.periodic.envelope.fade_length = 1000;
		effect.u.periodic.envelope.fade_level = 0x7fff;
		effect.trigger.button = 0;
		effect.trigger.interval = 0;

		effect.replay.length = ms;
		effect.replay.delay = 0;

		if (ioctl(fd, EVIOCSFF, &effect) < 0) {
			g_log(NULL, G_LOG_LEVEL_WARNING, "failed to upload vibration: %m");
			effect.id = -1;
		}
	}

	if (effect.id != -1)
		play(1);
	pthread_mutex_unlock(&lock);
}

void device_vibrator_off(void)
{
	if (!vibrator())
		return;
	pthread_mutex_lock(&lock);
	if (effect.id != -1)
		play(0);
	pthread_mutex_unlock(&lock);
}

void device_vibrator_set_amplitude(int amplitude) {}

int device_vibrator_perform(int effect_id, int strength)
{
	return -1;
}

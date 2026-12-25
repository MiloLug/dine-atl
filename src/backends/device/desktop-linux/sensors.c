/* SPDX-License-Identifier: MIT */
#include <glib.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "src/shared/upcall.h"
#include "src/slots/device.h"

#ifndef IIO_DEVICES // a native test points it at a tree of its own
#define IIO_DEVICES "/sys/bus/iio/devices"
#endif
#define MIN_PERIOD_US 10000

#define TYPE_ACCELEROMETER          1 // Sensor.TYPE_ACCELEROMETER
#define SENSOR_STATUS_ACCURACY_HIGH 3 // SensorManager.SENSOR_STATUS_ACCURACY_HIGH

static pthread_once_t once = PTHREAD_ONCE_INIT;
static char *device; // the accelerometer's IIO directory; NULL: none
static float scale;
static float mount[3][3] = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
static struct device_sensor accelerometer = {
	.type = TYPE_ACCELEROMETER,
	.vendor = "Linux IIO",
	.version = 1,
	.min_delay_us = MIN_PERIOD_US,
};

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static guint timer; // under lock; 0: stopped

static char *read_file(const char *name)
{
	char *path = g_build_filename(device, name, NULL);
	char *contents = NULL;
	g_file_get_contents(path, &contents, NULL, NULL);
	g_free(path);
	return contents;
}

static bool read_float(const char *name, float *value)
{
	char *contents = read_file(name);
	if (!contents)
		return false;
	char *end; // strtof would read the locale's decimal comma
	*value = g_ascii_strtod(contents, &end);
	bool read = end != contents;
	g_free(contents);
	return read;
}

// the range a channel's raw value spans: its scan element's bits ("le:s12/16>>4"), 0 when unknown
static float max_range(float scale)
{
	char *type = read_file("scan_elements/in_accel_x_type");
	char sign;
	int bits;
	float range = 0;
	if (type && sscanf(type, "%*c%*c:%c%d", &sign, &bits) == 2 && bits > 1 && bits < 32)
		range = scale * (float)(1u << (sign == 's' ? bits - 1 : bits));
	g_free(type);
	return range;
}

// "0, 1, 0; 1, 0, 0; 0, 0, -1"
static bool read_matrix(const char *name, float matrix[3][3])
{
	char *contents = read_file(name);
	const char *at = contents;
	bool read = at != NULL;
	for (int i = 0; read && i < 9; i++) {
		char *end;
		matrix[i / 3][i % 3] = g_ascii_strtod(at, &end);
		read = end != at;
		at = end + strspn(end, ",; \t\n");
	}
	g_free(contents);
	return read;
}

// whether device has all that a sample needs
static bool usable(void)
{
	static const char *const channels[] = {"in_accel_x_raw", "in_accel_y_raw", "in_accel_z_raw"};
	for (int i = 0; i < 3; i++) {
		char *path = g_build_filename(device, channels[i], NULL);
		bool exists = g_file_test(path, G_FILE_TEST_EXISTS);
		g_free(path);
		if (!exists)
			return false;
	}
	return read_float("in_accel_scale", &scale) && scale > 0;
}

static int compare_names(const void *a, const void *b)
{
	return strcmp(*(char *const *)a, *(char *const *)b);
}

static void find(void)
{
	GDir *dir = g_dir_open(IIO_DEVICES, 0, NULL);
	if (!dir)
		return;
	GPtrArray *names = g_ptr_array_new_with_free_func(g_free);
	const char *name;
	while ((name = g_dir_read_name(dir)))
		g_ptr_array_add(names, g_strdup(name));
	g_dir_close(dir);
	g_ptr_array_sort(names, compare_names);
	for (guint i = 0; !device && i < names->len; i++) {
		device = g_build_filename(IIO_DEVICES, names->pdata[i], NULL);
		if (!usable())
			g_clear_pointer(&device, g_free);
	}
	g_ptr_array_unref(names);
	if (!device)
		return;

	static const char *const matrices[] = {"in_accel_mount_matrix", "in_mount_matrix", "mount_matrix"};
	for (int i = 0; i < 3; i++) {
		float matrix[3][3];
		if (read_matrix(matrices[i], matrix)) {
			memcpy(mount, matrix, sizeof(mount));
			break;
		}
	}
	char *sysfs_name = read_file("name");
	accelerometer.name = sysfs_name && *g_strchomp(sysfs_name) ? sysfs_name : "Accelerometer";
	accelerometer.resolution = scale;
	accelerometer.max_range = max_range(scale);
}

int device_sensors_list(const struct device_sensor **sensors)
{
	pthread_once(&once, find);
	*sensors = &accelerometer;
	return device ? 1 : 0;
}

// on the GTK main loop
static gboolean tick(gpointer data)
{
	static const char *const raw_names[] = {"in_accel_x_raw", "in_accel_y_raw", "in_accel_z_raw"};
	static const char *const offset_names[] = {"in_accel_x_offset", "in_accel_y_offset", "in_accel_z_offset"};
	float axes[3], values[3] = {0};
	for (int i = 0; i < 3; i++) {
		float raw, offset;
		if (!read_float(raw_names[i], &raw))
			return G_SOURCE_CONTINUE;
		if (!read_float(offset_names[i], &offset) && !read_float("in_accel_offset", &offset))
			offset = 0;
		axes[i] = -(raw + offset) * scale;
	}
	for (int row = 0; row < 3; row++)
		for (int column = 0; column < 3; column++)
			values[column] += axes[row] * mount[row][column];
	atl_upcall_sensor_event(0, atl_elapsed_ns(), SENSOR_STATUS_ACCURACY_HIGH, values, 3);
	return G_SOURCE_CONTINUE;
}

void device_sensors_start(int index, int period_us)
{
	pthread_mutex_lock(&lock);
	if (timer)
		g_source_remove(timer);
	timer = g_timeout_add((period_us + 500) / 1000, tick, NULL);
	pthread_mutex_unlock(&lock);
}

void device_sensors_stop(int index)
{
	pthread_mutex_lock(&lock);
	if (timer)
		g_source_remove(timer);
	timer = 0;
	pthread_mutex_unlock(&lock);
}

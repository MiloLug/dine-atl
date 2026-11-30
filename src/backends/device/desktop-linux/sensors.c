#include <glib.h>
#include <graphene.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "src/shared/upcall.h"
#include "src/slots/device.h"

#ifndef IIO_DEVICES // a native test points it at a tree of its own
#define IIO_DEVICES "/sys/bus/iio/devices"
#endif
#define MIN_PERIOD_US 10000 // a shorter timer can lock the GTK main loop up

#define TYPE_ACCELEROMETER          1 // Sensor.TYPE_ACCELEROMETER
#define SENSOR_STATUS_ACCURACY_HIGH 3 // SensorManager.SENSOR_STATUS_ACCURACY_HIGH

static const char *const files[] = {"in_accel_x_raw", "in_accel_y_raw", "in_accel_z_raw", "in_accel_scale", "in_mount_matrix"};

static pthread_once_t once = PTHREAD_ONCE_INIT;
static char *device; // the accelerometer's IIO directory; NULL: none
static struct device_sensor accelerometer = {
	.type = TYPE_ACCELEROMETER,
	.vendor = "Linux IIO",
	.version = 1,
	.min_delay_us = MIN_PERIOD_US,
};
static graphene_matrix_t mount;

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
	char *end;
	*value = strtof(contents, &end);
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

static void find(void)
{
	GDir *dir = g_dir_open(IIO_DEVICES, 0, NULL); // no IIO bus: no accelerometer
	if (!dir)
		return;
	const char *entry;
	while (!device && (entry = g_dir_read_name(dir))) {
		char *candidate = g_build_filename(IIO_DEVICES, entry, NULL);
		bool complete = true;
		for (size_t i = 0; complete && i < G_N_ELEMENTS(files); i++) {
			char *path = g_build_filename(candidate, files[i], NULL);
			complete = g_file_test(path, G_FILE_TEST_IS_REGULAR);
			g_free(path);
		}
		if (complete)
			device = candidate;
		else
			g_free(candidate);
	}
	g_dir_close(dir);
	if (!device)
		return;

	char *name = read_file("name");
	accelerometer.name = name ? g_strstrip(name) : "IIO accelerometer";
	float scale = 0;
	read_float("in_accel_scale", &scale);
	accelerometer.resolution = scale;
	accelerometer.max_range = max_range(scale);

	float m[16] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
	char *matrix = read_file("in_mount_matrix");
	if (matrix)
		sscanf(matrix, "%f, %f, %f; %f, %f, %f; %f, %f, %f", &m[0], &m[1], &m[2], &m[4], &m[5], &m[6], &m[8], &m[9], &m[10]);
	g_free(matrix);
	graphene_matrix_init_from_float(&mount, m);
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
	float raw[3], scale;
	if (!read_float("in_accel_x_raw", &raw[0]) || !read_float("in_accel_y_raw", &raw[1])
	    || !read_float("in_accel_z_raw", &raw[2]) || !read_float("in_accel_scale", &scale))
		return G_SOURCE_CONTINUE;
	graphene_vec3_t vector;
	graphene_vec3_init(&vector, raw[0], raw[1], raw[2]);
	graphene_vec3_scale(&vector, -scale, &vector);
	graphene_matrix_transform_vec3(&mount, &vector, &vector);
	float values[] = {graphene_vec3_get_x(&vector), graphene_vec3_get_y(&vector), graphene_vec3_get_z(&vector)};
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

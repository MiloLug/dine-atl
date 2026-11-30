/* The desktop-linux backend's IIO accelerometer on a fake sysfs tree (IIO_DEVICES): found past an
 * incomplete device, with its name, scale and range; its values negated and turned by the mount
 * matrix; its timer at the period, gone after the stop. */

#include <glib.h>
#include <glib/gstdio.h>
#include <math.h>
#include <stdio.h>
#include <unistd.h>

#include "src/shared/upcall.h"
#include "src/slots/device.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

static int events;
static float last[3];
static int64_t last_stamp;

void atl_upcall_sensor_event(int index, int64_t timestamp_ns, int accuracy, const float *values, int n)
{
	check(index == 0 && n == 3 && accuracy == 3, "an accelerometer event of high accuracy");
	events++;
	last[0] = values[0];
	last[1] = values[1];
	last[2] = values[2];
	last_stamp = timestamp_ns;
}

int64_t atl_elapsed_ns(void)
{
	return g_get_monotonic_time() * 1000;
}

static void put(const char *device, const char *name, const char *contents)
{
	char *path = g_build_filename(IIO_DEVICES, device, name, NULL);
	char *dir = g_path_get_dirname(path);
	g_mkdir_with_parents(dir, 0755);
	g_file_set_contents(path, contents, -1, NULL);
	g_free(dir);
	g_free(path);
}

static void remove_tree(const char *path)
{
	GDir *dir = g_dir_open(path, 0, NULL);
	if (dir) {
		const char *name;
		while ((name = g_dir_read_name(dir))) {
			char *child = g_build_filename(path, name, NULL);
			remove_tree(child);
			g_free(child);
		}
		g_dir_close(dir);
	}
	g_remove(path);
}

static void run_for(int ms)
{
	int64_t end = g_get_monotonic_time() + ms * 1000;
	while (g_get_monotonic_time() < end) {
		g_main_context_iteration(NULL, FALSE);
		g_usleep(1000);
	}
}

static bool near(float a, float b)
{
	return fabsf(a - b) < 1e-4f;
}

int main(void)
{
	alarm(30);
	remove_tree(IIO_DEVICES);
	put("iio:device0", "in_accel_x_raw", "5\n"); // no scale or mount matrix
	put("iio:device1", "name", "test-accel\n");
	put("iio:device1", "in_accel_x_raw", "100\n");
	put("iio:device1", "in_accel_y_raw", "-200\n");
	put("iio:device1", "in_accel_z_raw", "300\n");
	put("iio:device1", "in_accel_scale", "0.010000\n");
	put("iio:device1", "in_mount_matrix", "0, 1, 0; -1, 0, 0; 0, 0, 1\n");
	put("iio:device1", "scan_elements/in_accel_x_type", "le:s12/16>>4\n");

	const struct device_sensor *list;
	check(device_sensors_list(&list) == 1, "one accelerometer");
	check(list[0].type == 1 && !g_strcmp0(list[0].name, "test-accel") && near(list[0].resolution, 0.01f)
	              && near(list[0].max_range, 20.48f) && list[0].min_delay_us == 10000,
	      "its type, sysfs name, scale as resolution, 12-bit range and minimum delay");

	int64_t start = atl_elapsed_ns();
	device_sensors_start(0, 20000);
	run_for(150);
	check(events >= 3 && events <= 9, "a 20 ms timer");
	check(near(last[0], -2) && near(last[1], -1) && near(last[2], -3), "the values negated, then turned by the mount matrix");
	check(last_stamp > start, "stamped on atl_elapsed_ns's clock");

	device_sensors_start(0, 100000);
	events = 0;
	run_for(150);
	check(events >= 1 && events <= 2, "a new period replaces the timer");

	device_sensors_stop(0);
	events = 0;
	run_for(100);
	check(events == 0, "no events after the stop");

	remove_tree(IIO_DEVICES);
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}

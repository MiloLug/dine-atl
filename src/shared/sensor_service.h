/* SPDX-License-Identifier: MIT */
#ifndef SHARED_SENSOR_SERVICE_H
#define SHARED_SENSOR_SERVICE_H

#include <stdbool.h>
#include <stdint.h>

/* The device slot's sensors for every app, as AOSP's SensorService: a listener queue enables
 * sensors at a period, each sensor runs one hardware stream at the shortest period of the queues
 * of every app that enabled it, and each queue keeps its sensors' events until its owner takes
 * them. No JNI: SystemSensorManager's natives (android_hardware_SystemSensorManager.c) and the NDK's
 * ASensorEventQueue (src/libandroid/sensor.c) own the queues.
 * Every call takes any thread. */

#define SENSOR_SERVICE_VALUES 16 // per event, as AOSP's sensors_event_t
/* A queue keeps this many events over all its sensors and drops the oldest beyond: about what an
 * AOSP connection without FIFO sensors holds (4 KiB socket, 100 KiB cache, 104-byte events). */
#define SENSOR_SERVICE_EVENTS ((4 * 1024 + 100 * 1024) / 104)

struct atl_app;
struct device_sensor;
struct sensor_queue;

// Sensor.REPORTING_MODE_*, the NDK's AREPORTING_MODE_*
enum {
	SENSOR_CONTINUOUS = 0,
	SENSOR_ON_CHANGE = 1,
	SENSOR_ONE_SHOT = 2,
	SENSOR_SPECIAL = 3,
};
int sensor_service_reporting_mode(const struct device_sensor *sensor);
/* The permission an app needs to get the sensor's events, "" for none. */
const char *sensor_service_permission(const struct device_sensor *sensor);

struct sensor_queue_event {
	int index;           // the sensor's, in atl_device_sensors_list
	bool flush_complete; // a flush of the sensor finished; no values
	int accuracy;        // SensorManager.SENSOR_STATUS_*
	int64_t timestamp_ns;
	float values[SENSOR_SERVICE_VALUES];
};

/* A queue of app (NULL: of no app), ended and released from the start when the app has ended. signal(owner) runs,
 * under the service's lock, when the queue gets an event or a flush and has no signal pending since
 * its last take. release(owner) runs once, at the queue's free or its app's end, whichever is
 * first, and no signal follows it. */
struct sensor_queue *sensor_service_queue_new(struct atl_app *app, void (*signal)(void *owner),
                                              void (*release)(void *owner), void *owner);
/* Enables the sensor for the queue, or changes its period and withheld state: 0, or -1 for an
 * index outside the list or a queue whose app ended. A withheld sensor (the app lacks access) stays
 * enabled but gets no events, no flush, and no part in its stream. */
int sensor_service_enable(struct sensor_queue *queue, int index, int period_us, bool withheld);
/* 0, or -1 when the queue has the sensor disabled. */
int sensor_service_withhold(struct sensor_queue *queue, int index, bool withheld);
/* 0, or -1 when the queue has the sensor disabled; its events wait no more. */
int sensor_service_disable(struct sensor_queue *queue, int index);
/* A flush complete event of each enabled sensor not withheld, after that sensor's events so far:
 * 0, or -1 for a queue whose app ended or that has a sensor withheld. */
int sensor_service_flush(struct sensor_queue *queue);
/* At most max of the queue's events, oldest first; their count. The next event signals again. */
int sensor_service_take(struct sensor_queue *queue, struct sensor_queue_event *events, int max);
/* The owner can't hand events on (its Looper quit): the queue's events go, and it keeps no more. */
void sensor_service_post_failed(struct sensor_queue *queue);
/* Disables the queue's sensors and frees it. */
void sensor_service_queue_free(struct sensor_queue *queue);
/* The app's queues end: their sensors are disabled and their events go; each still needs its free. */
void sensor_service_app_end(struct atl_app *app);
#ifdef ATL_TEST_HOOKS
/* How many queues, of every app, have the sensor enabled and not withheld. */
int sensor_service_queues(int index);
#endif

#endif

/* SPDX-License-Identifier: MIT */
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <pthread.h>
#include <sched.h>
#include <stdarg.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/resource.h>

#define __DEPRECATED_IN(api) // ASensorManager_getInstance is tested too
#include <android/sensor.h>

#include "src/api-impl-jni/util.h"
#include "src/shared/app.h"
#include "src/shared/device_hooks.h"
#include "src/shared/sensor_service.h"
#include "src/shared/upcall.h"
#include "tests/shared/services_over.h"

static atomic_int failed;
#define CHECK(condition) do { \
		if (!(condition)) { \
			printf("%s:%d: %s\n", __FILE__, __LINE__, #condition); \
			failed = 1; \
		} \
	} while (0)

#define BAD_VALUE (-EINVAL)
#define INVALID_OPERATION (-ENOSYS)
#define ENDS 500 // of an app, against another thread

/* The machine's sensors: their indexes. The others of AOSP's types follow. */
enum {
	ACCELEROMETER,
	STEP_COUNTER, // needs a permission
	LIGHT,
	MOTION, // one-shot
	PROXIMITY,
	ACCELEROMETER_2,
	HEART_RATE,
	FIRST_SENSORS,
};
static struct device_sensor devices[128] = {
	{ASENSOR_TYPE_ACCELEROMETER, "accelerometer", "vendor 0", 1, 20, 0.5f, 1, 10000, 1000000},
	{ASENSOR_TYPE_STEP_COUNTER, "steps", "vendor 1", 1, 20, 1, 1, 0, 0},
	{ASENSOR_TYPE_LIGHT, "light", "vendor 2", 1, 20, 2, 1, 0, 0},
	{ASENSOR_TYPE_SIGNIFICANT_MOTION, "motion", "vendor 3", 1, 1, 1, 1, -1, 0},
	{ASENSOR_TYPE_PROXIMITY, "proximity", "vendor 4", 1, 1, 1, 1, 0, 0},
	{ASENSOR_TYPE_ACCELEROMETER, "second", "vendor 5", 1, 1, 1, 1, 5000, 0},
	{ASENSOR_TYPE_HEART_RATE, "heart", "vendor 6", 1, 1, 1, 1, 0, 0},
};
static atomic_int n_devices = FIRST_SENSORS;
static atomic_int periods[128]; // 0: stopped

int device_sensors_list(const struct device_sensor **sensors)
{
	*sensors = devices;
	return n_devices;
}

void device_sensors_start(int index, int period_us)
{
	periods[index] = period_us;
}

void device_sensors_stop(int index)
{
	periods[index] = 0;
}

static int add_device(int type)
{
	devices[n_devices] = (struct device_sensor){.type = type, .name = "added", .vendor = "added"};
	return n_devices++;
}

static struct atl_app apps[8 + 2 * ENDS]; // an ended app's address isn't used again
static int n_apps;
static _Thread_local struct atl_app *current_app;

struct atl_app *atl_app_current(void)
{
	return current_app;
}

static atomic_int logs;
static char last_log[256];

int android_log_printf(android_LogPriority prio, const char *tag, const char *fmt, ...)
{
	va_list args;
	va_start(args, fmt);
	int n = vsnprintf(last_log, sizeof(last_log), fmt, args);
	va_end(args);
	CHECK(prio == ANDROID_LOG_ERROR);
	CHECK(!strcmp(tag, "sensor"));
	logs++;
	return n;
}

struct ALooper {
	int references;
	int fd; // -1: none
	int ident, events;
	ALooper_callbackFunc callback;
	void *data;
};

void ALooper_acquire(ALooper *looper)
{
	looper->references++;
}

void ALooper_release(ALooper *looper)
{
	looper->references--;
}

int ALooper_addFd(ALooper *looper, int fd, int ident, int events, ALooper_callbackFunc callback, void *data)
{
	CHECK(looper->fd == -1);
	*looper = (struct ALooper){looper->references, fd, ident, events, callback, data};
	return 1;
}

int ALooper_removeFd(ALooper *looper, int fd)
{
	CHECK(looper->fd == fd && fcntl(fd, F_GETFD) != -1);
	looper->fd = -1;
	return 1;
}

static bool readable(int fd)
{
	struct pollfd pfd = {.fd = fd, .events = POLLIN};
	return poll(&pfd, 1, 0) == 1;
}

// the events wait, or none does, by every sign the queue gives without taking one
static bool waits(ASensorEventQueue *queue, const ALooper *looper, bool expected)
{
	return readable(looper->fd) == expected && ASensorEventQueue_hasEvents(queue) == expected;
}

static void send(int index, int64_t timestamp)
{
	float values[3] = {timestamp, 0, -1};
	atl_upcall_sensor_event(index, timestamp, ASENSOR_STATUS_ACCURACY_HIGH, values, 3);
}

static int open_fds(void)
{
	int n = 0;
	for (int fd = 0; fd < 1024; fd++)
		n += fcntl(fd, F_GETFD) != -1;
	return n;
}

static ASensorManager *manager;

static ASensor const *sensor_at(int index)
{
	ASensorList list;
	int n = ASensorManager_getSensorList(manager, &list);
	for (int i = 0; i < n; i++) {
		if (ASensor_getHandle(list[i]) == index)
			return list[i];
	}
	return NULL;
}

static ASensorEventQueue *new_queue(ALooper *looper)
{
	*looper = (ALooper){.references = 1, .fd = -1};
	return ASensorManager_createEventQueue(manager, looper, 3, NULL, NULL);
}

static void destroy(ASensorEventQueue *queue, ALooper *looper)
{
	CHECK(looper->references == 2);
	CHECK(ASensorManager_destroyEventQueue(manager, queue) == 0);
	CHECK(looper->references == 1 && looper->fd == -1);
}

static void test_list(void)
{
	manager = ASensorManager_getInstance();
	CHECK(manager && ASensorManager_getInstanceForPackage("a.b") == manager);
	CHECK(ASensorManager_getInstanceForPackage(NULL) == manager);

	static const int listed[] = {ACCELEROMETER, LIGHT, MOTION, PROXIMITY, ACCELEROMETER_2, HEART_RATE};
	ASensorList list, again;
	ASensor const *copy[6];
	CHECK(ASensorManager_getSensorList(manager, NULL) == 6);
	CHECK(ASensorManager_getSensorList(manager, &list) == 6);
	for (int i = 0; i < 6; i++) {
		const struct device_sensor *device = &devices[listed[i]];
		copy[i] = list[i];
		CHECK(ASensor_getHandle(list[i]) == listed[i]);
		CHECK(!strcmp(ASensor_getName(list[i]), device->name));
		CHECK(!strcmp(ASensor_getVendor(list[i]), device->vendor));
		CHECK(ASensor_getType(list[i]) == device->type);
		CHECK(ASensor_getResolution(list[i]) == device->resolution);
		CHECK(ASensor_getMinDelay(list[i]) == device->min_delay_us);
		CHECK(ASensor_getFifoMaxEventCount(list[i]) == 0);
		CHECK(ASensor_getFifoReservedEventCount(list[i]) == 0);
		CHECK(!ASensor_isWakeUpSensor(list[i]));
		CHECK(!ASensor_isDirectChannelTypeSupported(list[i], ASENSOR_DIRECT_CHANNEL_TYPE_SHARED_MEMORY));
		CHECK(!ASensor_isDirectChannelTypeSupported(list[i], ASENSOR_DIRECT_CHANNEL_TYPE_HARDWARE_BUFFER));
		CHECK(ASensor_getHighestDirectReportRateLevel(list[i]) == ASENSOR_DIRECT_RATE_STOP);
	}
	CHECK(ASensorManager_getSensorList(manager, &again) == 6 && again == list);

	// it grows: what was handed out stays
	int step_detector = add_device(ASENSOR_TYPE_STEP_DETECTOR), gravity = add_device(ASENSOR_TYPE_GRAVITY);
	CHECK(ASensorManager_getSensorList(manager, &again) == 7);
	CHECK(!memcmp(list, copy, sizeof(copy)) && !memcmp(again, copy, sizeof(copy)));
	CHECK(ASensor_getHandle(again[6]) == gravity);
	CHECK(!strcmp(ASensor_getName(copy[0]), "accelerometer"));
	CHECK(!sensor_at(step_detector) && !sensor_at(STEP_COUNTER));

	CHECK(ASensorManager_getDefaultSensor(manager, ASENSOR_TYPE_ACCELEROMETER) == list[0]);
	CHECK(ASensorManager_getDefaultSensor(manager, ASENSOR_TYPE_GRAVITY) == again[6]);
	CHECK(!ASensorManager_getDefaultSensor(manager, ASENSOR_TYPE_STEP_COUNTER));
	CHECK(!ASensorManager_getDefaultSensor(manager, ASENSOR_TYPE_PRESSURE));
	CHECK(ASensorManager_getDefaultSensorEx(manager, ASENSOR_TYPE_ACCELEROMETER, false) == list[0]);
	CHECK(!ASensorManager_getDefaultSensorEx(manager, ASENSOR_TYPE_ACCELEROMETER, true));
	CHECK(!ASensorManager_getDefaultSensorEx(manager, ASENSOR_TYPE_STEP_COUNTER, false));
	CHECK(ASensorManager_getDefaultSensorEx(manager, ASENSOR_TYPE_PROXIMITY, false) == sensor_at(PROXIMITY));
	CHECK(logs == 0);
}

static void test_types(void)
{
	// AOSP's getDefaultSensor wants a wake-up sensor of some types
	static const struct {
		int type;
		const char *name;
		int mode;
		bool wake_up;
	} types[] = {
		{1, "android.sensor.accelerometer", AREPORTING_MODE_CONTINUOUS, false},
		{2, "android.sensor.magnetic_field", AREPORTING_MODE_CONTINUOUS, false},
		{3, "android.sensor.orientation", AREPORTING_MODE_CONTINUOUS, false},
		{4, "android.sensor.gyroscope", AREPORTING_MODE_CONTINUOUS, false},
		{5, "android.sensor.light", AREPORTING_MODE_ON_CHANGE, false},
		{6, "android.sensor.pressure", AREPORTING_MODE_CONTINUOUS, false},
		{7, "android.sensor.temperature", AREPORTING_MODE_ON_CHANGE, false},
		{8, "android.sensor.proximity", AREPORTING_MODE_ON_CHANGE, true},
		{9, "android.sensor.gravity", AREPORTING_MODE_CONTINUOUS, false},
		{10, "android.sensor.linear_acceleration", AREPORTING_MODE_CONTINUOUS, false},
		{11, "android.sensor.rotation_vector", AREPORTING_MODE_CONTINUOUS, false},
		{12, "android.sensor.relative_humidity", AREPORTING_MODE_ON_CHANGE, false},
		{13, "android.sensor.ambient_temperature", AREPORTING_MODE_ON_CHANGE, false},
		{14, "android.sensor.magnetic_field_uncalibrated", AREPORTING_MODE_CONTINUOUS, false},
		{15, "android.sensor.game_rotation_vector", AREPORTING_MODE_CONTINUOUS, false},
		{16, "android.sensor.gyroscope_uncalibrated", AREPORTING_MODE_CONTINUOUS, false},
		{17, "android.sensor.significant_motion", AREPORTING_MODE_ONE_SHOT, true},
		{20, "android.sensor.geomagnetic_rotation_vector", AREPORTING_MODE_CONTINUOUS, false},
		{21, "android.sensor.heart_rate", AREPORTING_MODE_ON_CHANGE, false},
		{22, "android.sensor.tilt_detector", AREPORTING_MODE_SPECIAL_TRIGGER, true},
		{23, "android.sensor.wake_gesture", AREPORTING_MODE_ONE_SHOT, true},
		{24, "android.sensor.glance_gesture", AREPORTING_MODE_ONE_SHOT, true},
		{25, "android.sensor.pick_up_gesture", AREPORTING_MODE_ONE_SHOT, true},
		{26, "android.sensor.wrist_tilt_gesture", AREPORTING_MODE_SPECIAL_TRIGGER, true},
		{28, "android.sensor.pose_6dof", AREPORTING_MODE_CONTINUOUS, false},
		{29, "android.sensor.stationary_detect", AREPORTING_MODE_ONE_SHOT, false},
		{30, "android.sensor.motion_detect", AREPORTING_MODE_ONE_SHOT, false},
		{31, "android.sensor.heart_beat", AREPORTING_MODE_SPECIAL_TRIGGER, false},
		{32, "android.sensor.dynamic_sensor_meta", AREPORTING_MODE_SPECIAL_TRIGGER, false},
		{34, "android.sensor.low_latency_offbody_detect", AREPORTING_MODE_ON_CHANGE, true},
		{35, "android.sensor.accelerometer_uncalibrated", AREPORTING_MODE_CONTINUOUS, false},
		// unknown to AOSP's Sensor.cpp; with no minimum delay, on-change
		{0, "", AREPORTING_MODE_ON_CHANGE, false},
		{27, "", AREPORTING_MODE_ON_CHANGE, false},
		{36, "", AREPORTING_MODE_ON_CHANGE, false},
		{65536, "", AREPORTING_MODE_ON_CHANGE, false},
		{-5, "", AREPORTING_MODE_ON_CHANGE, false},
	};
	for (size_t i = 0; i < sizeof(types) / sizeof(types[0]); i++) {
		int index = add_device(types[i].type);
		ASensor const *sensor = sensor_at(index);
		if (strcmp(ASensor_getStringType(sensor), types[i].name) ||
		    ASensor_getReportingMode(sensor) != types[i].mode ||
		    !ASensorManager_getDefaultSensor(manager, types[i].type) != types[i].wake_up ||
		    !ASensorManager_getDefaultSensorEx(manager, types[i].type, false) ||
		    ASensorManager_getDefaultSensorEx(manager, types[i].type, true)) {
			printf("type %d\n", types[i].type);
			failed = 1;
		}
	}
}

#define REJECTS(call, answer, message) do { \
		int before = logs; \
		CHECK((call) == (answer)); \
		CHECK(logs == before + 1 && !strcmp(last_log, message)); \
	} while (0)

static void test_arguments(void)
{
	ALooper looper;
	ASensorEventQueue *queue = new_queue(&looper);
	ASensor const *light = sensor_at(LIGHT);
	ASensorEvent event;
	int byte;
	AHardwareBuffer const *buffer = (AHardwareBuffer const *)&byte;

	REJECTS(ASensorManager_getSensorList(NULL, NULL), BAD_VALUE, "ASensorManager_getSensorList: manager cannot be NULL");
	REJECTS(ASensorManager_getDefaultSensor(NULL, 1), NULL, "ASensorManager_getDefaultSensor: manager cannot be NULL");
	REJECTS(ASensorManager_getDefaultSensorEx(NULL, 1, false), NULL, "ASensorManager_getDefaultSensorEx: manager cannot be NULL");
	REJECTS(ASensorManager_createEventQueue(NULL, &looper, 0, NULL, NULL), NULL, "ASensorManager_createEventQueue: manager cannot be NULL");
	REJECTS(ASensorManager_createEventQueue(manager, NULL, 0, NULL, NULL), NULL, "ASensorManager_createEventQueue: looper cannot be NULL");
	REJECTS(ASensorManager_destroyEventQueue(NULL, queue), BAD_VALUE, "ASensorManager_destroyEventQueue: manager cannot be NULL");
	REJECTS(ASensorManager_destroyEventQueue(manager, NULL), BAD_VALUE, "ASensorManager_destroyEventQueue: queue cannot be NULL");

	REJECTS(ASensorManager_createSharedMemoryDirectChannel(NULL, 0, 104), BAD_VALUE, "ASensorManager_createSharedMemoryDirectChannel: manager cannot be NULL");
	REJECTS(ASensorManager_createSharedMemoryDirectChannel(manager, -1, 104), BAD_VALUE, "ASensorManager_createSharedMemoryDirectChannel: fd is invalid.");
	REJECTS(ASensorManager_createSharedMemoryDirectChannel(manager, 0, 103), BAD_VALUE, "ASensorManager_createSharedMemoryDirectChannel: size has to be greater or equal to sizeof(ASensorEvent).");
	REJECTS(ASensorManager_createHardwareBufferDirectChannel(NULL, buffer, 104), BAD_VALUE, "ASensorManager_createHardwareBufferDirectChannel: manager cannot be NULL");
	REJECTS(ASensorManager_createHardwareBufferDirectChannel(manager, NULL, 104), BAD_VALUE, "ASensorManager_createHardwareBufferDirectChannel: buffer cannot be NULL");
	REJECTS(ASensorManager_createHardwareBufferDirectChannel(manager, buffer, 103), BAD_VALUE, "ASensorManager_createHardwareBufferDirectChannel: size has to be greater or equal to sizeof(ASensorEvent).");
	REJECTS(ASensorManager_configureDirectReport(NULL, light, 1, 1), BAD_VALUE, "ASensorManager_configureDirectReport: manager cannot be NULL");
	REJECTS(ASensorManager_configureDirectReport(manager, NULL, 1, 1), BAD_VALUE, "ASensorManager_configureDirectReport: sensor cannot be null when rate is not ASENSOR_DIRECT_RATE_STOP");
	REJECTS((ASensorManager_destroyDirectChannel(NULL, 1), 0), 0, "ASensorManager_destroyDirectChannel: manager cannot be NULL");

	REJECTS(ASensorEventQueue_registerSensor(NULL, light, 0, 0), BAD_VALUE, "ASensorEventQueue_registerSensor: queue cannot be NULL");
	REJECTS(ASensorEventQueue_registerSensor(queue, NULL, 0, 0), BAD_VALUE, "ASensorEventQueue_registerSensor: sensor cannot be NULL");
	REJECTS(ASensorEventQueue_registerSensor(queue, light, -1, 0), BAD_VALUE, "ASensorEventQueue_registerSensor: samplingPeriodUs and maxBatchReportLatencyUs cannot be negative");
	REJECTS(ASensorEventQueue_registerSensor(queue, light, 0, -1), BAD_VALUE, "ASensorEventQueue_registerSensor: samplingPeriodUs and maxBatchReportLatencyUs cannot be negative");
	REJECTS(ASensorEventQueue_enableSensor(NULL, light), BAD_VALUE, "ASensorEventQueue_enableSensor: queue cannot be NULL");
	REJECTS(ASensorEventQueue_enableSensor(queue, NULL), BAD_VALUE, "ASensorEventQueue_enableSensor: sensor cannot be NULL");
	REJECTS(ASensorEventQueue_disableSensor(NULL, light), BAD_VALUE, "ASensorEventQueue_disableSensor: queue cannot be NULL");
	REJECTS(ASensorEventQueue_disableSensor(queue, NULL), BAD_VALUE, "ASensorEventQueue_disableSensor: sensor cannot be NULL");
	REJECTS(ASensorEventQueue_setEventRate(NULL, light, 0), BAD_VALUE, "ASensorEventQueue_setEventRate: queue cannot be NULL");
	REJECTS(ASensorEventQueue_setEventRate(queue, NULL, 0), BAD_VALUE, "ASensorEventQueue_setEventRate: sensor cannot be NULL");
	REJECTS(ASensorEventQueue_setEventRate(queue, light, -1), BAD_VALUE, "ASensorEventQueue_setEventRate: usec cannot be negative");
	REJECTS(ASensorEventQueue_hasEvents(NULL), BAD_VALUE, "ASensorEventQueue_hasEvents: queue cannot be NULL");
	REJECTS(ASensorEventQueue_getEvents(NULL, &event, 1), BAD_VALUE, "ASensorEventQueue_getEvents: queue cannot be NULL");
	REJECTS(ASensorEventQueue_getEvents(queue, NULL, 1), BAD_VALUE, "ASensorEventQueue_getEvents: events cannot be NULL");
	REJECTS(ASensorEventQueue_requestAdditionalInfoEvents(NULL, true), BAD_VALUE, "ASensorEventQueue_requestAdditionalInfoEvents: queue cannot be NULL");

	REJECTS(ASensor_getName(NULL), NULL, "ASensor_getName: sensor cannot be NULL");
	REJECTS(ASensor_getVendor(NULL), NULL, "ASensor_getVendor: sensor cannot be NULL");
	REJECTS(ASensor_getType(NULL), ASENSOR_TYPE_INVALID, "ASensor_getType: sensor cannot be NULL");
	REJECTS(isnan(ASensor_getResolution(NULL)) != 0, true, "ASensor_getResolution: sensor cannot be NULL");
	REJECTS(ASensor_getMinDelay(NULL), ASENSOR_DELAY_INVALID, "ASensor_getMinDelay: sensor cannot be NULL");
	REJECTS(ASensor_getFifoMaxEventCount(NULL), ASENSOR_FIFO_COUNT_INVALID, "ASensor_getFifoMaxEventCount: sensor cannot be NULL");
	REJECTS(ASensor_getFifoReservedEventCount(NULL), ASENSOR_FIFO_COUNT_INVALID, "ASensor_getFifoReservedEventCount: sensor cannot be NULL");
	REJECTS(ASensor_getStringType(NULL), NULL, "ASensor_getStringType: sensor cannot be NULL");
	REJECTS(ASensor_getReportingMode(NULL), AREPORTING_MODE_INVALID, "ASensor_getReportingMode: sensor cannot be NULL");
	REJECTS(ASensor_isWakeUpSensor(NULL), false, "ASensor_isWakeUpSensor: sensor cannot be NULL");
	REJECTS(ASensor_isDirectChannelTypeSupported(NULL, 1), false, "ASensor_isDirectChannelTypeSupported: sensor cannot be NULL");
	REJECTS(ASensor_getHighestDirectReportRateLevel(NULL), ASENSOR_DIRECT_RATE_STOP, "ASensor_getHighestDirectReportRateLevel: sensor cannot be NULL");
	REJECTS(ASensor_getHandle(NULL), ASENSOR_INVALID, "ASensor_getHandle: sensor cannot be NULL");

	int before = logs;
	CHECK(ASensorManager_createSharedMemoryDirectChannel(manager, 0, 104) == INVALID_OPERATION);
	CHECK(ASensorManager_createHardwareBufferDirectChannel(manager, buffer, 104) == INVALID_OPERATION);
	CHECK(ASensorManager_configureDirectReport(manager, light, 1, ASENSOR_DIRECT_RATE_FAST) == INVALID_OPERATION);
	CHECK(ASensorManager_configureDirectReport(manager, NULL, 1, ASENSOR_DIRECT_RATE_STOP) == INVALID_OPERATION);
	ASensorManager_destroyDirectChannel(manager, 1);
	CHECK(ASensorEventQueue_requestAdditionalInfoEvents(queue, true) == 0);
	CHECK(ASensorEventQueue_requestAdditionalInfoEvents(queue, false) == 0);
	CHECK(logs == before);
	destroy(queue, &looper);
}

static int taken_by_callback;

static int take_one(int fd, int events, void *data)
{
	ASensorEvent event;
	CHECK(events == ALOOPER_EVENT_INPUT && readable(fd));
	CHECK(ASensorEventQueue_getEvents(*(ASensorEventQueue **)data, &event, 1) == 1);
	CHECK(event.timestamp == taken_by_callback);
	taken_by_callback++;
	return 1;
}

static void test_looper(void)
{
	int before = open_fds();
	ALooper looper = {.references = 1, .fd = -1};
	ASensorEventQueue *queue;
	queue = ASensorManager_createEventQueue(manager, &looper, ALOOPER_POLL_CALLBACK, take_one, &queue);
	CHECK(queue && looper.references == 2 && open_fds() == before + 1);
	CHECK(looper.ident == ALOOPER_POLL_CALLBACK && looper.events == ALOOPER_EVENT_INPUT);
	CHECK(looper.callback == take_one && looper.data == &queue);

	// one event per callback gets them all, and no callback comes for an empty queue
	ASensorEventQueue_enableSensor(queue, sensor_at(LIGHT));
	CHECK(!readable(looper.fd));
	for (int i = 0; i < 100; i++)
		send(LIGHT, i);
	int callbacks = 0;
	for (; readable(looper.fd) && callbacks < 200; callbacks++)
		looper.callback(looper.fd, ALOOPER_EVENT_INPUT, looper.data);
	CHECK(callbacks == 100 && taken_by_callback == 100);
	send(LIGHT, 100);
	CHECK(readable(looper.fd));

	// with an event waiting
	CHECK(ASensorManager_destroyEventQueue(manager, queue) == 0);
	CHECK(looper.references == 1 && looper.fd == -1 && open_fds() == before);
	CHECK(periods[LIGHT] == 0);

	struct rlimit limit, none = {0};
	getrlimit(RLIMIT_NOFILE, &limit);
	none.rlim_max = limit.rlim_max;
	setrlimit(RLIMIT_NOFILE, &none);
	int logged = logs;
	CHECK(!ASensorManager_createEventQueue(manager, &looper, 3, NULL, NULL));
	CHECK(logs == logged + 1 && looper.references == 1 && looper.fd == -1);
	setrlimit(RLIMIT_NOFILE, &limit);
}

static void test_rates(void)
{
	ALooper looper;
	ASensorEventQueue *queue = new_queue(&looper);
	ASensor const *accelerometer = sensor_at(ACCELEROMETER);
	CHECK(ASensorEventQueue_setEventRate(queue, accelerometer, 20000) == BAD_VALUE);
	CHECK(ASensorEventQueue_disableSensor(queue, accelerometer) == BAD_VALUE);
	CHECK(periods[ACCELEROMETER] == 0);
	CHECK(ASensorEventQueue_enableSensor(queue, accelerometer) == 0);
	CHECK(periods[ACCELEROMETER] == 200000);
	CHECK(ASensorEventQueue_setEventRate(queue, accelerometer, 50000) == 0);
	CHECK(periods[ACCELEROMETER] == 50000);
	CHECK(ASensorEventQueue_registerSensor(queue, accelerometer, 20000, INT64_MAX) == 0);
	CHECK(periods[ACCELEROMETER] == 20000);
	CHECK(ASensorEventQueue_registerSensor(queue, accelerometer, 0, 0) == 0);
	CHECK(periods[ACCELEROMETER] == 10000); // the sensor's shortest
	CHECK(ASensorEventQueue_disableSensor(queue, accelerometer) == 0);
	CHECK(periods[ACCELEROMETER] == 0);
	CHECK(ASensorEventQueue_disableSensor(queue, accelerometer) == BAD_VALUE);
	CHECK(ASensorEventQueue_setEventRate(queue, accelerometer, 20000) == BAD_VALUE);
	CHECK(periods[ACCELEROMETER] == 0);
	destroy(queue, &looper);
}

static void test_event(void)
{
	ALooper looper;
	ASensorEventQueue *queue = new_queue(&looper);
	float values[SENSOR_SERVICE_VALUES];
	for (int i = 0; i < SENSOR_SERVICE_VALUES; i++)
		values[i] = i + 1.5f;
	int n = n_devices;
	for (int i = 0; i < n; i++) {
		ASensor const *sensor = sensor_at(i);
		if (!sensor)
			continue;
		CHECK(ASensorEventQueue_enableSensor(queue, sensor) == 0);
		atl_upcall_sensor_event(i, INT64_MAX - i, ASENSOR_STATUS_NO_CONTACT, values, SENSOR_SERVICE_VALUES);
		ASensorEvent event, expected = {
			.version = 104, .sensor = i, .type = devices[i].type, .timestamp = INT64_MAX - i,
		};
		memcpy(expected.data, values, sizeof(values));
		switch (devices[i].type) {
			case 1: case 2: case 3: case 4: case 9: case 10:
				expected.vector.status = ASENSOR_STATUS_NO_CONTACT;
				break;
			case 21:
				expected.heart_rate.status = ASENSOR_STATUS_NO_CONTACT;
		}
		memset(&event, 0xff, sizeof(event));
		CHECK(ASensorEventQueue_getEvents(queue, &event, 1) == 1);
		if (memcmp(&event, &expected, sizeof(event))) {
			printf("the event of type %d\n", devices[i].type);
			failed = 1;
		}
		ASensorEventQueue_disableSensor(queue, sensor);
	}
	destroy(queue, &looper);
}

static void test_take(void)
{
	ALooper looper, other_looper;
	ASensorEventQueue *queue = new_queue(&looper), *other = new_queue(&other_looper);
	static ASensorEvent events[SENSOR_SERVICE_EVENTS + 100];
	ASensorEventQueue_enableSensor(queue, sensor_at(LIGHT));
	ASensorEventQueue_enableSensor(queue, sensor_at(ACCELEROMETER));
	CHECK(waits(queue, &looper, false));
	CHECK(ASensorEventQueue_getEvents(queue, events, 8) == 0);

	for (int i = 0; i < 10; i++)
		send(i % 2 ? LIGHT : ACCELEROMETER, i);
	CHECK(ASensorEventQueue_getEvents(queue, events, 0) == 0);
	CHECK(waits(queue, &looper, true));
	events[4].version = 7;
	CHECK(ASensorEventQueue_getEvents(queue, events, 4) == 4 && events[4].version == 7);
	CHECK(waits(queue, &looper, true));
	send(LIGHT, 10);
	CHECK(ASensorEventQueue_getEvents(queue, &events[4], 7) == 7); // exactly the rest
	CHECK(waits(queue, &looper, false));
	for (int i = 0; i < 11; i++)
		CHECK(events[i].timestamp == i && events[i].sensor == (i % 2 || i == 10 ? LIGHT : ACCELEROMETER));
	CHECK(ASensorEventQueue_getEvents(queue, events, 8) == 0);
	CHECK(waits(queue, &looper, false) && waits(other, &other_looper, false));

	// more than the service keeps: the newest, one at a time, then at once
	for (int i = 0; i < SENSOR_SERVICE_EVENTS + 10; i++)
		send(LIGHT, i);
	int n = 0;
	while (n < SENSOR_SERVICE_EVENTS && waits(queue, &looper, true) &&
	       ASensorEventQueue_getEvents(queue, events, 1) == 1 && events[0].timestamp == n + 10)
		n++;
	CHECK(n == SENSOR_SERVICE_EVENTS && waits(queue, &looper, false));
	for (int i = 0; i < SENSOR_SERVICE_EVENTS + 10; i++)
		send(LIGHT, i);
	CHECK(ASensorEventQueue_getEvents(queue, events, SENSOR_SERVICE_EVENTS + 100) == SENSOR_SERVICE_EVENTS);
	CHECK(events[0].timestamp == 10 && waits(queue, &looper, false));
	destroy(queue, &looper);
	destroy(other, &other_looper);
}

static void test_disable(void)
{
	ALooper looper;
	ASensorEventQueue *queue = new_queue(&looper);
	ASensor const *light = sensor_at(LIGHT), *accelerometer = sensor_at(ACCELEROMETER);
	ASensorEvent events[8];
	// read: how many events the app took before the disable
	for (int read = 0; read < 3; read++) {
		ASensorEventQueue_enableSensor(queue, light);
		for (int i = 0; i < 3; i++)
			send(LIGHT, i);
		CHECK(ASensorEventQueue_getEvents(queue, events, read) == read);
		CHECK(waits(queue, &looper, true));
		CHECK(ASensorEventQueue_disableSensor(queue, light) == 0);
		CHECK(waits(queue, &looper, false));
		CHECK(ASensorEventQueue_getEvents(queue, events, 8) == 0);
		send(LIGHT, 3);
		CHECK(waits(queue, &looper, false));

		// a new event signals again
		ASensorEventQueue_enableSensor(queue, light);
		send(LIGHT, 4);
		CHECK(waits(queue, &looper, true));
		CHECK(ASensorEventQueue_getEvents(queue, events, 8) == 1 && events[0].timestamp == 4);

		// another sensor's events stay
		ASensorEventQueue_enableSensor(queue, accelerometer);
		for (int i = 0; i < 6; i++)
			send(i % 2 ? ACCELEROMETER : LIGHT, i);
		CHECK(ASensorEventQueue_getEvents(queue, events, read) == read);
		CHECK(ASensorEventQueue_disableSensor(queue, light) == 0);
		CHECK(waits(queue, &looper, true));
		CHECK(ASensorEventQueue_getEvents(queue, events, 8) == 3 - read / 2);
		CHECK(events[0].timestamp == (read < 2 ? 1 : 3) && events[0].sensor == ACCELEROMETER);
		CHECK(waits(queue, &looper, false));
		ASensorEventQueue_disableSensor(queue, accelerometer);
	}
	destroy(queue, &looper);
}

static void test_one_shot(void)
{
	ALooper looper;
	ASensorEventQueue *queue = new_queue(&looper);
	ASensor const *light = sensor_at(LIGHT), *motion = sensor_at(MOTION);
	ASensorEvent events[8];
	ASensorEventQueue_enableSensor(queue, light);
	for (int round = 0; round < 2; round++) {
		CHECK(ASensorEventQueue_enableSensor(queue, motion) == 0);
		CHECK(periods[MOTION] == 200000);
		send(LIGHT, 0);
		send(MOTION, 1);
		send(MOTION, 2); // before the first was taken
		send(LIGHT, 3);
		CHECK(ASensorEventQueue_getEvents(queue, events, 1) == 1 && events[0].sensor == LIGHT);
		CHECK(ASensorEventQueue_setEventRate(queue, motion, 100000) == 0); // not taken yet
		CHECK(ASensorEventQueue_getEvents(queue, events, 8) == 2);
		CHECK(events[0].timestamp == 1 && events[1].timestamp == 3);
		CHECK(periods[MOTION] == 0);
		CHECK(ASensorEventQueue_setEventRate(queue, motion, 100000) == BAD_VALUE);
		CHECK(ASensorEventQueue_disableSensor(queue, motion) == BAD_VALUE);
		CHECK(waits(queue, &looper, false));
	}
	// its second event was all that waited
	ASensorEventQueue_enableSensor(queue, motion);
	send(MOTION, 1);
	send(MOTION, 2);
	CHECK(ASensorEventQueue_getEvents(queue, events, 1) == 1 && waits(queue, &looper, false));
	destroy(queue, &looper);
}

static void test_app_end(void)
{
	ASensorEvent events[8];
	ASensor const *light = sensor_at(LIGHT);
	// read: how many events the app took before the end
	for (int read = 0; read < 3; read++) {
		struct atl_app *app = &apps[n_apps++], *other_app = &apps[n_apps++];
		int before = open_fds();
		ALooper looper, other_looper;
		current_app = app;
		ASensorEventQueue *queue = new_queue(&looper);
		current_app = other_app;
		ASensorEventQueue *other = new_queue(&other_looper);
		ASensorEventQueue_enableSensor(queue, light);
		ASensorEventQueue_enableSensor(other, light);
		for (int i = 0; i < 3; i++)
			send(LIGHT, i);
		CHECK(ASensorEventQueue_getEvents(queue, events, read) == read);

		end_app(app, sensor_service_app_end);
		CHECK(waits(queue, &looper, false) && waits(other, &other_looper, true));
		CHECK(ASensorEventQueue_getEvents(queue, events, 8) == 0);
		send(LIGHT, 3);
		CHECK(waits(queue, &looper, false));
		CHECK(ASensorEventQueue_enableSensor(queue, light) == BAD_VALUE);
		CHECK(ASensorEventQueue_registerSensor(queue, light, 20000, 0) == BAD_VALUE);
		CHECK(ASensorEventQueue_setEventRate(queue, light, 20000) == BAD_VALUE);
		CHECK(ASensorEventQueue_disableSensor(queue, light) == BAD_VALUE);
		destroy(queue, &looper);
		CHECK(ASensorEventQueue_getEvents(other, events, 8) == 4);
		destroy(other, &other_looper);

		current_app = app; // it has ended
		queue = new_queue(&looper);
		CHECK(queue && ASensorEventQueue_enableSensor(queue, light) == BAD_VALUE);
		CHECK(waits(queue, &looper, false));
		destroy(queue, &looper);
		CHECK(open_fds() == before);
		current_app = NULL;
	}
}

#define FED 50000
static atomic_int sent, taken;
static atomic_bool stop;

static void *feed(void *unused)
{
	for (int i = 0; i < FED; i++) {
		while (i - taken >= SENSOR_SERVICE_EVENTS / 2)
			sched_yield();
		// at about the reader's speed: events come at every moment of a read that empties the queue
		for (volatile int wait = i % 1000; wait; wait--)
			;
		send(i % 2 ? LIGHT : ACCELEROMETER, i);
		sent = i + 1;
	}
	return NULL;
}

static void test_feeder(void)
{
	ALooper looper;
	ASensorEventQueue *queue = new_queue(&looper);
	ASensorEventQueue_enableSensor(queue, sensor_at(LIGHT));
	ASensorEventQueue_enableSensor(queue, sensor_at(ACCELEROMETER));
	pthread_t thread;
	pthread_create(&thread, NULL, feed, NULL);
	ASensorEvent events[5];
	int next = 0;
	while (next < FED) {
		bool left = sent > next; // read before the descriptor: such an event has signalled by now
		if (!readable(looper.fd)) {
			if (left) {
				printf("no signal after %d events\n", next);
				exit(1);
			}
			sched_yield();
			continue;
		}
		int n = ASensorEventQueue_getEvents(queue, events, 1 + next % 5);
		if (n < 1) {
			printf("readable without an event after %d events\n", next);
			exit(1);
		}
		for (int i = 0; i < n; i++)
			CHECK(events[i].timestamp == next + i);
		next += n;
		taken = next;
	}
	pthread_join(thread, NULL);
	CHECK(next == FED && waits(queue, &looper, false));
	destroy(queue, &looper);
}

static void *feed_until_stop(void *unused)
{
	for (unsigned i = 0; !stop; i++)
		send(i % 2 ? LIGHT : ACCELEROMETER, i);
	return NULL;
}

static void test_feeder_disable(void)
{
	ALooper looper;
	ASensorEventQueue *queue = new_queue(&looper);
	ASensor const *light = sensor_at(LIGHT);
	ASensorEvent events[3];
	ASensorEventQueue_enableSensor(queue, sensor_at(ACCELEROMETER));
	pthread_t thread;
	pthread_create(&thread, NULL, feed_until_stop, NULL);
	for (int i = 0; i < 5000; i++) {
		ASensorEventQueue_enableSensor(queue, light);
		if (ASensorEventQueue_hasEvents(queue))
			CHECK(ASensorEventQueue_getEvents(queue, events, 1) == 1);
		ASensorEventQueue_disableSensor(queue, light);
		bool waited = ASensorEventQueue_hasEvents(queue);
		int n = ASensorEventQueue_getEvents(queue, events, 1 + i % 3);
		CHECK(n || !waited);
		for (int j = 0; j < n; j++)
			CHECK(events[j].sensor == ACCELEROMETER);
	}
	stop = true;
	pthread_join(thread, NULL);
	while (ASensorEventQueue_hasEvents(queue))
		CHECK(ASensorEventQueue_getEvents(queue, events, 1) == 1);
	CHECK(ASensorEventQueue_getEvents(queue, events, 1) == 0);
	destroy(queue, &looper);
}

static pthread_barrier_t barrier;
static atomic_bool ended;

static void *end_on_thread(void *app)
{
	pthread_barrier_wait(&barrier);
	end_app(app, sensor_service_app_end);
	ended = true;
	return NULL;
}

// the end comes while the queue is read, or destroyed
static void test_ending(void)
{
	pthread_t feeder, ender;
	ASensorEvent event;
	stop = false;
	pthread_create(&feeder, NULL, feed_until_stop, NULL);
	pthread_barrier_init(&barrier, NULL, 2);
	for (int i = 0; i < 2 * ENDS; i++) {
		bool read = i % 2;
		ALooper looper;
		current_app = &apps[n_apps++];
		ASensorEventQueue *queue = new_queue(&looper);
		ASensorEventQueue_enableSensor(queue, sensor_at(LIGHT));
		while (!ASensorEventQueue_hasEvents(queue))
			sched_yield();
		ended = false;
		pthread_create(&ender, NULL, end_on_thread, current_app);
		pthread_barrier_wait(&barrier);
		while (read && !ended)
			ASensorEventQueue_getEvents(queue, &event, 1);
		if (read) {
			pthread_join(ender, NULL);
			CHECK(waits(queue, &looper, false));
			CHECK(ASensorEventQueue_getEvents(queue, &event, 1) == 0);
		}
		destroy(queue, &looper);
		if (!read)
			pthread_join(ender, NULL);
	}
	current_app = NULL;
	stop = true;
	pthread_join(feeder, NULL);
	pthread_barrier_destroy(&barrier);
}

static void *list_sensors(void *unused)
{
	ASensorList list;
	int n = 0;
	while (!stop) {
		int now = ASensorManager_getSensorList(manager, &list);
		CHECK(now >= n && ASensor_getHandle(list[now - 1]) >= now - 1);
		n = now;
	}
	return NULL;
}

static void test_list_threads(void)
{
	pthread_t threads[2];
	stop = false;
	for (int i = 0; i < 2; i++)
		pthread_create(&threads[i], NULL, list_sensors, NULL);
	for (int i = 0; i < 20; i++) {
		int index = add_device(ASENSOR_TYPE_LIGHT);
		CHECK(sensor_at(index));
	}
	stop = true;
	for (int i = 0; i < 2; i++)
		pthread_join(threads[i], NULL);
}

int main(void)
{
	test_list();
	test_types();
	test_arguments();
	test_looper();
	test_rates();
	test_event();
	test_take();
	test_disable();
	test_one_shot();
	test_app_end();
	test_feeder();
	test_feeder_disable();
	test_ending();
	test_list_threads();
	return failed;
}

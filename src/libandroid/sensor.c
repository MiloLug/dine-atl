/*
 * Copyright (C) 2009 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * From native/android/sensor.cpp and, of frameworks/native's libs/sensor/ (Copyright (C) 2010 The
 * Android Open Source Project), Sensor.cpp, SensorManager.cpp, SensorEventQueue.cpp and BitTube.cpp
 * at android-security-10.0.0_r75, ported to C for dine-atl.
 */

#include <errno.h>
#include <poll.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>
#include <sys/eventfd.h>
#include <unistd.h>

#include <android/sensor.h>

#include "src/api-impl-jni/util.h"
#include "src/shared/app.h"
#include "src/shared/device_hooks.h"
#include "src/shared/sensor_service.h"

#define LOG_TAG "sensor"
#define ERROR_INVALID_PARAMETER(message) android_log_printf(ANDROID_LOG_ERROR, LOG_TAG, "%s: " message, __func__)

// frequently used check
#define RETURN_IF_NULL(argument, retval) do { \
		if (!(argument)) { \
			ERROR_INVALID_PARAMETER(#argument " cannot be NULL"); \
			return retval; \
		} \
	} while (0)

// AOSP's status_t
enum {
	BAD_VALUE = -EINVAL,
	INVALID_OPERATION = -ENOSYS,
};

// the Sensor.TYPE_* that <android/sensor.h> leaves out
enum {
	SENSOR_TYPE_ORIENTATION = 3,
	SENSOR_TYPE_TEMPERATURE = 7,
	SENSOR_TYPE_TILT_DETECTOR = 22,
	SENSOR_TYPE_WAKE_GESTURE = 23,
	SENSOR_TYPE_GLANCE_GESTURE = 24,
	SENSOR_TYPE_PICK_UP_GESTURE = 25,
	SENSOR_TYPE_WRIST_TILT_GESTURE = 26,
};

#define SENSOR_DELAY_NORMAL 200000 // µs

struct ASensorManager {
	char unused;
};

// an ASensor is the struct device_sensor in atl_device_sensors_list's array
static const struct device_sensor *device_of(ASensor const *sensor)
{
	return (const struct device_sensor *)sensor;
}

struct sensor_list {
	struct sensor_list *previous; // an app may still have it
	int n_devices;                // atl_device_sensors_list's count when it was made
	int count;
	ASensorRef sensors[];
};
static pthread_mutex_t lists_lock = PTHREAD_MUTEX_INITIALIZER;
static struct sensor_list *lists; // the newest

// the sensors an app may know of
static const struct sensor_list *list_sensors(void)
{
	const struct device_sensor *devices;
	pthread_mutex_lock(&lists_lock);
	int n = atl_device_sensors_list(&devices);
	if (!lists || lists->n_devices != n) {
		struct sensor_list *list = malloc(sizeof(*list) + n * sizeof(list->sensors[0]));
		if (!list)
			abort();
		*list = (struct sensor_list){.previous = lists, .n_devices = n};
		for (int i = 0; i < n; i++) {
			if (!*sensor_service_permission(&devices[i]))
				list->sensors[list->count++] = (ASensor const *)&devices[i];
		}
		lists = list;
	}
	const struct sensor_list *list = lists;
	pthread_mutex_unlock(&lists_lock);
	return list;
}

static ASensor const *first_of_type(int type)
{
	const struct sensor_list *list = list_sensors();
	for (int i = 0; i < list->count; i++) {
		if (device_of(list->sensors[i])->type == type)
			return list->sensors[i];
	}
	return NULL;
}

ASensorManager *ASensorManager_getInstance(void)
{
	return ASensorManager_getInstanceForPackage(NULL);
}

ASensorManager *ASensorManager_getInstanceForPackage(const char *packageName)
{
	static ASensorManager instance;
	return &instance;
}

int ASensorManager_getSensorList(ASensorManager *manager, ASensorList *list)
{
	RETURN_IF_NULL(manager, BAD_VALUE);
	const struct sensor_list *sensors = list_sensors();
	if (list)
		*list = sensors->sensors;
	return sensors->count;
}

ASensor const *ASensorManager_getDefaultSensor(ASensorManager *manager, int type)
{
	RETURN_IF_NULL(manager, NULL);
	switch (type) {
		// AOSP answers only a wake-up sensor of these types, and no sensor is one
		case ASENSOR_TYPE_PROXIMITY:
		case ASENSOR_TYPE_SIGNIFICANT_MOTION:
		case SENSOR_TYPE_TILT_DETECTOR:
		case SENSOR_TYPE_WAKE_GESTURE:
		case SENSOR_TYPE_GLANCE_GESTURE:
		case SENSOR_TYPE_PICK_UP_GESTURE:
		case SENSOR_TYPE_WRIST_TILT_GESTURE:
		case ASENSOR_TYPE_LOW_LATENCY_OFFBODY_DETECT:
			return NULL;
		default:
			return first_of_type(type);
	}
}

ASensor const *ASensorManager_getDefaultSensorEx(ASensorManager *manager, int type, bool wakeUp)
{
	RETURN_IF_NULL(manager, NULL);
	return wakeUp ? NULL : first_of_type(type);
}

struct ASensorEventQueue {
	struct sensor_queue *events;
	ALooper *looper;
	int fd;                 // an eventfd
	atomic_int references;  // the app's, until the destroy, and the service's, until the release
	atomic_bool app_ended;
	/* The oldest event, taken from the service before the app asks for it: only a take tells whether
	 * events are left. */
	struct sensor_queue_event next;
	bool has_next;
};

static void on_event(void *owner)
{
	ASensorEventQueue *queue = owner;
	eventfd_write(queue->fd, 1);
}

static void drain(ASensorEventQueue *queue)
{
	eventfd_t value;
	eventfd_read(queue->fd, &value);
}

static void unreference(ASensorEventQueue *queue)
{
	if (atomic_fetch_sub(&queue->references, 1) == 1) {
		close(queue->fd);
		free(queue);
	}
}

// at the app's end on the ending thread, maybe after the queue's destroy
static void on_release(void *owner)
{
	ASensorEventQueue *queue = owner;
	queue->app_ended = true;
	drain(queue);
	unreference(queue);
}

static bool peek(ASensorEventQueue *queue)
{
	if (!queue->has_next)
		queue->has_next = sensor_service_take(queue->events, &queue->next, 1) == 1;
	return queue->has_next && !queue->app_ended;
}

/* After events went: makes the descriptor readable when one is left, else not. The drain comes
 * before the take, which finds the event of a signal drained; a later signal stays. The app may end
 * between the peek and the write, its own drain already done: hence the last check. */
static void update_fd(ASensorEventQueue *queue)
{
	drain(queue);
	if (peek(queue))
		on_event(queue);
	if (queue->app_ended)
		drain(queue);
}

ASensorEventQueue *ASensorManager_createEventQueue(ASensorManager *manager, ALooper *looper, int ident,
                                                   ALooper_callbackFunc callback, void *data)
{
	RETURN_IF_NULL(manager, NULL);
	RETURN_IF_NULL(looper, NULL);

	int fd = eventfd(0, EFD_NONBLOCK | EFD_CLOEXEC);
	if (fd < 0) {
		android_log_printf(ANDROID_LOG_ERROR, LOG_TAG, "%s: eventfd failed (%s)", __func__, strerror(errno));
		return NULL;
	}
	ASensorEventQueue *queue = calloc(1, sizeof(*queue));
	if (!queue)
		abort();
	queue->looper = looper;
	queue->fd = fd;
	queue->references = 2;
	queue->events = sensor_service_queue_new(atl_app_current(), on_event, on_release, queue);
	ALooper_acquire(looper);
	ALooper_addFd(looper, fd, ident, ALOOPER_EVENT_INPUT, callback, data);
	return queue;
}

int ASensorManager_destroyEventQueue(ASensorManager *manager, ASensorEventQueue *queue)
{
	RETURN_IF_NULL(manager, BAD_VALUE);
	RETURN_IF_NULL(queue, BAD_VALUE);

	ALooper_removeFd(queue->looper, queue->fd);
	ALooper_release(queue->looper);
	sensor_service_queue_free(queue->events);
	unreference(queue);
	return 0;
}

int ASensorManager_createSharedMemoryDirectChannel(ASensorManager *manager, int fd, size_t size)
{
	RETURN_IF_NULL(manager, BAD_VALUE);

	if (fd < 0) {
		ERROR_INVALID_PARAMETER("fd is invalid.");
		return BAD_VALUE;
	}

	if (size < sizeof(ASensorEvent)) {
		ERROR_INVALID_PARAMETER("size has to be greater or equal to sizeof(ASensorEvent).");
		return BAD_VALUE;
	}

	return INVALID_OPERATION;
}

int ASensorManager_createHardwareBufferDirectChannel(ASensorManager *manager, AHardwareBuffer const *buffer,
                                                     size_t size)
{
	RETURN_IF_NULL(manager, BAD_VALUE);
	RETURN_IF_NULL(buffer, BAD_VALUE);

	if (size < sizeof(ASensorEvent)) {
		ERROR_INVALID_PARAMETER("size has to be greater or equal to sizeof(ASensorEvent).");
		return BAD_VALUE;
	}

	return INVALID_OPERATION;
}

void ASensorManager_destroyDirectChannel(ASensorManager *manager, int channelId)
{
	RETURN_IF_NULL(manager, );
}

int ASensorManager_configureDirectReport(ASensorManager *manager, ASensor const *sensor, int channelId, int rate)
{
	RETURN_IF_NULL(manager, BAD_VALUE);

	if (!sensor && rate != ASENSOR_DIRECT_RATE_STOP) {
		ERROR_INVALID_PARAMETER("sensor cannot be null when rate is not ASENSOR_DIRECT_RATE_STOP");
		return BAD_VALUE;
	}

	return INVALID_OPERATION;
}

static int enable(ASensorEventQueue *queue, ASensor const *sensor, int period_us)
{
	return sensor_service_enable(queue->events, ASensor_getHandle(sensor), period_us, false) ? BAD_VALUE : 0;
}

int ASensorEventQueue_registerSensor(ASensorEventQueue *queue, ASensor const *sensor, int32_t samplingPeriodUs,
                                     int64_t maxBatchReportLatencyUs)
{
	RETURN_IF_NULL(queue, BAD_VALUE);
	RETURN_IF_NULL(sensor, BAD_VALUE);
	if (samplingPeriodUs < 0 || maxBatchReportLatencyUs < 0) {
		ERROR_INVALID_PARAMETER("samplingPeriodUs and maxBatchReportLatencyUs cannot be negative");
		return BAD_VALUE;
	}

	return enable(queue, sensor, samplingPeriodUs);
}

int ASensorEventQueue_enableSensor(ASensorEventQueue *queue, ASensor const *sensor)
{
	RETURN_IF_NULL(queue, BAD_VALUE);
	RETURN_IF_NULL(sensor, BAD_VALUE);

	return enable(queue, sensor, SENSOR_DELAY_NORMAL);
}

int ASensorEventQueue_disableSensor(ASensorEventQueue *queue, ASensor const *sensor)
{
	RETURN_IF_NULL(queue, BAD_VALUE);
	RETURN_IF_NULL(sensor, BAD_VALUE);

	int handle = ASensor_getHandle(sensor);
	if (sensor_service_disable(queue->events, handle))
		return BAD_VALUE;
	if (queue->next.index == handle)
		queue->has_next = false;
	update_fd(queue);
	return 0;
}

int ASensorEventQueue_setEventRate(ASensorEventQueue *queue, ASensor const *sensor, int32_t usec)
{
	RETURN_IF_NULL(queue, BAD_VALUE);
	RETURN_IF_NULL(sensor, BAD_VALUE);

	if (usec < 0) {
		ERROR_INVALID_PARAMETER("usec cannot be negative");
		return BAD_VALUE;
	}

	// a sensor that isn't enabled fails here, where nothing else changes; the enable would enable it
	if (sensor_service_withhold(queue->events, ASensor_getHandle(sensor), false))
		return BAD_VALUE;
	return enable(queue, sensor, usec);
}

int ASensorEventQueue_hasEvents(ASensorEventQueue *queue)
{
	RETURN_IF_NULL(queue, BAD_VALUE);

	struct pollfd pfd = {.fd = queue->fd, .events = POLLIN};
	int nfd = poll(&pfd, 1, 0);
	return nfd < 0 ? -errno : nfd; // AOSP's answers -1 for an empty queue, not the documented 0
}

ssize_t ASensorEventQueue_getEvents(ASensorEventQueue *queue, ASensorEvent *events, size_t count)
{
	RETURN_IF_NULL(queue, BAD_VALUE);
	RETURN_IF_NULL(events, BAD_VALUE);

	const struct device_sensor *devices;
	atl_device_sensors_list(&devices);
	size_t n = 0;
	while (n < count && peek(queue)) {
		const struct sensor_queue_event *next = &queue->next;
		const struct device_sensor *device = &devices[next->index];
		ASensorEvent *event = &events[n++];
		*event = (ASensorEvent){
			.version = sizeof(*event),
			.sensor = next->index,
			.type = device->type,
			.timestamp = next->timestamp_ns,
		};
		memcpy(event->data, next->values, sizeof(event->data));
		switch (device->type) {
			case ASENSOR_TYPE_ACCELEROMETER:
			case ASENSOR_TYPE_MAGNETIC_FIELD:
			case SENSOR_TYPE_ORIENTATION:
			case ASENSOR_TYPE_GYROSCOPE:
			case ASENSOR_TYPE_GRAVITY:
			case ASENSOR_TYPE_LINEAR_ACCELERATION:
				event->vector.status = next->accuracy;
				break;
			case ASENSOR_TYPE_HEART_RATE:
				event->heart_rate.status = next->accuracy;
				break;
		}
		queue->has_next = false;
		if (sensor_service_reporting_mode(device) == SENSOR_ONE_SHOT)
			sensor_service_disable(queue->events, next->index);
	}
	update_fd(queue);
	return n;
}

int ASensorEventQueue_requestAdditionalInfoEvents(ASensorEventQueue *queue, bool enable)
{
	RETURN_IF_NULL(queue, BAD_VALUE);
	return 0;
}

const char *ASensor_getName(ASensor const *sensor)
{
	RETURN_IF_NULL(sensor, NULL);
	return device_of(sensor)->name;
}

const char *ASensor_getVendor(ASensor const *sensor)
{
	RETURN_IF_NULL(sensor, NULL);
	return device_of(sensor)->vendor;
}

int ASensor_getType(ASensor const *sensor)
{
	RETURN_IF_NULL(sensor, ASENSOR_TYPE_INVALID);
	return device_of(sensor)->type;
}

float ASensor_getResolution(ASensor const *sensor)
{
	RETURN_IF_NULL(sensor, ASENSOR_RESOLUTION_INVALID);
	return device_of(sensor)->resolution;
}

int ASensor_getMinDelay(ASensor const *sensor)
{
	RETURN_IF_NULL(sensor, ASENSOR_DELAY_INVALID);
	return device_of(sensor)->min_delay_us;
}

int ASensor_getFifoMaxEventCount(ASensor const *sensor)
{
	RETURN_IF_NULL(sensor, ASENSOR_FIFO_COUNT_INVALID);
	return 0;
}

int ASensor_getFifoReservedEventCount(ASensor const *sensor)
{
	RETURN_IF_NULL(sensor, ASENSOR_FIFO_COUNT_INVALID);
	return 0;
}

const char *ASensor_getStringType(ASensor const *sensor)
{
	static const char *const names[] = {
		[ASENSOR_TYPE_ACCELEROMETER] = "android.sensor.accelerometer",
		[ASENSOR_TYPE_MAGNETIC_FIELD] = "android.sensor.magnetic_field",
		[SENSOR_TYPE_ORIENTATION] = "android.sensor.orientation",
		[ASENSOR_TYPE_GYROSCOPE] = "android.sensor.gyroscope",
		[ASENSOR_TYPE_LIGHT] = "android.sensor.light",
		[ASENSOR_TYPE_PRESSURE] = "android.sensor.pressure",
		[SENSOR_TYPE_TEMPERATURE] = "android.sensor.temperature",
		[ASENSOR_TYPE_PROXIMITY] = "android.sensor.proximity",
		[ASENSOR_TYPE_GRAVITY] = "android.sensor.gravity",
		[ASENSOR_TYPE_LINEAR_ACCELERATION] = "android.sensor.linear_acceleration",
		[ASENSOR_TYPE_ROTATION_VECTOR] = "android.sensor.rotation_vector",
		[ASENSOR_TYPE_RELATIVE_HUMIDITY] = "android.sensor.relative_humidity",
		[ASENSOR_TYPE_AMBIENT_TEMPERATURE] = "android.sensor.ambient_temperature",
		[ASENSOR_TYPE_MAGNETIC_FIELD_UNCALIBRATED] = "android.sensor.magnetic_field_uncalibrated",
		[ASENSOR_TYPE_GAME_ROTATION_VECTOR] = "android.sensor.game_rotation_vector",
		[ASENSOR_TYPE_GYROSCOPE_UNCALIBRATED] = "android.sensor.gyroscope_uncalibrated",
		[ASENSOR_TYPE_SIGNIFICANT_MOTION] = "android.sensor.significant_motion",
		[ASENSOR_TYPE_STEP_DETECTOR] = "android.sensor.step_detector",
		[ASENSOR_TYPE_STEP_COUNTER] = "android.sensor.step_counter",
		[ASENSOR_TYPE_GEOMAGNETIC_ROTATION_VECTOR] = "android.sensor.geomagnetic_rotation_vector",
		[ASENSOR_TYPE_HEART_RATE] = "android.sensor.heart_rate",
		[SENSOR_TYPE_TILT_DETECTOR] = "android.sensor.tilt_detector",
		[SENSOR_TYPE_WAKE_GESTURE] = "android.sensor.wake_gesture",
		[SENSOR_TYPE_GLANCE_GESTURE] = "android.sensor.glance_gesture",
		[SENSOR_TYPE_PICK_UP_GESTURE] = "android.sensor.pick_up_gesture",
		[SENSOR_TYPE_WRIST_TILT_GESTURE] = "android.sensor.wrist_tilt_gesture",
		[ASENSOR_TYPE_POSE_6DOF] = "android.sensor.pose_6dof",
		[ASENSOR_TYPE_STATIONARY_DETECT] = "android.sensor.stationary_detect",
		[ASENSOR_TYPE_MOTION_DETECT] = "android.sensor.motion_detect",
		[ASENSOR_TYPE_HEART_BEAT] = "android.sensor.heart_beat",
		[ASENSOR_TYPE_DYNAMIC_SENSOR_META] = "android.sensor.dynamic_sensor_meta",
		[ASENSOR_TYPE_LOW_LATENCY_OFFBODY_DETECT] = "android.sensor.low_latency_offbody_detect",
		[ASENSOR_TYPE_ACCELEROMETER_UNCALIBRATED] = "android.sensor.accelerometer_uncalibrated",
	};
	RETURN_IF_NULL(sensor, NULL);
	int type = device_of(sensor)->type;
	if (type < 0 || type >= (int)(sizeof(names) / sizeof(names[0])) || !names[type])
		return "";
	return names[type];
}

int ASensor_getReportingMode(ASensor const *sensor)
{
	RETURN_IF_NULL(sensor, AREPORTING_MODE_INVALID);
	return sensor_service_reporting_mode(device_of(sensor));
}

bool ASensor_isWakeUpSensor(ASensor const *sensor)
{
	RETURN_IF_NULL(sensor, false);
	return false;
}

bool ASensor_isDirectChannelTypeSupported(ASensor const *sensor, int channelType)
{
	RETURN_IF_NULL(sensor, false);
	return false;
}

int ASensor_getHighestDirectReportRateLevel(ASensor const *sensor)
{
	RETURN_IF_NULL(sensor, ASENSOR_DIRECT_RATE_STOP);
	return ASENSOR_DIRECT_RATE_STOP;
}

int ASensor_getHandle(ASensor const *sensor)
{
	RETURN_IF_NULL(sensor, ASENSOR_INVALID);
	const struct device_sensor *devices;
	atl_device_sensors_list(&devices);
	return device_of(sensor) - devices;
}

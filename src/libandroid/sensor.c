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
 * From native/android/sensor.cpp at android-17.0.0_r2, modified.
 */
#include <errno.h>
#include <poll.h>
#include <pthread.h>
#include <stdlib.h>
#include <sys/eventfd.h>
#include <unistd.h>

#define __DEPRECATED_IN(api) // ASensorManager_getInstance is defined here
#include <android/sensor.h>

#include "src/api-impl-jni/util.h"
#include "src/shared/app.h"
#include "src/shared/device_hooks.h"
#include "src/shared/sensor_service.h"

#define BAD_VALUE (-EINVAL)
#define INVALID_OPERATION (-ENOSYS)

#define NORMAL_PERIOD_US 200000 // SENSOR_DELAY_NORMAL's

#define ERROR_INVALID_PARAMETER(message) android_log_printf(ANDROID_LOG_ERROR, "sensor", "%s: " message, __func__)
#define RETURN_IF_NULL(argument, retval) do { \
		if (!argument) { \
			ERROR_INVALID_PARAMETER(#argument " cannot be NULL"); \
			return retval; \
		} \
	} while (0)

struct ASensor {
	int handle; // its index in the device's list
	const struct device_sensor *device;
};

// never freed: apps keep the lists and the sensors
struct ASensorManager {
	pthread_mutex_t lock;
	ASensorRef *list;
	int n_listed, n_seen;
};

static ASensorManager the_manager = {.lock = PTHREAD_MUTEX_INITIALIZER};

struct ASensorEventQueue {
	struct sensor_queue *service_queue;
	ALooper *looper;

	// a leaf: the service calls signal_queue and release_queue, so nobody calls the service with it held
	pthread_mutex_t lock;
	int fd;         // an eventfd; -1 once destroyed
	int references; // the app's and the service's
	bool ended;
	bool has_next;
	struct sensor_queue_event next; // taken from the service to see whether more waits
};

ASensorManager *ASensorManager_getInstance(void)
{
	return ASensorManager_getInstanceForPackage(NULL);
}

ASensorManager *ASensorManager_getInstanceForPackage(const char *packageName)
{
	return &the_manager;
}

static int get_list(ASensorManager *manager, ASensorList *list)
{
	const struct device_sensor *sensors;
	pthread_mutex_lock(&manager->lock);
	int n = atl_device_sensors_list(&sensors);
	if (n > manager->n_seen) {
		ASensorRef *grown = malloc(n * sizeof(*grown));
		if (!grown)
			abort();
		for (int i = 0; i < manager->n_listed; i++)
			grown[i] = manager->list[i];
		for (int i = manager->n_seen; i < n; i++) {
			if (*sensor_service_permission(&sensors[i]))
				continue;
			struct ASensor *sensor = malloc(sizeof(*sensor));
			if (!sensor)
				abort();
			*sensor = (struct ASensor){i, &sensors[i]};
			grown[manager->n_listed++] = sensor;
		}
		manager->list = grown;
		manager->n_seen = n;
	}
	*list = manager->list;
	int n_listed = manager->n_listed;
	pthread_mutex_unlock(&manager->lock);
	return n_listed;
}

int ASensorManager_getSensorList(ASensorManager *manager, ASensorList *list)
{
	RETURN_IF_NULL(manager, BAD_VALUE);
	ASensorList ignored;
	return get_list(manager, list ? list : &ignored);
}

ssize_t ASensorManager_getDynamicSensorList(ASensorManager *manager, ASensorList *list)
{
	RETURN_IF_NULL(manager, BAD_VALUE);
	static const ASensorRef none[1];
	if (list)
		*list = none;
	return 0;
}

static ASensor const *first_of_type(ASensorManager *manager, int type)
{
	ASensorList list;
	int n = get_list(manager, &list);
	for (int i = 0; i < n; i++)
		if (list[i]->device->type == type)
			return list[i];
	return NULL;
}

// SensorManager::getDefaultSensor's (frameworks/native) types whose default is a wake-up sensor
static bool default_wakes_up(int type)
{
	switch (type) {
		case ASENSOR_TYPE_PROXIMITY:
		case ASENSOR_TYPE_SIGNIFICANT_MOTION:
		case 22: // tilt detector
		case 23: // wake gesture
		case 24: // glance gesture
		case 25: // pick-up gesture
		case 26: // wrist tilt gesture
		case ASENSOR_TYPE_LOW_LATENCY_OFFBODY_DETECT:
			return true;
	}
	return false;
}

ASensor const *ASensorManager_getDefaultSensor(ASensorManager *manager, int type)
{
	RETURN_IF_NULL(manager, NULL);
	return default_wakes_up(type) ? NULL : first_of_type(manager, type);
}

ASensor const *ASensorManager_getDefaultSensorEx(ASensorManager *manager, int type, bool wakeUp)
{
	RETURN_IF_NULL(manager, NULL);
	return wakeUp ? NULL : first_of_type(manager, type);
}

// under the queue's lock, these two
static void set_readable(ASensorEventQueue *queue)
{
	if (queue->fd != -1)
		eventfd_write(queue->fd, 1);
}

// whether it was readable
static bool clear_readable(ASensorEventQueue *queue)
{
	eventfd_t count;
	return queue->fd != -1 && !eventfd_read(queue->fd, &count);
}

static void drop_reference(ASensorEventQueue *queue)
{
	pthread_mutex_lock(&queue->lock);
	bool last = !--queue->references;
	pthread_mutex_unlock(&queue->lock);
	if (last) {
		pthread_mutex_destroy(&queue->lock);
		free(queue);
	}
}

static void signal_queue(void *owner)
{
	ASensorEventQueue *queue = owner;
	pthread_mutex_lock(&queue->lock);
	if (!queue->ended)
		set_readable(queue);
	pthread_mutex_unlock(&queue->lock);
}

// may run after the app destroyed the queue, when the app's end and that race
static void release_queue(void *owner)
{
	ASensorEventQueue *queue = owner;
	pthread_mutex_lock(&queue->lock);
	queue->ended = true;
	queue->has_next = false;
	clear_readable(queue);
	pthread_mutex_unlock(&queue->lock);
	drop_reference(queue);
}

ASensorEventQueue *ASensorManager_createEventQueue(ASensorManager *manager, ALooper *looper, int ident,
                                                   ALooper_callbackFunc callback, void *data)
{
	RETURN_IF_NULL(manager, NULL);
	RETURN_IF_NULL(looper, NULL);
	int fd = eventfd(0, EFD_CLOEXEC | EFD_NONBLOCK);
	if (fd == -1) {
		ERROR_INVALID_PARAMETER("no file descriptor for the queue");
		return NULL;
	}
	ASensorEventQueue *queue = calloc(1, sizeof(*queue));
	if (!queue)
		abort();
	pthread_mutex_init(&queue->lock, NULL);
	queue->fd = fd;
	queue->references = 2;
	queue->looper = looper;
	ALooper_acquire(looper);
	queue->service_queue = sensor_service_queue_new(atl_app_current(), signal_queue, release_queue, queue);
	ALooper_addFd(looper, fd, ident, ALOOPER_EVENT_INPUT, callback, data);
	return queue;
}

int ASensorManager_destroyEventQueue(ASensorManager *manager, ASensorEventQueue *queue)
{
	RETURN_IF_NULL(manager, BAD_VALUE);
	RETURN_IF_NULL(queue, BAD_VALUE);
	ALooper_removeFd(queue->looper, queue->fd);
	sensor_service_queue_free(queue->service_queue);
	pthread_mutex_lock(&queue->lock);
	close(queue->fd);
	queue->fd = -1;
	pthread_mutex_unlock(&queue->lock);
	ALooper_release(queue->looper);
	drop_reference(queue);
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

int ASensorManager_createHardwareBufferDirectChannel(ASensorManager *manager, AHardwareBuffer const *buffer, size_t size)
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

static int enable(ASensorEventQueue *queue, ASensor const *sensor, int32_t period_us)
{
	return sensor_service_enable(queue->service_queue, sensor->handle, period_us, false) ? BAD_VALUE : 0;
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
	return enable(queue, sensor, NORMAL_PERIOD_US);
}

/* Makes the descriptor tell whether an event waits, by taking the next one. The descriptor is emptied
 * before each take: an event that comes after the take signals again. */
static void look_ahead(ASensorEventQueue *queue)
{
	for (;;) {
		pthread_mutex_lock(&queue->lock);
		bool look = !queue->has_next && clear_readable(queue);
		pthread_mutex_unlock(&queue->lock);
		struct sensor_queue_event event;
		if (!look || !sensor_service_take(queue->service_queue, &event, 1))
			return;
		pthread_mutex_lock(&queue->lock);
		if (!queue->ended) {
			queue->next = event;
			queue->has_next = true;
			set_readable(queue);
		}
		pthread_mutex_unlock(&queue->lock);
	}
}

static bool take_event(ASensorEventQueue *queue, struct sensor_queue_event *event)
{
	pthread_mutex_lock(&queue->lock);
	bool taken = queue->has_next;
	if (taken)
		*event = queue->next;
	queue->has_next = false;
	pthread_mutex_unlock(&queue->lock);
	return taken || sensor_service_take(queue->service_queue, event, 1);
}

static void drop_next_of(ASensorEventQueue *queue, int handle)
{
	pthread_mutex_lock(&queue->lock);
	if (queue->has_next && queue->next.index == handle)
		queue->has_next = false;
	pthread_mutex_unlock(&queue->lock);
}

int ASensorEventQueue_disableSensor(ASensorEventQueue *queue, ASensor const *sensor)
{
	RETURN_IF_NULL(queue, BAD_VALUE);
	RETURN_IF_NULL(sensor, BAD_VALUE);
	if (sensor_service_disable(queue->service_queue, sensor->handle))
		return BAD_VALUE;
	drop_next_of(queue, sensor->handle);
	look_ahead(queue);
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
	// changes nothing: it fails for a sensor that isn't enabled
	if (sensor_service_withhold(queue->service_queue, sensor->handle, false))
		return BAD_VALUE;
	return enable(queue, sensor, usec);
}

int ASensorEventQueue_hasEvents(ASensorEventQueue *queue)
{
	RETURN_IF_NULL(queue, BAD_VALUE);
	struct pollfd pfd = {.fd = queue->fd, .events = POLLIN};
	int n = poll(&pfd, 1, 0);
	return n < 0 ? -errno : n;
}

static void fill_event(ASensorEvent *out, const struct sensor_queue_event *event)
{
	const struct device_sensor *sensors;
	atl_device_sensors_list(&sensors);
	*out = (ASensorEvent){
		.version = sizeof(*out),
		.sensor = event->index,
		.type = sensors[event->index].type,
		.timestamp = event->timestamp_ns,
	};
	for (int i = 0; i < SENSOR_SERVICE_VALUES; i++)
		out->data[i] = event->values[i];
	switch (out->type) {
		case ASENSOR_TYPE_ACCELEROMETER:
		case ASENSOR_TYPE_MAGNETIC_FIELD:
		case 3: // orientation
		case ASENSOR_TYPE_GYROSCOPE:
		case ASENSOR_TYPE_GRAVITY:
		case ASENSOR_TYPE_LINEAR_ACCELERATION:
			out->vector.status = event->accuracy;
			break;
		case ASENSOR_TYPE_HEART_RATE:
			out->heart_rate.status = event->accuracy;
			break;
	}
}

ssize_t ASensorEventQueue_getEvents(ASensorEventQueue *queue, ASensorEvent *events, size_t count)
{
	RETURN_IF_NULL(queue, BAD_VALUE);
	RETURN_IF_NULL(events, BAD_VALUE);
	const struct device_sensor *sensors;
	atl_device_sensors_list(&sensors);
	struct sensor_queue_event event;
	size_t n = 0;
	while (n < count && take_event(queue, &event)) {
		fill_event(&events[n++], &event);
		if (sensor_service_reporting_mode(&sensors[event.index]) == SENSOR_ONE_SHOT)
			sensor_service_disable(queue->service_queue, event.index);
	}
	look_ahead(queue);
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
	return sensor->device->name;
}

const char *ASensor_getVendor(ASensor const *sensor)
{
	RETURN_IF_NULL(sensor, NULL);
	return sensor->device->vendor;
}

int ASensor_getType(ASensor const *sensor)
{
	RETURN_IF_NULL(sensor, ASENSOR_TYPE_INVALID);
	return sensor->device->type;
}

float ASensor_getResolution(ASensor const *sensor)
{
	RETURN_IF_NULL(sensor, ASENSOR_RESOLUTION_INVALID);
	return sensor->device->resolution;
}

int ASensor_getMinDelay(ASensor const *sensor)
{
	RETURN_IF_NULL(sensor, ASENSOR_DELAY_INVALID);
	return sensor->device->min_delay_us;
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

// Sensor.STRING_TYPE_*
const char *ASensor_getStringType(ASensor const *sensor)
{
	RETURN_IF_NULL(sensor, NULL);
	static const char *const names[] = {
		[1] = "android.sensor.accelerometer",
		[2] = "android.sensor.magnetic_field",
		[3] = "android.sensor.orientation",
		[4] = "android.sensor.gyroscope",
		[5] = "android.sensor.light",
		[6] = "android.sensor.pressure",
		[7] = "android.sensor.temperature",
		[8] = "android.sensor.proximity",
		[9] = "android.sensor.gravity",
		[10] = "android.sensor.linear_acceleration",
		[11] = "android.sensor.rotation_vector",
		[12] = "android.sensor.relative_humidity",
		[13] = "android.sensor.ambient_temperature",
		[14] = "android.sensor.magnetic_field_uncalibrated",
		[15] = "android.sensor.game_rotation_vector",
		[16] = "android.sensor.gyroscope_uncalibrated",
		[17] = "android.sensor.significant_motion",
		[18] = "android.sensor.step_detector",
		[19] = "android.sensor.step_counter",
		[20] = "android.sensor.geomagnetic_rotation_vector",
		[21] = "android.sensor.heart_rate",
		[22] = "android.sensor.tilt_detector",
		[23] = "android.sensor.wake_gesture",
		[24] = "android.sensor.glance_gesture",
		[25] = "android.sensor.pick_up_gesture",
		[26] = "android.sensor.wrist_tilt_gesture",
		[28] = "android.sensor.pose_6dof",
		[29] = "android.sensor.stationary_detect",
		[30] = "android.sensor.motion_detect",
		[31] = "android.sensor.heart_beat",
		[32] = "android.sensor.dynamic_sensor_meta",
		[34] = "android.sensor.low_latency_offbody_detect",
		[35] = "android.sensor.accelerometer_uncalibrated",
	};
	int type = sensor->device->type;
	const char *name = type >= 0 && (size_t)type < ARRAY_SIZE(names) ? names[type] : NULL;
	return name ? name : "";
}

int ASensor_getReportingMode(ASensor const *sensor)
{
	RETURN_IF_NULL(sensor, AREPORTING_MODE_INVALID);
	return sensor_service_reporting_mode(sensor->device);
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
	return sensor->handle;
}

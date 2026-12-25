/*
 * Portions Copyright (C) 2010 The Android Open Source Project, from frameworks/native
 * services/sensorservice/SensorService.cpp, SensorEventConnection.cpp and libs/sensor/Sensor.cpp
 * at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md.
 */
#include <pthread.h>
#include <stdlib.h>
#include <string.h>

#include "device_hooks.h"
#include "sensor_service.h"
#include "upcall.h"

struct entry {
	int index;
	int period_us; // clamped to the sensor's delays
	bool withheld; // the app lacks access: no events, no part in the stream
	int flushes;        // flush completes still to take
	uint64_t flush_seq; // after the events before the last flush
};

struct slot {
	uint64_t seq;
	struct sensor_queue_event event;
};

struct sensor_queue {
	struct sensor_queue *next;
	struct atl_app *app;
	void (*signal)(void *owner);
	void (*release)(void *owner);
	void *owner;
	bool ended;    // its app ended: no entries
	bool released; // release ran
	bool stalled; // a post failed: keeps no events
	bool pending; // signalled since the last take
	struct entry **entries;
	int n_entries;
	// the waiting events of all its sensors, oldest at head; it never shrinks while events can come:
	// shrinking at each empty take would churn malloc at the sensors' rate
	struct slot *slots;
	int head, count, size;
};

// orders the backend's start and stop as their periods were computed; taken before lock
static pthread_mutex_t hardware_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct sensor_queue *queues;
static uint64_t next_seq;
static int *running; // the period each sensor's stream runs at, -1: stopped; by index
static int n_running;
// never shrinks; a pointer here names its ended app only because no atl_app is ever freed
static struct atl_app **ended_apps; // a queue made for one later starts ended
static int n_ended_apps;

struct change {
	int index, period_us; // -1: stop
};

static struct entry *entry_of(struct sensor_queue *queue, int index)
{
	for (int i = 0; i < queue->n_entries; i++) {
		if (queue->entries[i]->index == index)
			return queue->entries[i];
	}
	return NULL;
}

// under lock: the stream's new period, if it changes
static bool update_stream(int index, struct change *change)
{
	int period = -1;
	for (struct sensor_queue *queue = queues; queue; queue = queue->next) {
		struct entry *entry = entry_of(queue, index);
		if (entry && !entry->withheld && (period < 0 || entry->period_us < period))
			period = entry->period_us;
	}
	if (index >= n_running) {
		int *grown = realloc(running, (index + 1) * sizeof(*running));
		if (!grown)
			abort();
		for (int i = n_running; i <= index; i++)
			grown[i] = -1;
		running = grown;
		n_running = index + 1;
	}
	if (running[index] == period)
		return false;
	running[index] = period;
	*change = (struct change){index, period};
	return true;
}

// under hardware_lock, not lock
static void apply(const struct change *changes, int n)
{
	for (int i = 0; i < n; i++) {
		if (changes[i].period_us < 0)
			atl_device_sensors_stop(changes[i].index);
		else
			atl_device_sensors_start(changes[i].index, changes[i].period_us);
	}
}

// under lock
static void drop_events(struct sensor_queue *queue)
{
	free(queue->slots);
	queue->slots = NULL;
	queue->head = queue->count = queue->size = 0;
}

// under lock: the entries and the waiting events
static void drop_entries(struct sensor_queue *queue)
{
	for (int i = 0; i < queue->n_entries; i++)
		free(queue->entries[i]);
	free(queue->entries);
	queue->entries = NULL;
	queue->n_entries = 0;
	drop_events(queue);
}

// under lock: a new last slot, which drops the oldest event when the queue is full
static struct slot *push(struct sensor_queue *queue)
{
	if (queue->count == queue->size && queue->size < SENSOR_SERVICE_EVENTS) {
		int size = queue->size ? 2 * queue->size : 1;
		if (size > SENSOR_SERVICE_EVENTS)
			size = SENSOR_SERVICE_EVENTS;
		struct slot *grown = malloc(size * sizeof(*grown));
		if (!grown)
			abort();
		for (int i = 0; i < queue->count; i++)
			grown[i] = queue->slots[(queue->head + i) % queue->size];
		free(queue->slots);
		queue->slots = grown;
		queue->size = size;
		queue->head = 0;
	}
	if (queue->count == queue->size) {
		struct slot *slot = &queue->slots[queue->head];
		queue->head = (queue->head + 1) % queue->size;
		return slot;
	}
	return &queue->slots[(queue->head + queue->count++) % queue->size];
}

// under lock: the streams the queue's entries ran, recomputed without them
static int drop_streams(struct sensor_queue *queue, struct change **changes)
{
	int n = 0;
	*changes = calloc(queue->n_entries ?: 1, sizeof(**changes));
	if (!*changes)
		abort();
	int *indexes = calloc(queue->n_entries ?: 1, sizeof(*indexes));
	if (!indexes)
		abort();
	int n_indexes = queue->n_entries;
	for (int i = 0; i < n_indexes; i++)
		indexes[i] = queue->entries[i]->index;
	drop_entries(queue);
	for (int i = 0; i < n_indexes; i++)
		n += update_stream(indexes[i], &(*changes)[n]);
	free(indexes);
	return n;
}

struct sensor_queue *sensor_service_queue_new(struct atl_app *app, void (*signal)(void *owner),
                                              void (*release)(void *owner), void *owner)
{
	struct sensor_queue *queue = calloc(1, sizeof(*queue));
	if (!queue)
		abort();
	*queue = (struct sensor_queue){.app = app, .signal = signal, .release = release, .owner = owner};
	pthread_mutex_lock(&lock);
	for (int i = 0; i < n_ended_apps; i++)
		queue->ended |= app && ended_apps[i] == app;
	queue->next = queues;
	queues = queue;
	pthread_mutex_unlock(&lock);
	return queue;
}

int sensor_service_enable(struct sensor_queue *queue, int index, int period_us, bool withheld)
{
	const struct device_sensor *sensors;
	int n_sensors = atl_device_sensors_list(&sensors);
	if (index < 0 || index >= n_sensors)
		return -1;
	/* Copyright (C) 2010 The Android Open Source Project: SensorService::enable's clamp */
	if (sensors[index].max_delay_us > 0 && period_us > sensors[index].max_delay_us)
		period_us = sensors[index].max_delay_us;
	if (period_us < sensors[index].min_delay_us)
		period_us = sensors[index].min_delay_us;

	pthread_mutex_lock(&hardware_lock);
	pthread_mutex_lock(&lock);
	if (queue->ended) {
		pthread_mutex_unlock(&lock);
		pthread_mutex_unlock(&hardware_lock);
		return -1;
	}
	struct entry *entry = entry_of(queue, index);
	if (!entry) {
		struct entry **grown = realloc(queue->entries, (queue->n_entries + 1) * sizeof(*grown));
		entry = calloc(1, sizeof(*entry));
		if (!grown || !entry)
			abort();
		entry->index = index;
		queue->entries = grown;
		queue->entries[queue->n_entries++] = entry;
	}
	entry->period_us = period_us;
	entry->withheld = withheld;
	struct change change;
	bool changed = update_stream(index, &change);
	pthread_mutex_unlock(&lock);
	if (changed)
		apply(&change, 1);
	pthread_mutex_unlock(&hardware_lock);
	return 0;
}

int sensor_service_disable(struct sensor_queue *queue, int index)
{
	pthread_mutex_lock(&hardware_lock);
	pthread_mutex_lock(&lock);
	int i = 0;
	while (i < queue->n_entries && queue->entries[i]->index != index)
		i++;
	if (i == queue->n_entries) {
		pthread_mutex_unlock(&lock);
		pthread_mutex_unlock(&hardware_lock);
		return -1;
	}
	free(queue->entries[i]);
	queue->entries[i] = queue->entries[--queue->n_entries];
	int kept = 0;
	for (int j = 0; j < queue->count; j++) {
		struct slot *slot = &queue->slots[(queue->head + j) % queue->size];
		if (slot->event.index != index)
			queue->slots[(queue->head + kept++) % queue->size] = *slot;
	}
	queue->count = kept;
	struct change change;
	bool changed = update_stream(index, &change);
	pthread_mutex_unlock(&lock);
	if (changed)
		apply(&change, 1);
	pthread_mutex_unlock(&hardware_lock);
	return 0;
}

int sensor_service_withhold(struct sensor_queue *queue, int index, bool withheld)
{
	pthread_mutex_lock(&hardware_lock);
	pthread_mutex_lock(&lock);
	struct entry *entry = entry_of(queue, index);
	if (!entry) {
		pthread_mutex_unlock(&lock);
		pthread_mutex_unlock(&hardware_lock);
		return -1;
	}
	entry->withheld = withheld;
	struct change change;
	bool changed = update_stream(index, &change);
	pthread_mutex_unlock(&lock);
	if (changed)
		apply(&change, 1);
	pthread_mutex_unlock(&hardware_lock);
	return 0;
}

// under lock
static void wake(struct sensor_queue *queue)
{
	if (!queue->pending) {
		queue->pending = true;
		queue->signal(queue->owner);
	}
}

int sensor_service_flush(struct sensor_queue *queue)
{
	pthread_mutex_lock(&lock);
	if (queue->ended) {
		pthread_mutex_unlock(&lock);
		return -1;
	}
	/* Copyright (C) 2010 The Android Open Source Project: SensorService::flushSensor skips a
	 * sensor the app can't access and fails the call */
	int result = 0;
	bool flushed = false;
	for (int i = 0; i < queue->n_entries; i++) {
		struct entry *entry = queue->entries[i];
		if (entry->withheld) {
			result = -1;
		} else if (!queue->stalled) {
			entry->flushes++;
			entry->flush_seq = next_seq++;
			flushed = true;
		}
	}
	if (flushed)
		wake(queue);
	pthread_mutex_unlock(&lock);
	return result;
}

void atl_upcall_sensor_event(int index, int64_t timestamp_ns, int accuracy, const float *values, int n)
{
	if (n > SENSOR_SERVICE_VALUES)
		n = SENSOR_SERVICE_VALUES;
	pthread_mutex_lock(&lock);
	for (struct sensor_queue *queue = queues; queue; queue = queue->next) {
		struct entry *entry = entry_of(queue, index);
		if (!entry || entry->withheld || queue->stalled)
			continue;
		struct slot *slot = push(queue);
		slot->seq = next_seq++;
		slot->event = (struct sensor_queue_event){.index = index, .accuracy = accuracy, .timestamp_ns = timestamp_ns};
		memcpy(slot->event.values, values, n * sizeof(*values));
		wake(queue);
	}
	pthread_mutex_unlock(&lock);
}

int sensor_service_take(struct sensor_queue *queue, struct sensor_queue_event *events, int max)
{
	int n = 0;
	pthread_mutex_lock(&lock);
	queue->pending = false;
	while (n < max) {
		// the oldest of the first waiting event and the entries' flush completes
		struct entry *flushed = NULL;
		uint64_t oldest_seq = queue->count ? queue->slots[queue->head].seq : UINT64_MAX;
		for (int i = 0; i < queue->n_entries; i++) {
			struct entry *entry = queue->entries[i];
			if (entry->flushes && entry->flush_seq < oldest_seq) {
				flushed = entry;
				oldest_seq = entry->flush_seq;
			}
		}
		if (flushed) {
			flushed->flushes--;
			events[n++] = (struct sensor_queue_event){.index = flushed->index, .flush_complete = true};
		} else if (queue->count) {
			events[n++] = queue->slots[queue->head].event;
			queue->head = (queue->head + 1) % queue->size;
			queue->count--;
		} else {
			break;
		}
	}
	pthread_mutex_unlock(&lock);
	return n;
}

void sensor_service_post_failed(struct sensor_queue *queue)
{
	pthread_mutex_lock(&lock);
	queue->stalled = true;
	drop_events(queue);
	for (int i = 0; i < queue->n_entries; i++)
		queue->entries[i]->flushes = 0;
	pthread_mutex_unlock(&lock);
}

void sensor_service_queue_free(struct sensor_queue *queue)
{
	pthread_mutex_lock(&hardware_lock);
	pthread_mutex_lock(&lock);
	for (struct sensor_queue **link = &queues; *link; link = &(*link)->next) {
		if (*link == queue) {
			*link = queue->next;
			break;
		}
	}
	struct change *changes;
	int n = drop_streams(queue, &changes);
	bool release = !queue->released;
	pthread_mutex_unlock(&lock);
	apply(changes, n);
	pthread_mutex_unlock(&hardware_lock);
	free(changes);
	if (release)
		queue->release(queue->owner);
	free(queue);
}

void sensor_service_app_end(struct atl_app *app)
{
	pthread_mutex_lock(&hardware_lock);
	pthread_mutex_lock(&lock);
	struct atl_app **grown = realloc(ended_apps, (n_ended_apps + 1) * sizeof(*grown));
	if (!grown)
		abort();
	ended_apps = grown;
	ended_apps[n_ended_apps++] = app;
	int n_queues = 0, n_entries = 0;
	for (struct sensor_queue *queue = queues; queue; queue = queue->next) {
		if (queue->app == app) {
			n_queues++;
			n_entries += queue->n_entries;
		}
	}
	struct change *changes = calloc(n_entries ?: 1, sizeof(*changes));
	// a queue's free may follow the unlock at once, so its release is copied out before
	struct owner {
		void (*release)(void *owner);
		void *owner;
	} *owners = calloc(n_queues ?: 1, sizeof(*owners));
	if (!changes || !owners)
		abort();
	int n_changes = 0, n_owners = 0;
	for (struct sensor_queue **link = &queues; *link;) {
		struct sensor_queue *queue = *link;
		if (queue->app != app) {
			link = &queue->next;
			continue;
		}
		*link = queue->next; // its free finds it off the list
		struct change *dropped;
		int n = drop_streams(queue, &dropped);
		memcpy(&changes[n_changes], dropped, n * sizeof(*dropped));
		n_changes += n;
		free(dropped);
		queue->ended = true;
		if (!queue->released) {
			queue->released = true;
			owners[n_owners++] = (struct owner){queue->release, queue->owner};
		}
	}
	pthread_mutex_unlock(&lock);
	apply(changes, n_changes);
	pthread_mutex_unlock(&hardware_lock);
	free(changes);
	for (int i = 0; i < n_owners; i++)
		owners[i].release(owners[i].owner);
	free(owners);
}

/* Copyright (C) 2010 The Android Open Source Project: Sensor's constructor's reporting mode per
 * type; no wake-up flags, as a HAL that sets none. */
int sensor_service_reporting_mode(const struct device_sensor *sensor)
{
	switch (sensor->type) {
		case 5:  // TYPE_LIGHT
		case 8:  // TYPE_PROXIMITY
		case 7:  // TYPE_TEMPERATURE
		case 12: // TYPE_RELATIVE_HUMIDITY
		case 13: // TYPE_AMBIENT_TEMPERATURE
		case 19: // TYPE_STEP_COUNTER
		case 21: // TYPE_HEART_RATE
		case 34: // TYPE_LOW_LATENCY_OFFBODY_DETECT
			return SENSOR_ON_CHANGE;
		case 17: // TYPE_SIGNIFICANT_MOTION
		case 23: // TYPE_WAKE_GESTURE
		case 24: // TYPE_GLANCE_GESTURE
		case 25: // TYPE_PICK_UP_GESTURE
		case 29: // TYPE_STATIONARY_DETECT
		case 30: // TYPE_MOTION_DETECT
			return SENSOR_ONE_SHOT;
		case 18: // TYPE_STEP_DETECTOR
		case 22: // TYPE_TILT_DETECTOR
		case 26: // TYPE_WRIST_TILT_GESTURE
		case 31: // TYPE_HEART_BEAT
		case 32: // TYPE_DYNAMIC_SENSOR_META
			return SENSOR_SPECIAL;
		case 1:  // TYPE_ACCELEROMETER
		case 2:  // TYPE_MAGNETIC_FIELD
		case 3:  // TYPE_ORIENTATION
		case 4:  // TYPE_GYROSCOPE
		case 6:  // TYPE_PRESSURE
		case 9:  // TYPE_GRAVITY
		case 10: // TYPE_LINEAR_ACCELERATION
		case 11: // TYPE_ROTATION_VECTOR
		case 14: // TYPE_MAGNETIC_FIELD_UNCALIBRATED
		case 15: // TYPE_GAME_ROTATION_VECTOR
		case 16: // TYPE_GYROSCOPE_UNCALIBRATED
		case 20: // TYPE_GEOMAGNETIC_ROTATION_VECTOR
		case 28: // TYPE_POSE_6DOF
		case 35: // TYPE_ACCELEROMETER_UNCALIBRATED
			return SENSOR_CONTINUOUS;
		default: // an OEM sensor of an older HAL: by its minimum delay
			if (sensor->min_delay_us > 0)
				return SENSOR_CONTINUOUS;
			return sensor->min_delay_us == 0 ? SENSOR_ON_CHANGE : SENSOR_ONE_SHOT;
	}
}

/* Copyright (C) 2010 The Android Open Source Project: Sensor's constructor's required permission
 * of the step sensors; TYPE_HEART_RATE's BODY_SENSORS is left out */
const char *sensor_service_permission(const struct device_sensor *sensor)
{
	switch (sensor->type) {
		case 18: // TYPE_STEP_DETECTOR
		case 19: // TYPE_STEP_COUNTER
			return "android.permission.ACTIVITY_RECOGNITION";
		default:
			return "";
	}
}

#ifdef ATL_TEST_HOOKS
int sensor_service_queues(int index)
{
	int n = 0;
	pthread_mutex_lock(&lock);
	for (struct sensor_queue *queue = queues; queue; queue = queue->next) {
		struct entry *entry = entry_of(queue, index);
		n += entry && !entry->withheld;
	}
	pthread_mutex_unlock(&lock);
	return n;
}
#endif

/*
 * Portions Copyright (C) 2010 The Android Open Source Project, from frameworks/native
 * services/sensorservice/SensorService.cpp at android-security-10.0.0_r75, Apache License 2.0;
 * see doc/AOSP.md.
 */
#include <pthread.h>
#include <stdlib.h>
#include <string.h>

#include "device_hooks.h"
#include "sensor_service.h"
#include "upcall.h"

#define RING SENSOR_SERVICE_RING

struct entry {
	int index;
	int period_us; // clamped to the sensor's delays
	bool withheld; // the app lacks access: no events, no part in the stream
	struct sensor_queue_event ring[RING];
	uint64_t seqs[RING];
	int head, count;
	int flushes;        // flush completes still to take
	uint64_t flush_seq; // after the events before the last flush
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
static void drop_entries(struct sensor_queue *queue)
{
	for (int i = 0; i < queue->n_entries; i++)
		free(queue->entries[i]);
	free(queue->entries);
	queue->entries = NULL;
	queue->n_entries = 0;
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
		int slot;
		if (entry->count == RING) {
			slot = entry->head;
			entry->head = (entry->head + 1) % RING;
		} else {
			slot = (entry->head + entry->count++) % RING;
		}
		struct sensor_queue_event *event = &entry->ring[slot];
		*event = (struct sensor_queue_event){.index = index, .accuracy = accuracy, .timestamp_ns = timestamp_ns};
		memcpy(event->values, values, n * sizeof(*values));
		entry->seqs[slot] = next_seq++;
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
		// the oldest of the entries' first events and flush completes
		struct entry *oldest = NULL;
		uint64_t oldest_seq = 0;
		bool flush = false;
		for (int i = 0; i < queue->n_entries; i++) {
			struct entry *entry = queue->entries[i];
			if (entry->count && (!oldest || entry->seqs[entry->head] < oldest_seq)) {
				oldest = entry;
				oldest_seq = entry->seqs[entry->head];
				flush = false;
			}
			if (entry->flushes && (!oldest || entry->flush_seq < oldest_seq)) {
				oldest = entry;
				oldest_seq = entry->flush_seq;
				flush = true;
			}
		}
		if (!oldest)
			break;
		if (flush) {
			oldest->flushes--;
			events[n++] = (struct sensor_queue_event){.index = oldest->index, .flush_complete = true};
		} else {
			events[n++] = oldest->ring[oldest->head];
			oldest->head = (oldest->head + 1) % RING;
			oldest->count--;
		}
	}
	pthread_mutex_unlock(&lock);
	return n;
}

void sensor_service_post_failed(struct sensor_queue *queue)
{
	pthread_mutex_lock(&lock);
	queue->stalled = true;
	for (int i = 0; i < queue->n_entries; i++) {
		queue->entries[i]->count = 0;
		queue->entries[i]->flushes = 0;
	}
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

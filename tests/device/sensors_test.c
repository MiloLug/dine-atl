/* SPDX-License-Identifier: MIT */
/* The sensor service on a fake backend of two sensors: one stream per sensor at the shortest
 * period of every app's queues, clamped to the sensor's delays; restarts and stops; one signal
 * until a take; events in order, across sensors and flushes; a burst kept whole, a full queue
 * dropping its oldest over all its sensors; a disabled sensor's waiting events; a failed post; the
 * fan-out; app end and free releasing each queue once, also one made after its app's end; a
 * withheld sensor (no events, no flush, no part in the stream). */

#include <stdio.h>
#include <unistd.h>

#include "src/shared/sensor_service.h"
#include "src/shared/upcall.h"
#include "src/slots/device.h"
#include "tests/shared/services_over.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

static const struct device_sensor sensors[] = {
	{.type = 1, .name = "accelerometer", .min_delay_us = 10000, .max_delay_us = 500000},
	{.type = 4, .name = "gyroscope", .min_delay_us = 5000},
};
static int running[] = {-1, -1}; // the period each stream runs at, -1: stopped
static int starts;

int device_sensors_list(const struct device_sensor **list)
{
	*list = sensors;
	return 2;
}

void device_sensors_start(int index, int period_us)
{
	running[index] = period_us;
	starts++;
}

void device_sensors_stop(int index)
{
	running[index] = -1;
}

struct owner {
	int signals, releases;
};

static void signal_owner(void *owner)
{
	((struct owner *)owner)->signals++;
}

static void release_owner(void *owner)
{
	((struct owner *)owner)->releases++;
}

static void event(int index, int64_t timestamp)
{
	float values[] = {timestamp, 1, 2};
	atl_upcall_sensor_event(index, timestamp, 3, values, 3);
}

static struct sensor_queue_event taken[128];

static int take(struct sensor_queue *queue)
{
	return sensor_service_take(queue, taken, 128);
}

static int take_all(struct sensor_queue *queue, int64_t *first, struct sensor_queue_event *last)
{
	int total = 0, n;
	while ((n = take(queue)) > 0) {
		if (!total)
			*first = taken[0].timestamp_ns;
		*last = taken[n - 1];
		total += n;
	}
	return total;
}

int main(void)
{
	alarm(30);
	struct atl_app *app_a = (struct atl_app *)&(int){1}, *app_b = (struct atl_app *)&(int){2};
	struct owner o1 = {0}, o2 = {0}, o3 = {0}, o4 = {0};
	struct sensor_queue *q1 = sensor_service_queue_new(app_a, signal_owner, release_owner, &o1);
	struct sensor_queue *q2 = sensor_service_queue_new(app_b, signal_owner, release_owner, &o2);

	check(sensor_service_enable(q1, 0, 200000, false) == 0 && running[0] == 200000, "the first queue starts the stream");
	check(sensor_service_enable(q2, 0, 20000, false) == 0 && running[0] == 20000, "the shortest period of every app's queues");
	starts = 0;
	sensor_service_enable(q1, 0, 66667, false);
	check(running[0] == 20000 && starts == 0, "a longer period leaves the stream as it runs");
	check(sensor_service_disable(q2, 0) == 0 && running[0] == 66667, "the stream restarts at the remaining shortest period");
	sensor_service_enable(q1, 0, 100000, false);
	check(running[0] == 100000, "a rate change restarts the stream");
	sensor_service_enable(q1, 0, 0, false);
	check(running[0] == 10000, "SENSOR_DELAY_FASTEST runs at the sensor's minimum delay");
	sensor_service_enable(q1, 0, 10000000, false);
	check(running[0] == 500000, "a period past the sensor's maximum delay runs at that");
	check(sensor_service_enable(q1, 2, 20000, false) == -1, "an index outside the list");
	check(sensor_service_disable(q2, 0) == -1, "a disabled sensor's disable");

	event(0, 1);
	event(0, 2);
	check(o1.signals == 1 && o2.signals == 0, "one signal until a take, none for a queue without the sensor");
	int n = take(q1);
	check(n == 2 && taken[0].timestamp_ns == 1 && taken[1].timestamp_ns == 2 && taken[0].accuracy == 3
	              && taken[0].values[0] == 1 && taken[0].values[2] == 2 && !taken[0].flush_complete,
	      "the events, oldest first, with their fields");
	check(take(q1) == 0, "a take empties the queue");
	event(0, 3);
	check(o1.signals == 2, "an event after a take signals again");
	take(q1);

	sensor_service_enable(q2, 0, 200000, false);
	sensor_service_enable(q1, 1, 20000, false);
	event(0, 10);
	event(1, 11);
	event(0, 12);
	n = take(q1);
	check(n == 3 && taken[0].index == 0 && taken[1].index == 1 && taken[2].index == 0 && taken[2].timestamp_ns == 12,
	      "events of two sensors in the order they came");
	check(take(q2) == 2 && taken[1].timestamp_ns == 12, "each app's queue gets the sensor's events");

	for (int i = 0; i < 100; i++)
		event(0, 100 + i);
	n = take(q1);
	bool ordered = n == 100;
	for (int i = 0; ordered && i < n; i++)
		ordered = taken[i].index == 0 && taken[i].timestamp_ns == 100 + i;
	check(ordered, "a burst stays whole");
	take(q2);

	for (int i = 0; i < SENSOR_SERVICE_EVENTS; i++)
		event(0, 1000 + i);
	event(1, 1000 + SENSOR_SERVICE_EVENTS);
	int64_t first = 0;
	struct sensor_queue_event last = {0};
	n = take_all(q1, &first, &last);
	check(n == SENSOR_SERVICE_EVENTS && first == 1001 && last.index == 1 && last.timestamp_ns == 1000 + SENSOR_SERVICE_EVENTS,
	      "a full queue keeps its newest events over all its sensors");
	take_all(q2, &first, &last);

	event(0, 300);
	event(1, 301);
	check(sensor_service_flush(q1) == 0, "a flush");
	event(0, 302);
	n = take(q1);
	check(n == 5 && taken[0].timestamp_ns == 300 && taken[1].timestamp_ns == 301
	              && taken[2].flush_complete + taken[3].flush_complete == 2 && taken[4].timestamp_ns == 302,
	      "each sensor's flush complete after the events before the flush");
	take(q2);

	// a full queue whose head moved on: the disable compacts across the ring's wrap
	for (int i = 0; i <= SENSOR_SERVICE_EVENTS; i++)
		event(i % 2, 2000 + i);
	sensor_service_disable(q1, 1);
	bool kept = true;
	int total = 0;
	while ((n = take(q1)) > 0) {
		for (int i = 0; i < n; i++, total++)
			kept = kept && taken[i].index == 0 && taken[i].timestamp_ns == 2002 + 2 * total;
	}
	check(kept && total == SENSOR_SERVICE_EVENTS / 2, "a disabled sensor's waiting events go");
	take_all(q2, &first, &last);

	event(0, 400);
	int signals = o1.signals;
	sensor_service_post_failed(q1);
	check(take(q1) == 0, "a failed post drops the queue's events");
	event(0, 401);
	check(o1.signals == signals && take(q1) == 0, "the queue keeps no more after a failed post");
	check(take(q2) == 2, "other queues still get events");

	struct sensor_queue *q3 = sensor_service_queue_new(app_a, signal_owner, release_owner, &o3);
	sensor_service_enable(q3, 1, 5000, false);
	check(running[1] == 5000, "a second sensor's stream");
	end_app(app_a, sensor_service_app_end);
	check(running[1] == -1 && running[0] == 200000, "the app's end stops its streams, other apps' run on");
	check(o1.releases == 1 && o3.releases == 1 && o2.releases == 0, "the app's end releases its queues");
	check(sensor_service_enable(q3, 1, 5000, false) == -1 && running[1] == -1, "an ended queue enables nothing");
	check(sensor_service_flush(q3) == -1, "an ended queue flushes nothing");
	event(0, 500);
	check(take(q3) == 0, "an ended queue keeps no events");
	sensor_service_queue_free(q3);
	sensor_service_queue_free(q1);
	check(o1.releases == 1 && o3.releases == 1, "a free after the app's end releases nothing more");

	struct owner o5 = {0};
	struct sensor_queue *q5 = sensor_service_queue_new(app_a, signal_owner, release_owner, &o5);
	check(sensor_service_enable(q5, 1, 5000, false) == -1 && running[1] == -1, "a queue made after its app's end enables nothing");
	check(o5.releases == 1, "and is released at once");
	sensor_service_queue_free(q5);
	check(o5.releases == 1, "its free releases nothing more");

	struct owner o6 = {0}, o7 = {0};
	struct sensor_queue *q6 = sensor_service_queue_new(app_b, signal_owner, release_owner, &o6);
	struct sensor_queue *q7 = sensor_service_queue_new(app_b, signal_owner, release_owner, &o7);
	check(sensor_service_enable(q6, 1, 5000, true) == 0 && running[1] == -1, "a withheld sensor is enabled but runs no stream");
	sensor_service_enable(q7, 1, 50000, false);
	check(running[1] == 50000, "a withheld queue's shorter period doesn't count");
	event(1, 600);
	check(take(q6) == 0 && o6.signals == 0 && take(q7) == 1, "a withheld sensor gets no events, the others do");
	check(sensor_service_flush(q6) == -1 && o6.signals == 0, "a flush fails on a withheld sensor and completes nothing");
	check(sensor_service_withhold(q6, 1, false) == 0 && running[1] == 5000, "let through, its period counts");
	event(1, 601);
	check(take(q6) == 1 && taken[0].timestamp_ns == 601, "and it gets the next event");
	check(sensor_service_withhold(q6, 1, true) == 0 && running[1] == 50000, "withheld again, the stream goes back");
	sensor_service_disable(q7, 1);
	check(running[1] == -1, "with only a withheld queue left the stream stops");
	check(sensor_service_withhold(q7, 1, true) == -1, "withholding a disabled sensor");
	sensor_service_enable(q6, 0, 200000, false);
	check(sensor_service_flush(q6) == -1 && take(q6) == 1 && taken[0].flush_complete && taken[0].index == 0,
	      "the queue's other sensors still flush");
	sensor_service_queue_free(q6);
	sensor_service_queue_free(q7);

	struct sensor_queue *q4 = sensor_service_queue_new(app_b, signal_owner, release_owner, &o4);
	sensor_service_enable(q4, 0, 20000, false);
	check(sensor_service_flush(q4) == 0 && o4.signals == 1, "a flush signals");
	sensor_service_queue_free(q4);
	check(o4.releases == 1 && running[0] == 200000, "a free releases its queue and restarts the stream");
	sensor_service_queue_free(q2);
	check(o2.releases == 1 && running[0] == -1, "the last queue's free stops the stream");

	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}

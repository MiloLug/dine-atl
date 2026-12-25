/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdbool.h>
#include <stdlib.h>
#include <time.h>

#include "media_clock.h"

#define NS 1000000000LL
#define NEVER UINT64_MAX

struct media_clock {
	enum media_clock_kind kind;
	int rate;
	uint64_t buffer;
	pthread_mutex_t lock; // the rest
	uint64_t written, played;
	uint64_t stop_at; // a stop's play-out ends here
	bool started;
	int64_t since;     // REAL: ns of the last credit; STEPPED: steps then
	int64_t remainder; // REAL: what the last credit left over, in ns times the rate
};

static pthread_once_t once = PTHREAD_ONCE_INIT;
static pthread_mutex_t step_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t stepped;
static int64_t steps; // under step_lock

static void init(void)
{
	pthread_condattr_t attr;
	pthread_condattr_init(&attr);
#ifndef __APPLE__
	pthread_condattr_setclock(&attr, CLOCK_MONOTONIC);
#endif
	pthread_cond_init(&stepped, &attr);
	pthread_condattr_destroy(&attr);
}

static int64_t now_ns(void)
{
	struct timespec ts;
	clock_gettime(CLOCK_MONOTONIC, &ts);
	return ts.tv_sec * NS + ts.tv_nsec;
}

// System.nanoTime's clock: Darwin's CLOCK_MONOTONIC counts sleep
static int64_t nano_time(void)
{
	struct timespec ts;
#ifdef __APPLE__
	clock_gettime(CLOCK_UPTIME_RAW, &ts);
#else
	clock_gettime(CLOCK_MONOTONIC, &ts);
#endif
	return ts.tv_sec * NS + ts.tv_nsec;
}

static int64_t steps_now(void)
{
	pthread_mutex_lock(&step_lock);
	int64_t now = steps;
	pthread_mutex_unlock(&step_lock);
	return now;
}

static int64_t clock_now(struct media_clock *clock)
{
	return clock->kind == MEDIA_CLOCK_REAL ? now_ns() : steps_now();
}

// under clock->lock: credits what the clock gave since the last credit
static void advance(struct media_clock *clock)
{
	if (!clock->started)
		return;
	int64_t now = clock_now(clock), due;
	if (clock->kind == MEDIA_CLOCK_REAL) {
		int64_t elapsed = now - clock->since;
		int64_t scaled = elapsed % NS * clock->rate + clock->remainder; // whole seconds apart: no overflow
		due = elapsed / NS * clock->rate + scaled / NS;
		clock->remainder = scaled % NS;
	} else {
		due = now - clock->since;
	}
	clock->since = now;
	uint64_t limit = clock->written < clock->stop_at ? clock->written : clock->stop_at;
	if ((uint64_t)due >= limit - clock->played) {
		// a starved stream's time is lost: what comes next plays from its write on
		clock->played = limit;
		clock->remainder = 0;
		if (limit == clock->stop_at) {
			clock->started = false;
			clock->stop_at = NEVER;
		}
	} else {
		clock->played += due;
	}
}

struct media_clock *media_clock_open(enum media_clock_kind kind, int rate, int buffer_frames)
{
	pthread_once(&once, init);
	struct media_clock *clock = calloc(1, sizeof(*clock));
	if (!clock)
		abort();
	clock->kind = kind;
	clock->rate = rate;
	clock->buffer = buffer_frames;
	clock->stop_at = NEVER;
	pthread_mutex_init(&clock->lock, NULL);
	return clock;
}

int media_clock_frames(struct media_clock *clock)
{
	return (int)clock->buffer;
}

int media_clock_write(struct media_clock *clock, int frames)
{
	pthread_mutex_lock(&clock->lock);
	advance(clock);
	uint64_t room = clock->buffer - (clock->written - clock->played);
	int taken = (uint64_t)frames < room ? frames : (int)room;
	clock->written += taken;
	pthread_mutex_unlock(&clock->lock);
	return taken;
}

static void sleep_ns(int64_t ns)
{
	struct timespec ts = {ns / NS, ns % NS};
	while (nanosleep(&ts, &ts))
		;
}

void media_clock_wait(struct media_clock *clock, int max_ms)
{
	int64_t max_ns = max_ms * 1000000LL;
	pthread_mutex_lock(&clock->lock);
	advance(clock);
	uint64_t room = clock->buffer - (clock->written - clock->played);
	// REAL frees a frame at a time: a wait lasts until a quarter of the buffer is free, worth a write
	uint64_t want = clock->kind == MEDIA_CLOCK_REAL ? clock->buffer / 4 + 1 : 1;
	bool plays = clock->started;
	int64_t since = clock->since;
	int64_t until_ns = room < want ? (int64_t)(want - room) * NS / clock->rate : 0;
	pthread_mutex_unlock(&clock->lock);
	if (room >= want)
		return;
	if (clock->kind == MEDIA_CLOCK_REAL) {
		sleep_ns(plays && until_ns < max_ns ? until_ns : max_ns);
		return;
	}
	pthread_mutex_lock(&step_lock);
	if (plays && steps == since) {
#ifdef __APPLE__
		struct timespec ts = {max_ns / NS, max_ns % NS};
		pthread_cond_timedwait_relative_np(&stepped, &step_lock, &ts);
#else
		int64_t until = now_ns() + max_ns;
		struct timespec ts = {until / NS, until % NS};
		pthread_cond_timedwait(&stepped, &step_lock, &ts);
#endif
	} else if (!plays) {
		pthread_mutex_unlock(&step_lock);
		sleep_ns(max_ns);
		return;
	}
	pthread_mutex_unlock(&step_lock);
}

uint64_t media_clock_played(struct media_clock *clock)
{
	pthread_mutex_lock(&clock->lock);
	advance(clock);
	uint64_t played = clock->played;
	pthread_mutex_unlock(&clock->lock);
	return played;
}

void media_clock_timestamp(struct media_clock *clock, uint64_t *frame, int64_t *time_ns)
{
	pthread_mutex_lock(&clock->lock);
	advance(clock);
	*frame = clock->played;
	*time_ns = nano_time();
	pthread_mutex_unlock(&clock->lock);
}

void media_clock_start(struct media_clock *clock)
{
	pthread_mutex_lock(&clock->lock);
	advance(clock);
	if (!clock->started) {
		clock->started = true;
		clock->since = clock_now(clock);
		clock->remainder = 0;
	}
	clock->stop_at = NEVER;
	pthread_mutex_unlock(&clock->lock);
}

void media_clock_pause(struct media_clock *clock)
{
	pthread_mutex_lock(&clock->lock);
	advance(clock);
	clock->started = false;
	pthread_mutex_unlock(&clock->lock);
}

void media_clock_stop(struct media_clock *clock)
{
	pthread_mutex_lock(&clock->lock);
	advance(clock);
	if (clock->started)
		clock->stop_at = clock->written;
	pthread_mutex_unlock(&clock->lock);
}

void media_clock_flush(struct media_clock *clock)
{
	pthread_mutex_lock(&clock->lock);
	advance(clock);
	clock->written = clock->played;
	if (clock->stop_at != NEVER) {
		clock->started = false;
		clock->stop_at = NEVER;
	}
	pthread_mutex_unlock(&clock->lock);
}

void media_clock_close(struct media_clock *clock)
{
	pthread_mutex_destroy(&clock->lock);
	free(clock);
}

void media_clock_step(int frames)
{
	pthread_once(&once, init);
	pthread_mutex_lock(&step_lock);
	steps += frames;
	pthread_cond_broadcast(&stepped);
	pthread_mutex_unlock(&step_lock);
}

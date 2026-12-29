/*
 * Portions Copyright (C) 2008 The Android Open Source Project, from frameworks/base
 * services/core/java/com/android/server/VibratorService.java at android-security-10.0.0_r75,
 * Apache License 2.0; see licensing/AOSP.md.
 */
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "app_services.h"
#include "device_hooks.h"
#include "vibrator_service.h"

#define NEVER INT64_MAX
#define NS_PER_MS 1000000

enum kind { NOTHING, ONE_SHOT, WAVEFORM, PREBAKED };

static pthread_once_t once = PTHREAD_ONCE_INIT;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t wake;

// AOSP's mCurrentVibration, and its VibrateThread's place in a waveform
static struct {
	enum kind kind;
	struct atl_app *owner;
	int64_t token;
	int64_t duration_ms; // VibrationEffect.getDuration
	int amplitude;       // a one-shot's, as played
	int64_t *timings;
	int *amplitudes;
	int n, repeat;
	bool repeat_plays; // the timings from repeat on last
	int default_amplitude;
	int index;
	int64_t on_ms; // what the motor's last on still lasts
	int segment_amplitude;
	int64_t segment_start_ns;
	int64_t end_ns; // the one-shot's, the prebaked effect's or the waveform segment's
} playing = {.end_ns = NEVER};

// an on longer than the device slot takes plays as pieces
static struct {
	int64_t left_ms;
	int64_t rearm_ns;
	int amplitude;
	int default_amplitude;
} motor = {.rearm_ns = NEVER};

static int64_t now_ns(void)
{
	struct timespec ts;
	clock_gettime(CLOCK_MONOTONIC, &ts);
	return ts.tv_sec * 1000000000LL + ts.tv_nsec;
}

// Java's long addition, which wraps
static int64_t java_add(int64_t a, int64_t b)
{
	return (int64_t)((uint64_t)a + (uint64_t)b);
}

static int64_t after(int64_t now, int64_t ms)
{
	return ms >= (NEVER - now) / NS_PER_MS ? NEVER : now + ms * NS_PER_MS;
}

static void motor_set_amplitude(int amplitude)
{
	if (amplitude == VIBRATOR_SERVICE_DEFAULT_AMPLITUDE)
		amplitude = motor.default_amplitude;
	motor.amplitude = amplitude;
	if (atl_device_vibrator_amplitude_control())
		atl_device_vibrator_set_amplitude(amplitude);
}

// Times run from a device call's return, as VibratorService's postDelayed after doVibratorOn: an on
// may take long (Core Haptics starts its engine in the first one).
static void motor_piece(int64_t ms)
{
	int64_t piece = ms < DEVICE_VIBRATOR_ON_MAX_MS ? ms : DEVICE_VIBRATOR_ON_MAX_MS;
	atl_device_vibrator_on(piece);
	motor.left_ms = ms - piece;
	motor.rearm_ns = motor.left_ms > 0 ? now_ns() + piece * NS_PER_MS : NEVER;
}

/* Copyright (C) 2008 The Android Open Source Project */
static void motor_on(int64_t ms, int amplitude) // doVibratorOn
{
	// on first, then the amplitude: many drivers reset their amplitude when turned on
	motor.default_amplitude = playing.default_amplitude;
	motor_piece(ms);
	motor_set_amplitude(amplitude);
}

static void motor_off(void)
{
	motor.left_ms = 0;
	motor.rearm_ns = NEVER;
	atl_device_vibrator_off();
}

/* Copyright (C) 2008 The Android Open Source Project */
static void stop_playing(void) // doCancelVibrateLocked
{
	free(playing.timings);
	free(playing.amplitudes);
	playing.timings = NULL;
	playing.amplitudes = NULL;
	playing.kind = NOTHING;
	playing.owner = NULL;
	playing.end_ns = NEVER;
	motor_off();
}

/* Copyright (C) 2008 The Android Open Source Project */
static int64_t total_on_ms(int start) // VibrateThread.getTotalOnDuration
{
	int i = start, repeat = playing.repeat;
	int64_t timing = 0;
	while (playing.amplitudes[i] != 0) {
		int64_t t = playing.timings[i++];
		timing = timing > NEVER - t ? NEVER : timing + t;
		if (i >= playing.n) {
			if (repeat >= 0) {
				i = repeat;
				// prevent infinite loop
				repeat = -1;
			} else {
				break;
			}
		}
		if (i == start)
			return 1000;
	}
	return timing;
}

/* Copyright (C) 2008 The Android Open Source Project */
// VibrateThread.playWaveform from its last delay to its next one, or to its end
static void waveform_continue(int64_t now)
{
	if (playing.end_ns != NEVER && playing.segment_amplitude != 0)
		playing.on_ms -= (now - playing.segment_start_ns) / NS_PER_MS;
	for (;;) {
		if (playing.index < playing.n) {
			int amplitude = playing.amplitudes[playing.index];
			int64_t duration = playing.timings[playing.index++];
			if (duration <= 0)
				continue;
			if (amplitude != 0) {
				if (playing.on_ms <= 0) {
					// one on for the whole run: a motor resets at every on, which feels choppy
					playing.on_ms = total_on_ms(playing.index - 1);
					motor_on(playing.on_ms, amplitude);
				} else {
					motor_set_amplitude(amplitude);
				}
			}
			now = now_ns(); // delayLocked's bedtime, after the motor's calls
			playing.segment_amplitude = amplitude;
			playing.segment_start_ns = now;
			playing.end_ns = after(now, duration);
			return;
		} else if (playing.repeat < 0) {
			stop_playing(); // onVibrationFinished
			return;
		} else if (!playing.repeat_plays) {
			// AOSP's thread spins here until a cancel; this one waits for it
			playing.segment_amplitude = 0;
			playing.end_ns = NEVER;
			return;
		} else {
			playing.index = playing.repeat;
		}
	}
}

static void *run(void *arg)
{
	pthread_mutex_lock(&lock);
	for (;;) {
		int64_t now = now_ns();
		if (motor.rearm_ns <= now) {
			motor_piece(motor.left_ms);
			motor_set_amplitude(motor.amplitude);
		} else if (playing.end_ns <= now) {
			if (playing.kind == WAVEFORM)
				waveform_continue(now);
			else
				stop_playing(); // mVibrationEndRunnable
		} else {
			int64_t until = playing.end_ns < motor.rearm_ns ? playing.end_ns : motor.rearm_ns;
			if (until == NEVER) {
				pthread_cond_wait(&wake, &lock);
			} else {
#ifdef __APPLE__
				// Darwin's condition variables wait on no monotonic clock
				int64_t left = until - now;
				struct timespec ts = {left / 1000000000, left % 1000000000};
				pthread_cond_timedwait_relative_np(&wake, &lock, &ts);
#else
				struct timespec ts = {until / 1000000000, until % 1000000000};
				pthread_cond_timedwait(&wake, &lock, &ts);
#endif
			}
		}
	}
	return NULL;
}

static void start_thread(void)
{
	pthread_condattr_t attr;
	pthread_condattr_init(&attr);
#ifndef __APPLE__
	pthread_condattr_setclock(&attr, CLOCK_MONOTONIC);
#endif
	pthread_cond_init(&wake, &attr);
	pthread_condattr_destroy(&attr);
	pthread_t thread;
	if (pthread_create(&thread, NULL, run, NULL))
		fprintf(stderr, "device: no vibrator thread\n");
	else
		pthread_detach(thread);
}

/* Copyright (C) 2008 The Android Open Source Project */
static void start(struct atl_app *owner, int64_t token, const struct vibration *vibration)
{
	playing.owner = owner;
	playing.token = token;
	playing.end_ns = NEVER;
	for (int i = 0; i < vibration->n_effects; i++) { // doVibratorPrebakedEffectLocked
		playing.kind = PREBAKED;
		playing.duration_ms = -1;
		int ms = atl_device_vibrator_perform(vibration->effects[i], vibration->strength);
		if (ms > 0) {
			playing.end_ns = after(now_ns(), ms);
			return;
		}
	}
	if (vibration->n == 0)
		return; // no fallback: AOSP keeps the prebaked one as what plays, with no end

	int n = vibration->n;
	playing.timings = malloc(n * sizeof(*playing.timings));
	playing.amplitudes = malloc(n * sizeof(*playing.amplitudes));
	if (!playing.timings || !playing.amplitudes)
		abort();
	memcpy(playing.timings, vibration->timings, n * sizeof(*playing.timings));
	for (int i = 0; i < n; i++) {
		int amplitude = vibration->amplitudes[i];
		bool resolve = vibration->scaled && amplitude == VIBRATOR_SERVICE_DEFAULT_AMPLITUDE;
		playing.amplitudes[i] = resolve ? vibration->default_amplitude : amplitude;
	}
	playing.n = n;
	playing.repeat = vibration->repeat;
	playing.default_amplitude = vibration->default_amplitude;
	if (vibration->one_shot) {
		playing.kind = ONE_SHOT;
		playing.duration_ms = playing.timings[0];
		playing.amplitude = playing.amplitudes[0];
		motor_on(playing.timings[0], playing.amplitude);
		playing.end_ns = after(now_ns(), playing.timings[0]);
		return;
	}
	playing.kind = WAVEFORM;
	playing.duration_ms = vibration->repeat >= 0 ? NEVER : 0;
	playing.repeat_plays = false;
	for (int i = 0; i < n; i++) {
		if (vibration->repeat < 0)
			playing.duration_ms = java_add(playing.duration_ms, playing.timings[i]);
		else if (i >= vibration->repeat && playing.timings[i] > 0)
			playing.repeat_plays = true;
	}
	playing.index = 0;
	playing.on_ms = 0;
	playing.segment_amplitude = 0;
	waveform_continue(now_ns());
}

static bool repeating(int64_t duration_ms)
{
	return duration_ms == NEVER;
}

static int64_t duration_of(const struct vibration *vibration)
{
	if (vibration->n_effects)
		return -1;
	if (vibration->one_shot)
		return vibration->timings[0];
	if (vibration->repeat >= 0)
		return NEVER;
	int64_t sum = 0;
	for (int i = 0; i < vibration->n; i++)
		sum = java_add(sum, vibration->timings[i]);
	return sum;
}

/* Copyright (C) 2008 The Android Open Source Project */
void vibrator_service_vibrate(struct atl_app *owner, int64_t token, const struct vibration *vibration)
{
	pthread_once(&once, start_thread);
	pthread_mutex_lock(&lock);
	int64_t duration = duration_of(vibration);
	bool keep = vibration->n_effects == 0 && vibration->one_shot && playing.kind == ONE_SHOT
	         && playing.duration_ms >= 0 && playing.duration_ms > duration
	         && vibration->amplitudes[0] == playing.amplitude;
	keep = keep || (!repeating(duration) && playing.kind != NOTHING && repeating(playing.duration_ms));
	keep = keep || atl_app_services_over(owner);
	if (!keep) {
		stop_playing();
		start(owner, token, vibration);
		pthread_cond_signal(&wake);
	}
	pthread_mutex_unlock(&lock);
}

void vibrator_service_cancel(int64_t token)
{
	pthread_mutex_lock(&lock);
	if (playing.kind != NOTHING && playing.token == token)
		stop_playing();
	pthread_mutex_unlock(&lock);
}

void vibrator_service_app_end(struct atl_app *owner)
{
	pthread_mutex_lock(&lock);
	if (playing.kind != NOTHING && playing.owner == owner)
		stop_playing();
	pthread_mutex_unlock(&lock);
}

/* SPDX-License-Identifier: MIT */
#ifndef SHARED_VIBRATOR_SERVICE_H
#define SHARED_VIBRATOR_SERVICE_H

#include <stdbool.h>
#include <stdint.h>

/* The device slot's vibrator for every app, as AOSP's VibratorService: one vibration plays at
 * a time, timed by a thread of the service; a new one stops it unless VibratorService.vibrate's
 * rules keep it. No JNI: SystemVibrator's natives build the vibrations
 * (android_os_SystemVibrator.c). Every call takes any thread. */

#define VIBRATOR_SERVICE_DEFAULT_AMPLITUDE -1 // VibrationEffect.DEFAULT_AMPLITUDE
#define VIBRATOR_SERVICE_EFFECTS 2 // a prebaked effect and the prebaked one it falls back to

struct atl_app;

/* A VibrationEffect to play: prebaked effects, else the timings. */
struct vibration {
	// VibrationEffect.EFFECT_*, tried in turn; the first the device has plays
	int effects[VIBRATOR_SERVICE_EFFECTS];
	int n_effects;
	int strength; // VibrationEffect.EFFECT_STRENGTH_*
	/* With no effect the device has: a VibrationEffect.OneShot (one_shot, n 1) or Waveform, none for
	 * n 0. Amplitudes are 0 (off), 1 to 255 or VIBRATOR_SERVICE_DEFAULT_AMPLITUDE. */
	const int64_t *timings; // ms
	const int *amplitudes;
	int n;
	int repeat; // the index it repeats from, -1: once
	bool one_shot;
	/* AOSP scales a vibration of a kind it knows (haptic feedback, notification, ringtone, alarm) by
	 * its intensity setting: at the default one, its default amplitudes resolve when it starts. */
	bool scaled;
	int default_amplitude; // config_defaultVibrationAmplitude, 1 to 255
};

/* VibratorService.vibrate: plays a copy of vibration for owner (NULL: the system's) under token,
 * unless what plays keeps on: a longer one-shot of the same amplitude while a one-shot comes, or
 * a repeating one while one that doesn't repeat comes. An ended owner's plays nothing. */
void vibrator_service_vibrate(struct atl_app *owner, int64_t token, const struct vibration *vibration);
/* VibratorService.cancelVibrate: stops what plays if it is token's. */
void vibrator_service_cancel(int64_t token);
/* Stops what plays if it is owner's. */
void vibrator_service_app_end(struct atl_app *owner);

#endif

/* SPDX-License-Identifier: MIT */
#ifndef SHARED_MEDIA_VOICES_H
#define SHARED_MEDIA_VOICES_H

#include <stdbool.h>
#include <stdint.h>

#include "src/slots/media.h"

/* The slot's sounds and voices for a backend that mixes them into one stream of its own: the
 * media_sound_* and media_voice_* calls, the 1 MB cap, the mixer. The backend brings a decoder and
 * the output, the three calls at the end. */

#define MEDIA_VOICES_RATE 48000 // the mix's

/* What a decode gives: samples interleaved, malloc'd, one per channel in AudioFormat's order. */
struct media_pcm {
	float *samples;
	uint64_t frames;
	int channels, rate;
};

/* Whether SoundPool takes a file of that shape, and the most frames of it a sound keeps. */
bool media_voices_fit(int rate, int channels);
uint64_t media_voices_cap(int channels);
/* Writes the next frames of every playing voice, summed, to each stride-th sample of left and
 * right (NULL: a mono device); true if any voice played. Takes no lock and allocates nothing.
 * One caller at a time. */
bool media_voices_mix(float *left, float *right, int stride, int frames);
/* Whether a voice plays: not paused, ended or stopped. */
bool media_voices_playing(void);

/* The backend's: runs load(data) on a thread of its own, one load at a time, in order. */
void media_voices_queue(void (*load)(void *data), void *data);
/* The backend's: decodes fd's file, at most media_voices_cap frames of a file media_voices_fit
 * takes; false: samples needs no free. */
bool media_voices_decode(int fd, struct media_pcm *pcm);
/* The backend's: a voice plays or resumed, the output has to run. */
void media_voices_started(void);

#endif

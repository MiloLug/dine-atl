/* SPDX-License-Identifier: MIT */
#include <fcntl.h>
#include <math.h>
#include <sched.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <unistd.h>

#include "media_voices.h"
#include "upcall.h"

// SoundPool.cpp's kDefaultHeapSize (of 16-bit PCM) and kMaxSampleRate
#define CAP_BYTES (1024 * 1024)
#define MAX_RATE 48000
#define MAX_VOICES 128

/* A sound is stereo float frames at the file's rate; a mix resamples each voice by linear
 * interpolation. Voices are static slots, so a mix reads them with no lock and no free under it:
 * busy keeps a mix and a stop apart. */
struct media_sound {
	uint64_t token;
	atomic_int refs; // the load's, the unload's, each voice's
	atomic_bool unloaded;
	int fd; // the file's, opened at the load as AOSP dups it: the app may delete it next
	// set before the load's upcall
	float *frames;
	uint64_t count;
	int rate;
};

enum voice_state { FREE, CLAIMED, PLAYING, ENDED };

struct media_voice {
	_Atomic int state;
	atomic_bool busy, paused;
	_Atomic float left, right, rate;
	_Atomic int loops;
	struct media_sound *sound;
	double at; // under busy: the sound's frame it plays
};

static struct media_voice voices[MAX_VOICES];

static void sound_drop(struct media_sound *sound)
{
	if (atomic_fetch_sub(&sound->refs, 1) != 1)
		return;
	free(sound->frames);
	free(sound);
}

bool media_voices_fit(int rate, int channels)
{
	return rate > 0 && rate <= MAX_RATE && channels >= 1 && channels <= MEDIA_MAX_CHANNELS;
}

uint64_t media_voices_cap(int channels)
{
	return CAP_BYTES / (2 * (uint64_t)channels);
}

// AudioFormat's order, mixed down as an output stream's: the rest goes to both sides
static float *to_stereo(float *pcm, uint64_t count, int channels)
{
	if (channels == 2)
		return pcm;
	float *stereo = malloc((count ? count : 1) * 2 * sizeof(float));
	if (stereo) {
		for (uint64_t i = 0; i < count; i++) {
			const float *in = pcm + i * channels;
			float l = in[0], r = channels > 1 ? in[1] : l;
			if (channels > 2) {
				float rest = 0;
				for (int c = 2; c < channels; c++)
					rest += in[c];
				rest /= channels - 2;
				l = (l + rest) / 2;
				r = (r + rest) / 2;
			}
			stereo[i * 2] = l;
			stereo[i * 2 + 1] = r;
		}
	}
	free(pcm);
	return stereo;
}

static void load(void *data)
{
	struct media_sound *sound = data;
	struct media_pcm pcm;
	bool ok = !atomic_load(&sound->unloaded) && sound->fd >= 0 && media_voices_decode(sound->fd, &pcm);
	if (sound->fd >= 0)
		close(sound->fd);
	if (ok) {
		sound->frames = to_stereo(pcm.samples, pcm.frames, pcm.channels);
		sound->count = pcm.frames;
		sound->rate = pcm.rate;
		ok = sound->frames != NULL;
	}
	atl_upcall_media_sound_loaded(sound->token, ok);
	sound_drop(sound);
}

struct media_sound *media_sound_load(const char *path, uint64_t token)
{
	struct media_sound *sound = calloc(1, sizeof(*sound));
	if (!sound)
		abort();
	sound->fd = open(path, O_RDONLY | O_CLOEXEC);
	sound->token = token;
	atomic_init(&sound->refs, 2);
	media_voices_queue(load, sound);
	return sound;
}

void media_sound_unload(struct media_sound *sound)
{
	atomic_store(&sound->unloaded, true);
	sound_drop(sound);
}

static bool try_take(struct media_voice *voice)
{
	return !atomic_exchange_explicit(&voice->busy, true, memory_order_acquire);
}

static void give(struct media_voice *voice)
{
	atomic_store_explicit(&voice->busy, false, memory_order_release);
}

// under busy: whether it played any frame
static bool mix(struct media_voice *voice, float *left, float *right, int stride, int frames)
{
	const struct media_sound *sound = voice->sound;
	if (!sound->count) {
		atomic_store_explicit(&voice->state, ENDED, memory_order_release);
		return false;
	}
	double step = (double)sound->rate / MEDIA_VOICES_RATE * atomic_load_explicit(&voice->rate, memory_order_relaxed);
	float gain_left = atomic_load_explicit(&voice->left, memory_order_relaxed);
	float gain_right = atomic_load_explicit(&voice->right, memory_order_relaxed);
	double at = voice->at;
	for (int i = 0; i < frames; i++) {
		if (at >= sound->count) {
			int loops = atomic_load_explicit(&voice->loops, memory_order_relaxed);
			while (loops > 0 && !atomic_compare_exchange_weak_explicit(&voice->loops, &loops, loops - 1, memory_order_relaxed, memory_order_relaxed))
				;
			if (loops == 0) {
				atomic_store_explicit(&voice->state, ENDED, memory_order_release);
				break;
			}
			at = fmod(at - sound->count, sound->count);
		}
		uint64_t index = (uint64_t)at;
		uint64_t next = index + 1 < sound->count ? index + 1 : index;
		float part = (float)(at - index);
		const float *a = sound->frames + index * 2, *b = sound->frames + next * 2;
		left[i * stride] += (a[0] + (b[0] - a[0]) * part) * gain_left;
		if (right)
			right[i * stride] += (a[1] + (b[1] - a[1]) * part) * gain_right;
		at += step;
	}
	voice->at = at;
	return true;
}

bool media_voices_mix(float *left, float *right, int stride, int frames)
{
	for (int i = 0; i < frames; i++) {
		left[i * stride] = 0;
		if (right)
			right[i * stride] = 0;
	}
	bool any = false;
	for (int i = 0; i < MAX_VOICES; i++) {
		struct media_voice *voice = &voices[i];
		if (atomic_load_explicit(&voice->state, memory_order_acquire) != PLAYING || atomic_load_explicit(&voice->paused, memory_order_relaxed)
		    || !try_take(voice))
			continue;
		if (atomic_load_explicit(&voice->state, memory_order_acquire) == PLAYING)
			any |= mix(voice, left, right, stride, frames);
		give(voice);
	}
	return any;
}

bool media_voices_playing(void)
{
	for (int i = 0; i < MAX_VOICES; i++) {
		if (atomic_load(&voices[i].state) == PLAYING && !atomic_load(&voices[i].paused))
			return true;
	}
	return false;
}

struct media_voice *media_voice_play(struct media_sound *sound, float left, float right, int loops, float rate)
{
	for (int i = 0; i < MAX_VOICES; i++) {
		struct media_voice *voice = &voices[i];
		int free_state = FREE;
		if (!atomic_compare_exchange_strong(&voice->state, &free_state, CLAIMED))
			continue;
		atomic_fetch_add(&sound->refs, 1);
		voice->sound = sound;
		voice->at = 0;
		atomic_store(&voice->paused, false);
		atomic_store(&voice->left, left);
		atomic_store(&voice->right, right);
		atomic_store(&voice->rate, rate);
		atomic_store(&voice->loops, loops);
		atomic_store_explicit(&voice->state, PLAYING, memory_order_release);
		media_voices_started();
		return voice;
	}
	return NULL;
}

void media_voice_stop(struct media_voice *voice)
{
	while (!try_take(voice))
		sched_yield();
	struct media_sound *sound = voice->sound;
	atomic_store_explicit(&voice->state, FREE, memory_order_release);
	give(voice);
	sound_drop(sound);
}

void media_voice_pause(struct media_voice *voice)
{
	atomic_store(&voice->paused, true);
}

void media_voice_resume(struct media_voice *voice)
{
	atomic_store(&voice->paused, false);
	if (atomic_load(&voice->state) == PLAYING)
		media_voices_started();
}

void media_voice_gain(struct media_voice *voice, float left, float right)
{
	atomic_store(&voice->left, left);
	atomic_store(&voice->right, right);
}

void media_voice_rate(struct media_voice *voice, float rate)
{
	atomic_store(&voice->rate, rate);
}

void media_voice_loops(struct media_voice *voice, int loops)
{
	atomic_store(&voice->loops, loops);
}

bool media_voice_active(struct media_voice *voice)
{
	return atomic_load(&voice->state) == PLAYING;
}

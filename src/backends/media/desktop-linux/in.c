/* SPDX-License-Identifier: MIT */
#include <alsa/asoundlib.h>
#include <errno.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "src/slots/device.h"
#include "src/slots/media.h"

#define DEVICE "default"
#define MIN_LATENCY_US 20000
#define WAIT_SLICE_MS 10 // a wait holds the stream's lock at most this long

/* The device's buffer holds what was captured and not read; a stop moves what it still holds into
 * tail, read before the device's. A stream's calls on its pcm are under its lock. */
struct media_in {
	pthread_mutex_t lock;
	snd_pcm_t *pcm;
	int frame_bytes;
	int capacity;
	char *tail;
	int tail_from, tail_to; // frames
	bool started, broken;
};

static void log_error(const char *what, int err)
{
	fprintf(stderr, "media: desktop-linux %s: %s\n", what, snd_strerror(err));
}

struct media_in *media_in_open(int rate, int channels, enum media_encoding encoding, int buffer_frames)
{
	if (rate <= 0 || channels < 1 || channels > MEDIA_MAX_CHANNELS || buffer_frames <= 0)
		return NULL;
	if (device_access_get(DEVICE_ACCESS_MICROPHONE) != DEVICE_ACCESS_GRANTED)
		return NULL;
	snd_pcm_t *pcm;
	int err = snd_pcm_open(&pcm, DEVICE, SND_PCM_STREAM_CAPTURE, SND_PCM_NONBLOCK);
	if (err < 0) {
		log_error("no input", err);
		return NULL;
	}
	bool is_float = encoding == MEDIA_ENCODING_PCM_FLOAT;
	unsigned latency_us = (unsigned)((uint64_t)buffer_frames * 1000000 / rate);
	err = snd_pcm_set_params(pcm, is_float ? SND_PCM_FORMAT_FLOAT : SND_PCM_FORMAT_S16, SND_PCM_ACCESS_RW_INTERLEAVED, channels, rate, 1,
	                         latency_us > MIN_LATENCY_US ? latency_us : MIN_LATENCY_US);
	if (err < 0) {
		log_error("input parameters", err);
		snd_pcm_close(pcm);
		return NULL;
	}
	struct media_in *in = calloc(1, sizeof(*in));
	if (!in)
		abort();
	pthread_mutex_init(&in->lock, NULL);
	in->pcm = pcm;
	in->frame_bytes = channels * (is_float ? sizeof(float) : sizeof(int16_t));
	in->capacity = buffer_frames;
	in->tail = malloc((size_t)in->capacity * in->frame_bytes);
	if (!in->tail)
		abort();
	return in;
}

// under lock: frames from the device, or 0 when none came
static int read_device(struct media_in *in, void *data, int frames)
{
	if (!in->started || in->broken || frames <= 0)
		return 0;
	snd_pcm_sframes_t n = snd_pcm_readi(in->pcm, data, frames);
	if (n >= 0 || n == -EAGAIN)
		return n > 0 ? (int)n : 0;
	// an overrun loses what the device held, as a full buffer does
	int err = snd_pcm_recover(in->pcm, (int)n, 1);
	if (err >= 0)
		err = snd_pcm_start(in->pcm);
	if (err < 0) {
		log_error("input lost", err);
		in->broken = true;
	}
	return 0;
}

int media_in_read(struct media_in *in, void *data, int frames)
{
	pthread_mutex_lock(&in->lock);
	int n = in->tail_to - in->tail_from < frames ? in->tail_to - in->tail_from : frames;
	memcpy(data, in->tail + (size_t)in->tail_from * in->frame_bytes, (size_t)n * in->frame_bytes);
	in->tail_from += n;
	n += read_device(in, (char *)data + (size_t)n * in->frame_bytes, frames - n);
	pthread_mutex_unlock(&in->lock);
	return n;
}

void media_in_wait(struct media_in *in, int max_ms)
{
	pthread_mutex_lock(&in->lock);
	bool waits = in->started && !in->broken;
	if (waits)
		snd_pcm_wait(in->pcm, max_ms < WAIT_SLICE_MS ? max_ms : WAIT_SLICE_MS);
	pthread_mutex_unlock(&in->lock);
	if (!waits)
		nanosleep(&(struct timespec){.tv_sec = max_ms / 1000, .tv_nsec = (long)(max_ms % 1000) * 1000000}, NULL);
}

void media_in_start(struct media_in *in)
{
	pthread_mutex_lock(&in->lock);
	if (!in->started && !in->broken) {
		int err = snd_pcm_prepare(in->pcm);
		if (err >= 0)
			err = snd_pcm_start(in->pcm);
		if (err < 0) {
			log_error("input start", err);
			in->broken = true;
		}
		in->started = true;
	}
	pthread_mutex_unlock(&in->lock);
}

void media_in_stop(struct media_in *in)
{
	pthread_mutex_lock(&in->lock);
	if (in->started) {
		int unread = in->tail_to - in->tail_from;
		memmove(in->tail, in->tail + (size_t)in->tail_from * in->frame_bytes, (size_t)unread * in->frame_bytes);
		in->tail_from = 0;
		in->tail_to = unread;
		in->tail_to += read_device(in, in->tail + (size_t)unread * in->frame_bytes, in->capacity - unread);
		if (!in->broken)
			snd_pcm_drop(in->pcm);
		in->started = false;
	}
	pthread_mutex_unlock(&in->lock);
}

void media_in_close(struct media_in *in)
{
	snd_pcm_close(in->pcm);
	pthread_mutex_destroy(&in->lock);
	free(in->tail);
	free(in);
}

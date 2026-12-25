/* SPDX-License-Identifier: MIT */
#include <alsa/asoundlib.h>
#include <errno.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "src/shared/media_hooks.h"
#include "src/shared/upcall.h"
#include "src/slots/media.h"

#define DEVICE "default"
#define LATENCY_US 50000 // the device's queue
#define FEED_MS 5        // the feeder's look at the device, at most this far apart
#define FALLBACK_RATE 48000

/* Played counts frames fed to the device, as AOSP's mixer position; media_out_timestamp gives the
 * frame heard. Pacing writes on heard frames deadlocks: pulse's queue includes its sink's latency
 * and waits for a prebuffer a small ring can't fill. A stream's calls on its pcm are under its lock. */
struct media_out {
	pthread_mutex_t lock;
	pthread_cond_t changed; // to the feeder: a call changed what it feeds
	pthread_cond_t advanced; // to a waiter: played grew, or a flush made room
	pthread_t feeder;
	snd_pcm_t *pcm;
	int channels;
	int sample_bytes;
	bool is_float;
	int capacity;
	char *ring;
	float *mix;
	int mix_frames;
	uint64_t written, played; // played: fed to the device
	bool started, holding, closing, broken;
	bool can_pause, device_paused;
	uint64_t hold_at; // while holding: the feeder stops here
	int rate;
	struct timespec credited; // once broken: played grows on this clock
	float left, right;
};

static void log_error(const char *what, int err)
{
	fprintf(stderr, "media: desktop-linux %s: %s\n", what, snd_strerror(err));
}

// under lock: a device it can't recover plays nothing more; its stream plays on the monotonic
// clock, silent, as none's
static void lose_device(struct media_out *out, int err)
{
	log_error("output lost", err);
	out->broken = true;
	clock_gettime(CLOCK_MONOTONIC, &out->credited);
}

// under lock
static void credit(struct media_out *out)
{
	struct timespec now;
	clock_gettime(CLOCK_MONOTONIC, &now);
	int64_t ns = (now.tv_sec - out->credited.tv_sec) * 1000000000LL + (now.tv_nsec - out->credited.tv_nsec);
	uint64_t frames = (uint64_t)(ns * out->rate / 1000000000LL);
	if (!out->started || frames == 0) {
		if (!out->started)
			out->credited = now;
		return;
	}
	out->credited.tv_nsec += (long)(frames * 1000000000LL / out->rate);
	out->credited.tv_sec += out->credited.tv_nsec / 1000000000L;
	out->credited.tv_nsec %= 1000000000L;
	uint64_t limit = out->holding ? out->hold_at : out->written;
	out->played = out->played + frames < limit ? out->played + frames : limit;
	pthread_cond_broadcast(&out->advanced);
}

// under lock
static void drop_device(struct media_out *out)
{
	if (!out->broken) {
		snd_pcm_drop(out->pcm);
		snd_pcm_prepare(out->pcm);
	}
	out->device_paused = false;
}

static float sample_at(struct media_out *out, uint64_t frame, int channel)
{
	const char *at = out->ring + ((frame % out->capacity) * out->channels + channel) * out->sample_bytes;
	if (out->is_float) {
		float f;
		memcpy(&f, at, sizeof(f));
		return f;
	}
	int16_t s;
	memcpy(&s, at, sizeof(s));
	return s / 32768.0f;
}

static float clamp(float x)
{
	return x < -1 ? -1 : x > 1 ? 1 : x;
}

// AudioFormat's order: front left, front right, then the rest, which both sides share
static void mix_frames(struct media_out *out, uint64_t from, int frames)
{
	for (int i = 0; i < frames; i++) {
		float l = sample_at(out, from + i, 0);
		float r = out->channels > 1 ? sample_at(out, from + i, 1) : l;
		if (out->channels > 2) {
			float rest = 0;
			for (int c = 2; c < out->channels; c++)
				rest += sample_at(out, from + i, c);
			rest /= out->channels - 2;
			l = (l + rest) / 2;
			r = (r + rest) / 2;
		}
		out->mix[2 * i] = clamp(l * out->left);
		out->mix[2 * i + 1] = clamp(r * out->right);
	}
}

// under lock: as much as the device takes now
static void feed(struct media_out *out)
{
	uint64_t limit = out->holding ? out->hold_at : out->written;
	while (!out->broken && out->played < limit) {
		snd_pcm_sframes_t room = snd_pcm_avail_update(out->pcm);
		if (room < 0) {
			int err = snd_pcm_recover(out->pcm, (int)room, 1);
			if (err < 0)
				lose_device(out, err);
			continue;
		}
		int n = limit - out->played < (uint64_t)room ? (int)(limit - out->played) : (int)room;
		if (n > out->mix_frames)
			n = out->mix_frames;
		if (n <= 0)
			return;
		mix_frames(out, out->played, n);
		snd_pcm_sframes_t took = snd_pcm_writei(out->pcm, out->mix, n);
		if (took == -EAGAIN)
			return;
		if (took < 0) {
			int err = snd_pcm_recover(out->pcm, (int)took, 1);
			if (err < 0)
				lose_device(out, err);
			continue;
		}
		out->played += took;
		pthread_cond_broadcast(&out->advanced);
#ifdef ATL_TEST_HOOKS
		atl_upcall_media_rendered(took);
#endif
	}
}

static void *feeder(void *arg)
{
	struct media_out *out = arg;
	pthread_mutex_lock(&out->lock);
	while (!out->closing) {
		if (out->started)
			feed(out);
		// frames the device had no room for: look again soon
		uint64_t limit = out->holding ? out->hold_at : out->written;
		if (out->started && !out->broken && out->played < limit) {
			struct timespec until;
			clock_gettime(CLOCK_REALTIME, &until);
			until.tv_nsec += FEED_MS * 1000000L;
			if (until.tv_nsec >= 1000000000L) {
				until.tv_sec++;
				until.tv_nsec -= 1000000000L;
			}
			pthread_cond_timedwait(&out->changed, &out->lock, &until);
		} else {
			pthread_cond_wait(&out->changed, &out->lock);
		}
	}
	pthread_mutex_unlock(&out->lock);
	return NULL;
}

struct media_out *media_out_open(int rate, int channels, enum media_encoding encoding, int buffer_frames)
{
	if (rate <= 0 || channels < 1 || channels > MEDIA_MAX_CHANNELS || buffer_frames <= 0)
		return NULL;
	snd_pcm_t *pcm;
	int err = snd_pcm_open(&pcm, DEVICE, SND_PCM_STREAM_PLAYBACK, SND_PCM_NONBLOCK);
	if (err < 0) {
		log_error("open", err);
		return NULL;
	}
	// started by the first frames: a ring smaller than ALSA's buffer never fills it
	snd_pcm_hw_params_t *hw;
	snd_pcm_hw_params_alloca(&hw);
	snd_pcm_sw_params_t *sw;
	snd_pcm_sw_params_alloca(&sw);
	if ((err = snd_pcm_set_params(pcm, SND_PCM_FORMAT_FLOAT, SND_PCM_ACCESS_RW_INTERLEAVED, 2, rate, 1, LATENCY_US)) < 0 ||
	    (err = snd_pcm_hw_params_current(pcm, hw)) < 0 || (err = snd_pcm_sw_params_current(pcm, sw)) < 0 ||
	    (err = snd_pcm_sw_params_set_start_threshold(pcm, sw, 1)) < 0 || (err = snd_pcm_sw_params(pcm, sw)) < 0) {
		log_error("set params", err);
		snd_pcm_close(pcm);
		return NULL;
	}
	struct media_out *out = calloc(1, sizeof(*out));
	if (!out)
		abort();
	out->pcm = pcm;
	out->rate = rate;
	out->can_pause = snd_pcm_hw_params_can_pause(hw);
	out->channels = channels;
	out->is_float = encoding == MEDIA_ENCODING_PCM_FLOAT;
	out->sample_bytes = out->is_float ? 4 : 2;
	out->capacity = buffer_frames;
	out->ring = malloc((size_t)buffer_frames * channels * out->sample_bytes);
	out->mix_frames = rate / 50 > 0 ? rate / 50 : 1;
	out->mix = malloc((size_t)out->mix_frames * 2 * sizeof(float));
	if (!out->ring || !out->mix)
		abort();
	out->left = out->right = 1;
	pthread_mutex_init(&out->lock, NULL);
	pthread_condattr_t attr;
	pthread_condattr_init(&attr);
	pthread_cond_init(&out->changed, &attr);
	pthread_condattr_setclock(&attr, CLOCK_MONOTONIC);
	pthread_cond_init(&out->advanced, &attr);
	pthread_condattr_destroy(&attr);
	if (pthread_create(&out->feeder, NULL, feeder, out))
		abort();
	return out;
}

// the feeder moves frames on into ALSA's buffer as it frees: the ring needs no room for a period
int media_out_frames(struct media_out *out)
{
	return out->capacity;
}

int media_out_write(struct media_out *out, const void *data, int frames)
{
	pthread_mutex_lock(&out->lock);
	if (out->broken)
		credit(out);
	uint64_t room = out->capacity - (out->written - out->played);
	int n = frames < 0 ? 0 : (uint64_t)frames < room ? frames : (int)room;
	size_t frame_bytes = (size_t)out->channels * out->sample_bytes;
	for (int i = 0; i < n;) {
		uint64_t at = (out->written + i) % out->capacity;
		int run = out->capacity - at < (uint64_t)(n - i) ? (int)(out->capacity - at) : n - i;
		memcpy(out->ring + at * frame_bytes, (const char *)data + i * frame_bytes, run * frame_bytes);
		i += run;
	}
	out->written += n;
	if (n > 0)
		pthread_cond_signal(&out->changed);
	pthread_mutex_unlock(&out->lock);
	return n;
}

void media_out_wait(struct media_out *out, int max_ms)
{
	pthread_mutex_lock(&out->lock);
	if (out->broken)
		credit(out);
	if (out->written - out->played >= (uint64_t)out->capacity) {
		struct timespec until;
		clock_gettime(CLOCK_MONOTONIC, &until);
		until.tv_sec += max_ms / 1000;
		until.tv_nsec += (max_ms % 1000) * 1000000L;
		if (until.tv_nsec >= 1000000000L) {
			until.tv_sec++;
			until.tv_nsec -= 1000000000L;
		}
		pthread_cond_timedwait(&out->advanced, &out->lock, &until);
	}
	pthread_mutex_unlock(&out->lock);
}

uint64_t media_out_played(struct media_out *out)
{
	pthread_mutex_lock(&out->lock);
	if (out->broken)
		credit(out);
	uint64_t played = out->played;
	pthread_mutex_unlock(&out->lock);
	return played;
}

bool media_out_timestamp(struct media_out *out, uint64_t *frame, int64_t *time_ns)
{
	pthread_mutex_lock(&out->lock);
	if (out->broken)
		credit(out);
	// snd_pcm_status's delay reads 0 on a paused hw device and its htstamp is CLOCK_REALTIME by
	// default; snd_pcm_delay answers in every state it can, an error is an empty queue
	snd_pcm_sframes_t queued = 0;
	if (out->broken || snd_pcm_delay(out->pcm, &queued) < 0 || queued < 0)
		queued = 0;
	struct timespec now;
	clock_gettime(CLOCK_MONOTONIC, &now);
	bool heard = (uint64_t)queued <= out->played;
	*frame = heard ? out->played - queued : 0;
	*time_ns = now.tv_sec * 1000000000LL + now.tv_nsec;
	pthread_mutex_unlock(&out->lock);
	return heard;
}

void media_out_start(struct media_out *out)
{
	pthread_mutex_lock(&out->lock);
	if (out->broken && !out->started)
		clock_gettime(CLOCK_MONOTONIC, &out->credited);
	out->started = true;
	out->holding = false;
	if (out->device_paused && snd_pcm_pause(out->pcm, 0) < 0)
		drop_device(out);
	out->device_paused = false;
	pthread_cond_signal(&out->changed);
	pthread_mutex_unlock(&out->lock);
}

void media_out_pause(struct media_out *out)
{
	pthread_mutex_lock(&out->lock);
	// a device that can't pause plays out its queue, which already counts as played
	if (out->started) {
		if (out->broken)
			credit(out);
		else if (out->can_pause && snd_pcm_state(out->pcm) == SND_PCM_STATE_RUNNING && snd_pcm_pause(out->pcm, 1) >= 0)
			out->device_paused = true;
		out->started = false;
	}
	pthread_mutex_unlock(&out->lock);
}

void media_out_stop(struct media_out *out)
{
	pthread_mutex_lock(&out->lock);
	if (out->started && !out->holding) {
		out->holding = true;
		out->hold_at = out->written;
	}
	pthread_mutex_unlock(&out->lock);
}

void media_out_flush(struct media_out *out)
{
	pthread_mutex_lock(&out->lock);
	drop_device(out);
	out->written = out->played;
	if (out->holding)
		out->hold_at = out->written;
	pthread_cond_broadcast(&out->advanced);
	pthread_mutex_unlock(&out->lock);
}

void media_out_gain(struct media_out *out, float left, float right)
{
	pthread_mutex_lock(&out->lock);
	out->left = left;
	out->right = right;
	pthread_mutex_unlock(&out->lock);
}

void media_out_close(struct media_out *out)
{
	pthread_mutex_lock(&out->lock);
	out->closing = true;
	pthread_cond_signal(&out->changed);
	pthread_mutex_unlock(&out->lock);
	pthread_join(out->feeder, NULL);
	snd_pcm_drop(out->pcm);
	snd_pcm_close(out->pcm);
	pthread_cond_destroy(&out->changed);
	pthread_cond_destroy(&out->advanced);
	pthread_mutex_destroy(&out->lock);
	free(out->ring);
	free(out->mix);
	free(out);
}

static int device_rate = FALLBACK_RATE;

// the rate the device runs at, asked once
static void ask_rate(void)
{
	snd_pcm_t *pcm;
	if (snd_pcm_open(&pcm, DEVICE, SND_PCM_STREAM_PLAYBACK, SND_PCM_NONBLOCK) < 0)
		return;
	snd_pcm_hw_params_t *params;
	snd_pcm_hw_params_alloca(&params);
	unsigned rate = FALLBACK_RATE;
	if (snd_pcm_hw_params_any(pcm, params) >= 0 && snd_pcm_hw_params_set_rate_resample(pcm, params, 0) >= 0 &&
	    snd_pcm_hw_params_set_rate_near(pcm, params, &rate, NULL) >= 0)
		device_rate = rate;
	snd_pcm_close(pcm);
}

int media_out_rate(void)
{
	static pthread_once_t once = PTHREAD_ONCE_INIT;
	pthread_once(&once, ask_rate);
	return device_rate;
}

int media_out_frames_per_buffer(void)
{
	return media_out_rate() / 100;
}

#ifdef ATL_TEST_HOOKS
int atl_test_media_device_pass(int frames)
{
	return 0;
}
#endif

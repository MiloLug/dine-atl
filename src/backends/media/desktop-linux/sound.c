/* SPDX-License-Identifier: MIT */
#include <gst/app/gstappsink.h>
#include <gst/audio/audio-format.h>
#include <gst/gst.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "src/shared/media_voices.h"
#include "src/slots/media.h"

#define PASS_FRAMES (MEDIA_VOICES_RATE / 100)
#define PASS_NS (1000000000LL / 100)
// the stream runs on, silent, this long after the last voice: a new one starts with a gap and, on
// WSL, a crackle
#ifndef SOUND_IDLE_MS
#define SOUND_IDLE_MS 10000
#endif
// a decode that gives no frame for this long is over: wavparse pushes empty buffers without end for a
// file cut before its data
#ifndef DECODE_STALL_MS
#define DECODE_STALL_MS 5000
#endif
// with no device, the next try to open it
#define REOPEN_MS 1000
#define DECODE_POLL_MS 50

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t started = PTHREAD_COND_INITIALIZER;

static int64_t now_ms(void)
{
	struct timespec now;
	clock_gettime(CLOCK_MONOTONIC, &now);
	return now.tv_sec * 1000LL + now.tv_nsec / 1000000;
}

// one stream for every voice, until SOUND_IDLE_MS without any
static void play_voices(void)
{
	float mix[2 * PASS_FRAMES];
	struct media_out *out = NULL;
	int64_t open_at = now_ms();
	for (int64_t last = now_ms(); now_ms() - last < SOUND_IDLE_MS;) {
		if (!out && now_ms() >= open_at) {
			out = media_out_open(MEDIA_VOICES_RATE, 2, MEDIA_ENCODING_PCM_FLOAT, PASS_FRAMES);
			if (out)
				media_out_start(out);
			open_at = now_ms() + REOPEN_MS;
		}
		if (media_voices_mix(mix, mix + 1, 2, PASS_FRAMES))
			last = now_ms();
		if (!out) {
			// no device: the voices still end on time
			nanosleep(&(struct timespec){0, PASS_NS}, NULL);
			continue;
		}
		for (int wrote = 0; wrote < PASS_FRAMES;) {
			wrote += media_out_write(out, mix + 2 * wrote, PASS_FRAMES - wrote);
			if (wrote < PASS_FRAMES)
				media_out_wait(out, 10);
		}
	}
	if (out)
		media_out_close(out);
}

static void *player(void *arg)
{
	for (;;) {
		pthread_mutex_lock(&lock);
		while (!media_voices_playing())
			pthread_cond_wait(&started, &lock);
		pthread_mutex_unlock(&lock);
		play_voices();
	}
	return NULL;
}

static void start_player(void)
{
	pthread_t thread;
	if (pthread_create(&thread, NULL, player, NULL))
		abort();
	pthread_detach(thread);
}

void media_voices_started(void)
{
	static pthread_once_t once = PTHREAD_ONCE_INIT;
	pthread_once(&once, start_player);
	pthread_mutex_lock(&lock);
	pthread_cond_signal(&started);
	pthread_mutex_unlock(&lock);
}

struct load {
	void (*run)(void *data);
	void *data;
};

static void run_load(gpointer data, gpointer user_data)
{
	struct load *load = data;
	load->run(load->data);
	free(load);
}

void media_voices_queue(void (*run)(void *data), void *data)
{
	static gsize pool;
	if (g_once_init_enter(&pool))
		g_once_init_leave(&pool, (gsize)g_thread_pool_new(run_load, NULL, 1, FALSE, NULL));
	struct load *load = malloc(sizeof(*load));
	if (!load)
		abort();
	*load = (struct load){run, data};
	g_thread_pool_push((GThreadPool *)pool, load, NULL);
}

// adds sample's frames to pcm, whose shape the first one sets; false: SoundPool doesn't take it
static bool append(struct media_pcm *pcm, GstSample *sample)
{
	GstStructure *shape = gst_caps_get_structure(gst_sample_get_caps(sample), 0);
	int rate, channels;
	if (!gst_structure_get_int(shape, "rate", &rate) || !gst_structure_get_int(shape, "channels", &channels))
		return false;
	if (!pcm->samples) {
		if (!media_voices_fit(rate, channels))
			return false;
		pcm->rate = rate;
		pcm->channels = channels;
		pcm->samples = malloc(media_voices_cap(channels) * channels * sizeof(float));
		if (!pcm->samples)
			return false;
	}
	GstMapInfo map;
	if (rate != pcm->rate || channels != pcm->channels || !gst_buffer_map(gst_sample_get_buffer(sample), &map, GST_MAP_READ))
		return false;
	size_t frame_bytes = channels * sizeof(float);
	uint64_t frames = map.size / frame_bytes, room = media_voices_cap(channels) - pcm->frames;
	if (frames > room)
		frames = room;
	memcpy(pcm->samples + pcm->frames * channels, map.data, frames * frame_bytes);
	pcm->frames += frames;
	gst_buffer_unmap(gst_sample_get_buffer(sample), &map);
	return true;
}

static bool failed(GstElement *pipeline)
{
	GstBus *bus = gst_element_get_bus(pipeline);
	GstMessage *message = gst_bus_pop_filtered(bus, GST_MESSAGE_ERROR);
	gst_object_unref(bus);
	if (!message)
		return false;
	GError *error;
	gst_message_parse_error(message, &error, NULL);
	fprintf(stderr, "media: desktop-linux sound decode: %s\n", error->message);
	g_error_free(error);
	gst_message_unref(message);
	return true;
}

bool media_voices_decode(int fd, struct media_pcm *pcm)
{
	*pcm = (struct media_pcm){0};
	GError *error = NULL;
	GstElement *pipeline = NULL;
	if (gst_init_check(NULL, NULL, &error))
		pipeline = gst_parse_launch("filesrc name=file ! decodebin caps=audio/x-raw expose-all-streams=false ! audioconvert"
		                            " ! appsink name=pcm sync=false max-buffers=8 caps=audio/x-raw,layout=interleaved,format=" GST_AUDIO_NE(F32),
		                            &error);
	if (error) {
		fprintf(stderr, "media: desktop-linux GStreamer: %s\n", error->message);
		g_error_free(error);
		if (pipeline)
			gst_object_unref(pipeline);
		return false;
	}
	GstElement *file = gst_bin_get_by_name(GST_BIN(pipeline), "file");
	GstElement *sink = gst_bin_get_by_name(GST_BIN(pipeline), "pcm");
	char path[32];
	snprintf(path, sizeof(path), "/proc/self/fd/%d", fd);
	g_object_set(file, "location", path, NULL);
	bool going = gst_element_set_state(pipeline, GST_STATE_PLAYING) != GST_STATE_CHANGE_FAILURE;
	uint64_t frames = 0;
	int64_t grew = now_ms();
	while (going && now_ms() - grew < DECODE_STALL_MS && (!pcm->samples || pcm->frames < media_voices_cap(pcm->channels))) {
		GstSample *sample = gst_app_sink_try_pull_sample(GST_APP_SINK(sink), DECODE_POLL_MS * GST_MSECOND);
		if (sample) {
			going = append(pcm, sample);
			gst_sample_unref(sample);
			if (pcm->frames > frames) {
				frames = pcm->frames;
				grew = now_ms();
			}
		} else {
			going = !failed(pipeline) && !gst_app_sink_is_eos(GST_APP_SINK(sink));
		}
	}
	gst_element_set_state(pipeline, GST_STATE_NULL);
	gst_object_unref(file);
	gst_object_unref(sink);
	gst_object_unref(pipeline);
	// a file that breaks off plays up to there
	if (pcm->frames > 0)
		return true;
	free(pcm->samples);
	return false;
}

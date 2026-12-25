/* SPDX-License-Identifier: MIT */
/* gtk's sounds on a fake output stream: GStreamer's decode of a wav and an ogg to the last frame, the
 * 1 MB cap, refused files; every voice in one stream, which stays open between sounds, closes once idle
 * and opens again; voices that end on time with no device. */

#include <gst/gst.h>
#include <math.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "src/shared/media_voices.h"
#include "src/shared/upcall.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		fprintf(stderr, "FAIL: %s\n", what);
	}
}

static void sleep_ms(int ms)
{
	nanosleep(&(struct timespec){ms / 1000, ms % 1000 * 1000000L}, NULL);
}

static int64_t now_ms(void)
{
	struct timespec now;
	clock_gettime(CLOCK_MONOTONIC, &now);
	return now.tv_sec * 1000LL + now.tv_nsec / 1000000;
}

// the fake stream takes a third of a pass at a time, paced as a device, and keeps what it got
struct media_out {
	int unused;
};
#define LOG_FRAMES (MEDIA_VOICES_RATE * 10)
static struct media_out fake;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static float logged[2 * LOG_FRAMES];
static int n_logged;
static atomic_int opens, closes;
static atomic_bool no_device;

struct media_out *media_out_open(int rate, int channels, enum media_encoding encoding, int buffer_frames)
{
	opens++;
	check(rate == MEDIA_VOICES_RATE && channels == 2 && encoding == MEDIA_ENCODING_PCM_FLOAT, "the stream has the mix's shape");
	if (no_device)
		closes++;
	return no_device ? NULL : &fake;
}

void media_out_start(struct media_out *out)
{
}

int media_out_write(struct media_out *out, const void *data, int frames)
{
	int n = frames < 160 ? frames : 160;
	pthread_mutex_lock(&lock);
	int kept = n < LOG_FRAMES - n_logged ? n : LOG_FRAMES - n_logged;
	memcpy(logged + 2 * n_logged, data, kept * 2 * sizeof(float));
	n_logged += kept;
	pthread_mutex_unlock(&lock);
	return n;
}

void media_out_wait(struct media_out *out, int max_ms)
{
	sleep_ms(3);
}

void media_out_close(struct media_out *out)
{
	closes++;
}

static atomic_int loads, last_ok;

void atl_upcall_media_sound_loaded(uint64_t token, bool ok)
{
	last_ok = ok;
	loads++;
}

static struct media_sound *load(const char *path, bool *ok)
{
	int before = loads;
	struct media_sound *sound = media_sound_load(path, 1);
	for (int64_t since = now_ms(); loads == before && now_ms() - since < 15000;)
		sleep_ms(2);
	check(loads == before + 1, "a load ends once");
	*ok = last_ok;
	return sound;
}

static void put(FILE *file, unsigned value, int bytes)
{
	for (int i = 0; i < bytes; i++)
		fputc(value >> (8 * i) & 0xff, file);
}

// a 16-bit wav; frame i is i % 1000 + 1 in every channel, negative in odd ones
static void wav(const char *path, int frames, int channels, int rate)
{
	FILE *file = fopen(path, "wb");
	fwrite("RIFF", 1, 4, file);
	put(file, 36 + frames * channels * 2, 4);
	fwrite("WAVEfmt ", 1, 8, file);
	put(file, 16, 4);
	put(file, 1, 2);
	put(file, channels, 2);
	put(file, rate, 4);
	put(file, rate * channels * 2, 4);
	put(file, channels * 2, 2);
	put(file, 16, 2);
	fwrite("data", 1, 4, file);
	put(file, frames * channels * 2, 4);
	for (int i = 0; i < frames; i++) {
		for (int c = 0; c < channels; c++)
			put(file, (c % 2 ? -1 : 1) * (i % 1000 + 1), 2);
	}
	fclose(file);
}

static void clear(void)
{
	pthread_mutex_lock(&lock);
	n_logged = 0;
	pthread_mutex_unlock(&lock);
}

static void ended(struct media_voice *voice)
{
	for (int64_t since = now_ms(); media_voice_active(voice) && now_ms() - since < 9000;)
		sleep_ms(2);
	check(!media_voice_active(voice), "the voice ends");
	media_voice_stop(voice);
	sleep_ms(30);
}

// the first and last frames heard, and how many from one to the other
static int span(int *first)
{
	int last = -1;
	*first = -1;
	for (int i = 0; i < n_logged; i++) {
		if (logged[2 * i] != 0 || logged[2 * i + 1] != 0) {
			if (*first < 0)
				*first = i;
			last = i;
		}
	}
	return *first < 0 ? 0 : last - *first + 1;
}

static void close_idle(void)
{
	for (int64_t since = now_ms(); closes < opens && now_ms() - since < 3000;)
		sleep_ms(5);
	sleep_ms(20);
}

static void decodes(const char *path)
{
	bool ok;
	wav(path, 2500, 2, MEDIA_VOICES_RATE);
	struct media_sound *sound = load(path, &ok);
	check(ok, "a wav loads");
	unlink(path);
	clear();
	struct media_voice *voice = media_voice_play(sound, 1, 0.5f, 0, 1);
	ended(voice);
	int first, n = span(&first);
	check(n == 2500, "a wav plays from its first frame to its last");
	bool same = first >= 0;
	for (int i = 0; same && i < n; i++) {
		float want = (i % 1000 + 1) / 32768.0f;
		same = fabsf(logged[2 * (first + i)] - want) < 1e-6f && fabsf(logged[2 * (first + i) + 1] + want / 2) < 1e-6f;
	}
	check(same, "each frame as decoded, left at 1 and right at 0.5");

	clear();
	voice = media_voice_play(sound, 1, 1, 1, 1);
	ended(voice);
	check(span(&first) == 5000, "a loop follows with no gap");
	media_sound_unload(sound);

	sound = load(BLIP_OGG, &ok);
	check(ok, "an ogg loads");
	clear();
	voice = media_voice_play(sound, 1, 1, 0, 1);
	ended(voice);
	n = span(&first);
	// 0.25 s, its fade's last frames near 0
	check(n > MEDIA_VOICES_RATE * 24 / 100 && n <= MEDIA_VOICES_RATE * 25 / 100 + 2, "an ogg plays its whole quarter second");
	media_sound_unload(sound);
}

static size_t read_all(const char *path, char *bytes, size_t room)
{
	FILE *file = fopen(path, "rb");
	size_t n = fread(bytes, 1, room, file);
	fclose(file);
	return n;
}

// BLIP_OGG chained to an ogg of another shape, which the decode stops at with an error
static void chained(const char *path)
{
	char *launch = g_strdup_printf("audiotestsrc num-buffers=10 ! audio/x-raw,rate=22050,channels=1 ! audioconvert ! vorbisenc"
	                               " ! oggmux ! filesink location=%s", path);
	GstElement *made = gst_parse_launch(launch, NULL);
	g_free(launch);
	gst_element_set_state(made, GST_STATE_PLAYING);
	GstBus *bus = gst_element_get_bus(made);
	gst_message_unref(gst_bus_timed_pop_filtered(bus, GST_CLOCK_TIME_NONE, GST_MESSAGE_EOS | GST_MESSAGE_ERROR));
	gst_object_unref(bus);
	gst_element_set_state(made, GST_STATE_NULL);
	gst_object_unref(made);

	static char bytes[1 << 16];
	size_t n = read_all(BLIP_OGG, bytes, sizeof(bytes));
	n += read_all(path, bytes + n, sizeof(bytes) - n);
	FILE *file = fopen(path, "wb");
	fwrite(bytes, 1, n, file);
	fclose(file);
	bool ok;
	media_sound_unload(load(path, &ok));
	check(ok, "a file that breaks off plays up to there");
	unlink(path);
}

static void limits(const char *path)
{
	bool ok;
	wav(path, 300000, 2, MEDIA_VOICES_RATE);
	struct media_sound *sound = load(path, &ok);
	check(ok, "a file over 1 MB loads");
	clear();
	struct media_voice *voice = media_voice_play(sound, 1, 1, 0, 2);
	ended(voice);
	int first;
	int n = span(&first);
	check(n >= 131070 && n <= 131072, "cut at 1 MB, played at twice its speed");
	media_sound_unload(sound);

	wav(path, 100, 2, 96000);
	media_sound_unload(load(path, &ok));
	check(!ok, "96000 Hz is refused");
	FILE *file = fopen(path, "wb");
	fputs("not a sound, only some text that no decoder takes", file);
	fclose(file);
	media_sound_unload(load(path, &ok));
	check(!ok, "a file that is no sound fails");
	wav(path, 0, 2, MEDIA_VOICES_RATE);
	file = fopen(path, "r+b");
	fseek(file, 36, SEEK_SET);
	fwrite("LIST", 1, 4, file);
	put(file, 26, 4);
	fclose(file);
	media_sound_unload(load(path, &ok));
	check(!ok, "a wav cut before its data fails");
	fclose(fopen(path, "wb"));
	media_sound_unload(load(path, &ok));
	check(!ok, "an empty file fails");
	unlink(path);
	media_sound_unload(load(path, &ok));
	check(!ok, "a missing file fails");
	chained(path);
}

static void stream(const char *path)
{
	bool ok;
	wav(path, 960, 2, MEDIA_VOICES_RATE);
	struct media_sound *sound = load(path, &ok);
	close_idle();
	check(closes == opens, "an idle stream closes");
	int before = opens;
	struct media_voice *a = media_voice_play(sound, 1, 1, -1, 1), *b = media_voice_play(sound, 1, 1, 0, 1);
	ended(b);
	media_voice_stop(a);
	sleep_ms(100);
	ended(media_voice_play(sound, 1, 1, 0, 1));
	check(opens == before + 1, "voices together and one soon after share one stream");
	close_idle();
	check(closes == opens, "it closes once idle");
	ended(media_voice_play(sound, 1, 1, 0, 1));
	check(opens == before + 2, "a later voice opens a new one");
	close_idle();

	struct media_voice *voice;
	no_device = true;
	int64_t since = now_ms();
	ended(media_voice_play(sound, 1, 1, 9, 1));
	int64_t took = now_ms() - since;
	check(took > 150 && took < 2000, "with no device a voice still ends on time");
	close_idle();
	voice = media_voice_play(sound, 1, 1, -1, 1);
	sleep_ms(200);
	no_device = false;
	clear();
	sleep_ms(1200);
	check(n_logged > 0, "a device that comes back is opened under a playing voice");
	media_voice_stop(voice);
	close_idle();
	media_sound_unload(sound);
	unlink(path);
}

int main(void)
{
	char path[] = "/tmp/desktop-sound-XXXXXX";
	close(mkstemp(path));
	decodes(path);
	limits(path);
	stream(path);
	return failures != 0;
}

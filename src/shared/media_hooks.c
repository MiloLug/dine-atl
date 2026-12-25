/* SPDX-License-Identifier: MIT */
// for asprintf
#define _GNU_SOURCE

#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "media_clock.h"
#include "media_hooks.h"
#include "upcall.h"

enum sink { OFF, REALTIME, STEPPED };

static pthread_once_t once = PTHREAD_ONCE_INIT;
static enum sink start_sink;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static enum sink sink; // under lock, as the sink's streams
static struct media_clock **streams;
static int n_streams, cap_streams;
static _Atomic uint64_t rendered;
static atomic_int latency;
static atomic_int session = -1;

#define SINK_RATE 48000
#define SINK_FRAME_BYTES 4 // a sink sound's file taken as 16-bit stereo

struct sink_sound {
	struct sink_sound *next; // under lock, as the rest
	bool stepped;
	uint64_t frames;
	uint64_t token;
	bool loading; // stepped: until the next step
};

struct sink_voice {
	struct sink_voice *next; // under lock, as the rest
	bool stepped;
	uint64_t frames;
	double at; // frames into the current play of the sound
	int loops;
	float rate;
	bool paused, ended;
	int64_t since_ns; // real-time: the clock reading at's last advance
};

struct sink_player {
	struct sink_player *next; // under lock, as the rest
	uint64_t token;
	bool stepped;
	uint64_t frames;
	double at;
	float speed, left, right;
	bool playing, loop;
	bool ended; // and no seek since: a start goes back to the start
	int64_t since_ns; // real-time: the clock reading at's last advance
};

static struct sink_sound *sink_sounds;
static struct sink_voice *sink_voices;
static struct sink_player *sink_players;
static pthread_cond_t players_changed = PTHREAD_COND_INITIALIZER; // with lock

static void read_env(void)
{
	const char *env = getenv("ATL_TEST_MEDIA_SINK");
	start_sink = env && !strcmp(env, "realtime") ? REALTIME : OFF;
	pthread_mutex_lock(&lock);
	sink = start_sink;
	pthread_mutex_unlock(&lock);
}

static enum sink sink_now(void)
{
	pthread_once(&once, read_env);
	pthread_mutex_lock(&lock);
	enum sink now = sink;
	pthread_mutex_unlock(&lock);
	return now;
}

static struct media_clock *test_stream(struct media_out *out)
{
	struct media_clock *found = NULL;
	pthread_mutex_lock(&lock);
	for (int i = 0; i < n_streams && !found; i++) {
		if (streams[i] == (struct media_clock *)out)
			found = streams[i];
	}
	pthread_mutex_unlock(&lock);
	return found;
}

struct media_out *atl_media_out_open(int rate, int channels, enum media_encoding encoding, int buffer_frames)
{
	enum sink now = sink_now();
	if (now == OFF)
		return media_out_open(rate, channels, encoding, buffer_frames);
	struct media_clock *clock = media_clock_open(now == STEPPED ? MEDIA_CLOCK_STEPPED : MEDIA_CLOCK_REAL, rate, buffer_frames);
	pthread_mutex_lock(&lock);
	if (n_streams == cap_streams) {
		cap_streams = cap_streams ? 2 * cap_streams : 8;
		streams = realloc(streams, cap_streams * sizeof(*streams));
		if (!streams)
			abort();
	}
	streams[n_streams++] = clock;
	pthread_mutex_unlock(&lock);
	return (struct media_out *)clock;
}

int atl_media_out_frames(struct media_out *out)
{
	struct media_clock *clock = test_stream(out);
	return clock ? media_clock_frames(clock) : media_out_frames(out);
}

int atl_media_out_write(struct media_out *out, const void *data, int frames)
{
	struct media_clock *clock = test_stream(out);
	return clock ? media_clock_write(clock, frames) : media_out_write(out, data, frames);
}

void atl_media_out_wait(struct media_out *out, int max_ms)
{
	struct media_clock *clock = test_stream(out);
	if (clock)
		media_clock_wait(clock, max_ms);
	else
		media_out_wait(out, max_ms);
}

uint64_t atl_media_out_played(struct media_out *out)
{
	struct media_clock *clock = test_stream(out);
	return clock ? media_clock_played(clock) : media_out_played(out);
}

bool atl_media_out_timestamp(struct media_out *out, uint64_t *frame, int64_t *time_ns)
{
	struct media_clock *clock = test_stream(out);
	if (!clock)
		return media_out_timestamp(out, frame, time_ns);
	media_clock_timestamp(clock, frame, time_ns);
	uint64_t queued = atomic_load(&latency);
	if (*frame < queued)
		return false;
	*frame -= queued;
	return true;
}

void atl_media_out_start(struct media_out *out)
{
	struct media_clock *clock = test_stream(out);
	if (clock)
		media_clock_start(clock);
	else
		media_out_start(out);
}

void atl_media_out_pause(struct media_out *out)
{
	struct media_clock *clock = test_stream(out);
	if (clock)
		media_clock_pause(clock);
	else
		media_out_pause(out);
}

void atl_media_out_stop(struct media_out *out)
{
	struct media_clock *clock = test_stream(out);
	if (clock)
		media_clock_stop(clock);
	else
		media_out_stop(out);
}

void atl_media_out_flush(struct media_out *out)
{
	struct media_clock *clock = test_stream(out);
	if (clock)
		media_clock_flush(clock);
	else
		media_out_flush(out);
}

void atl_media_out_gain(struct media_out *out, float left, float right)
{
	if (!test_stream(out))
		media_out_gain(out, left, right);
}

void atl_media_out_close(struct media_out *out)
{
	struct media_clock *clock = NULL;
	pthread_mutex_lock(&lock);
	for (int i = 0; i < n_streams; i++) {
		if (streams[i] == (struct media_clock *)out) {
			clock = streams[i];
			streams[i] = streams[--n_streams];
			break;
		}
	}
	pthread_mutex_unlock(&lock);
	if (clock)
		media_clock_close(clock);
	else
		media_out_close(out);
}

int atl_media_out_rate(void)
{
	return sink_now() == OFF ? media_out_rate() : 48000;
}

int atl_media_out_frames_per_buffer(void)
{
	return sink_now() == OFF ? media_out_frames_per_buffer() : 256;
}

static int64_t now_ns(void)
{
	struct timespec ts;
	clock_gettime(CLOCK_MONOTONIC, &ts);
	return (int64_t)ts.tv_sec * 1000000000 + ts.tv_nsec;
}

// under lock: plays frames more, ending or looping at the sound's end
static void voice_play_frames(struct sink_voice *voice, double frames)
{
	if (voice->ended || voice->paused)
		return;
	voice->at += frames * voice->rate;
	while (voice->at >= voice->frames) {
		if (!voice->loops || !voice->frames) {
			voice->ended = true;
			return;
		}
		if (voice->loops > 0)
			voice->loops--;
		voice->at -= voice->frames;
	}
}

// under lock: a real-time voice played up to now
static void voice_advance(struct sink_voice *voice)
{
	if (voice->stepped)
		return;
	int64_t now = now_ns();
	voice_play_frames(voice, (now - voice->since_ns) * (double)SINK_RATE / 1e9);
	voice->since_ns = now;
}

// under lock
static struct sink_sound *test_sound(struct media_sound *sound)
{
	for (struct sink_sound *s = sink_sounds; s; s = s->next) {
		if (s == (struct sink_sound *)sound)
			return s;
	}
	return NULL;
}

// under lock
static struct sink_voice *test_voice(struct media_voice *voice)
{
	for (struct sink_voice *v = sink_voices; v; v = v->next) {
		if (v == (struct sink_voice *)voice)
			return v;
	}
	return NULL;
}

// a sink sound's or player's frames; false for an empty file or none
static bool file_frames(const char *path, uint64_t *frames)
{
	long size = 0;
	FILE *file = fopen(path, "rb");
	if (file) {
		if (!fseek(file, 0, SEEK_END))
			size = ftell(file);
		fclose(file);
	}
	*frames = size > 0 ? (uint64_t)size / SINK_FRAME_BYTES : 0;
	return size > 0;
}

struct media_sound *atl_media_sound_load(const char *path, uint64_t token)
{
	enum sink now = sink_now();
	if (now == OFF)
		return media_sound_load(path, token);
	struct sink_sound *sound = calloc(1, sizeof(*sound));
	if (!sound)
		abort();
	bool ok = file_frames(path, &sound->frames);
	sound->stepped = now == STEPPED;
	sound->token = token;
	sound->loading = sound->stepped && ok;
	pthread_mutex_lock(&lock);
	sound->next = sink_sounds;
	sink_sounds = sound;
	pthread_mutex_unlock(&lock);
	if (!sound->loading)
		atl_upcall_media_sound_loaded(token, ok);
	return (struct media_sound *)sound;
}

void atl_media_sound_unload(struct media_sound *sound)
{
	struct sink_sound *found = NULL;
	pthread_mutex_lock(&lock);
	for (struct sink_sound **at = &sink_sounds; *at; at = &(*at)->next) {
		if (*at == (struct sink_sound *)sound) {
			found = *at;
			*at = found->next;
			break;
		}
	}
	pthread_mutex_unlock(&lock);
	if (found)
		free(found);
	else
		media_sound_unload(sound);
}

struct media_voice *atl_media_voice_play(struct media_sound *sound, float left, float right, int loops, float rate)
{
	pthread_mutex_lock(&lock);
	struct sink_sound *test = test_sound(sound);
	struct sink_voice *voice = NULL;
	if (test) {
		voice = calloc(1, sizeof(*voice));
		if (!voice)
			abort();
		*voice = (struct sink_voice){.stepped = test->stepped, .frames = test->frames, .loops = loops, .rate = rate,
		                             .ended = !test->frames, .since_ns = now_ns()};
		voice->next = sink_voices;
		sink_voices = voice;
	}
	pthread_mutex_unlock(&lock);
	return test ? (struct media_voice *)voice : media_voice_play(sound, left, right, loops, rate);
}

void atl_media_voice_stop(struct media_voice *voice)
{
	struct sink_voice *found = NULL;
	pthread_mutex_lock(&lock);
	for (struct sink_voice **at = &sink_voices; *at; at = &(*at)->next) {
		if (*at == (struct sink_voice *)voice) {
			found = *at;
			*at = found->next;
			break;
		}
	}
	pthread_mutex_unlock(&lock);
	if (found)
		free(found);
	else
		media_voice_stop(voice);
}

void atl_media_voice_pause(struct media_voice *voice)
{
	pthread_mutex_lock(&lock);
	struct sink_voice *test = test_voice(voice);
	if (test) {
		voice_advance(test);
		test->paused = true;
	}
	pthread_mutex_unlock(&lock);
	if (!test)
		media_voice_pause(voice);
}

void atl_media_voice_resume(struct media_voice *voice)
{
	pthread_mutex_lock(&lock);
	struct sink_voice *test = test_voice(voice);
	if (test) {
		test->paused = false;
		test->since_ns = now_ns();
	}
	pthread_mutex_unlock(&lock);
	if (!test)
		media_voice_resume(voice);
}

void atl_media_voice_gain(struct media_voice *voice, float left, float right)
{
	pthread_mutex_lock(&lock);
	struct sink_voice *test = test_voice(voice);
	pthread_mutex_unlock(&lock);
	if (!test)
		media_voice_gain(voice, left, right);
}

void atl_media_voice_rate(struct media_voice *voice, float rate)
{
	pthread_mutex_lock(&lock);
	struct sink_voice *test = test_voice(voice);
	if (test) {
		voice_advance(test);
		test->rate = rate;
	}
	pthread_mutex_unlock(&lock);
	if (!test)
		media_voice_rate(voice, rate);
}

void atl_media_voice_loops(struct media_voice *voice, int loops)
{
	pthread_mutex_lock(&lock);
	struct sink_voice *test = test_voice(voice);
	if (test) {
		voice_advance(test);
		test->loops = loops;
	}
	pthread_mutex_unlock(&lock);
	if (!test)
		media_voice_loops(voice, loops);
}

bool atl_media_voice_active(struct media_voice *voice)
{
	pthread_mutex_lock(&lock);
	struct sink_voice *test = test_voice(voice);
	bool active = false;
	if (test) {
		voice_advance(test);
		active = !test->ended;
	}
	pthread_mutex_unlock(&lock);
	return test ? active : media_voice_active(voice);
}

// under lock
static struct sink_player *test_player(struct media_player *player)
{
	for (struct sink_player *p = sink_players; p; p = p->next) {
		if (p == (struct sink_player *)player)
			return p;
	}
	return NULL;
}

// under lock: plays frames more, as far as its end, which tell_end tells once
static void player_play_frames(struct sink_player *player, double frames)
{
	if (!player->playing)
		return;
	player->at += frames * player->speed;
	if (player->at < player->frames)
		return;
	if (player->loop && player->frames)
		player->at -= (double)player->frames * (uint64_t)(player->at / player->frames);
	else
		player->at = player->frames;
}

// under lock, and the upcall too: no seek or start gets between the end and its COMPLETED
static void tell_end(struct sink_player *player)
{
	if (!player->playing || player->loop || player->at < player->frames)
		return;
	player->playing = false;
	player->ended = true;
	atl_upcall_media_player(player->token, MEDIA_PLAYER_COMPLETED, 0, 0);
}

// under lock: a real-time player played up to now
static void player_advance(struct sink_player *player)
{
	if (player->stepped)
		return;
	int64_t now = now_ns();
	player_play_frames(player, (now - player->since_ns) * (double)SINK_RATE / 1e9);
	player->since_ns = now;
}

// the real-time players' ends, which nothing else would notice
static void *players_run(void *arg)
{
	pthread_mutex_lock(&lock);
	for (;;) {
		int64_t wait_ns = -1;
		for (struct sink_player *player = sink_players; player; player = player->next) {
			if (player->stepped)
				continue;
			player_advance(player);
			tell_end(player);
			if (player->playing && !player->loop) {
				int64_t left = (int64_t)((player->frames - player->at) / player->speed * 1e9 / SINK_RATE) + 1;
				if (wait_ns < 0 || left < wait_ns)
					wait_ns = left;
			}
		}
		if (wait_ns < 0) {
			pthread_cond_wait(&players_changed, &lock);
		} else {
			struct timespec until;
			clock_gettime(CLOCK_REALTIME, &until);
			wait_ns += until.tv_nsec;
			until.tv_sec += wait_ns / 1000000000;
			until.tv_nsec = wait_ns % 1000000000;
			pthread_cond_timedwait(&players_changed, &lock, &until);
		}
	}
	return NULL;
}

struct media_player *atl_media_player_open(uint64_t token, const struct media_player_source *source)
{
	static bool runs; // under lock
	enum sink now = sink_now();
	if (now == OFF)
		return media_player_open(token, source);
	struct sink_player *player = calloc(1, sizeof(*player));
	if (!player)
		abort();
	bool ok = file_frames(source->path, &player->frames);
	int duration = (int)(player->frames * 1000 / SINK_RATE);
	player->token = token;
	player->stepped = now == STEPPED;
	player->speed = player->left = player->right = 1;
	pthread_mutex_lock(&lock);
	player->next = sink_players;
	sink_players = player;
	pthread_t thread;
	if (!player->stepped && !runs && !pthread_create(&thread, NULL, players_run, NULL)) {
		pthread_detach(thread);
		runs = true;
	}
	pthread_mutex_unlock(&lock);
	if (ok)
		atl_upcall_media_player(token, MEDIA_PLAYER_PREPARED, duration, 0);
	else
		atl_upcall_media_player(token, MEDIA_PLAYER_ERROR, MEDIA_PLAYER_ERROR_UNKNOWN, MEDIA_PLAYER_ERROR_IO);
	return (struct media_player *)player;
}

void atl_media_player_start(struct media_player *player)
{
	pthread_mutex_lock(&lock);
	struct sink_player *test = test_player(player);
	if (test && !test->playing) {
		if (test->ended)
			test->at = 0;
		test->ended = false;
		test->playing = true;
		test->since_ns = now_ns();
		pthread_cond_signal(&players_changed);
	}
	pthread_mutex_unlock(&lock);
	if (!test)
		media_player_start(player);
}

void atl_media_player_pause(struct media_player *player)
{
	pthread_mutex_lock(&lock);
	struct sink_player *test = test_player(player);
	if (test) {
		player_advance(test);
		test->playing = false;
		pthread_cond_signal(&players_changed);
	}
	pthread_mutex_unlock(&lock);
	if (!test)
		media_player_pause(player);
}

void atl_media_player_seek(struct media_player *player, int ms, enum media_player_seek_mode mode)
{
	pthread_mutex_lock(&lock);
	struct sink_player *test = test_player(player);
	if (test) {
		player_advance(test);
		test->at = (double)ms * SINK_RATE / 1000;
		test->ended = false;
		atl_upcall_media_player(test->token, MEDIA_PLAYER_SEEKED, 0, 0);
		pthread_cond_signal(&players_changed);
	}
	pthread_mutex_unlock(&lock);
	if (!test)
		media_player_seek(player, ms, mode);
}

void atl_media_player_loop(struct media_player *player, bool loop)
{
	pthread_mutex_lock(&lock);
	struct sink_player *test = test_player(player);
	if (test) {
		player_advance(test);
		test->loop = loop;
		pthread_cond_signal(&players_changed);
	}
	pthread_mutex_unlock(&lock);
	if (!test)
		media_player_loop(player, loop);
}

void atl_media_player_gain(struct media_player *player, float left, float right)
{
	pthread_mutex_lock(&lock);
	struct sink_player *test = test_player(player);
	if (test) {
		test->left = left;
		test->right = right;
	}
	pthread_mutex_unlock(&lock);
	if (!test)
		media_player_gain(player, left, right);
}

bool atl_media_player_speed(struct media_player *player, float speed)
{
	pthread_mutex_lock(&lock);
	struct sink_player *test = test_player(player);
	if (test) {
		player_advance(test);
		test->speed = speed;
		pthread_cond_signal(&players_changed);
	}
	pthread_mutex_unlock(&lock);
	return test ? true : media_player_speed(player, speed);
}

int atl_media_player_position(struct media_player *player)
{
	pthread_mutex_lock(&lock);
	struct sink_player *test = test_player(player);
	int ms = 0;
	if (test) {
		player_advance(test);
		ms = (int)(test->at * 1000 / SINK_RATE);
	}
	pthread_mutex_unlock(&lock);
	return test ? ms : media_player_position(player);
}

void atl_media_player_close(struct media_player *player)
{
	struct sink_player *found = NULL;
	pthread_mutex_lock(&lock);
	for (struct sink_player **at = &sink_players; *at; at = &(*at)->next) {
		if (*at == (struct sink_player *)player) {
			found = *at;
			*at = found->next;
			break;
		}
	}
	pthread_mutex_unlock(&lock);
	if (found)
		free(found);
	else
		media_player_close(player);
}

// the test microphone's streams: rings of captured frames in the stream's encoding
struct sink_in {
	struct sink_in *next; // under lock, as the rest
	int channels;
	bool is_float, started;
	uint64_t capacity, written, read;
	char *ring;
};

static struct sink_in *sink_ins;
static pthread_cond_t captured = PTHREAD_COND_INITIALIZER; // with lock

// under lock
static struct sink_in *test_in(struct media_in *in)
{
	for (struct sink_in *test = sink_ins; test; test = test->next) {
		if (test == (struct sink_in *)in)
			return test;
	}
	return NULL;
}

static size_t in_frame_bytes(const struct sink_in *test)
{
	return (size_t)test->channels * (test->is_float ? sizeof(float) : sizeof(int16_t));
}

struct media_in *atl_media_in_open(int rate, int channels, enum media_encoding encoding, int buffer_frames)
{
	if (sink_now() != STEPPED)
		return media_in_open(rate, channels, encoding, buffer_frames);
	struct sink_in *test = calloc(1, sizeof(*test));
	if (!test)
		abort();
	test->channels = channels;
	test->is_float = encoding == MEDIA_ENCODING_PCM_FLOAT;
	test->capacity = buffer_frames;
	test->ring = malloc(test->capacity * in_frame_bytes(test));
	if (!test->ring)
		abort();
	pthread_mutex_lock(&lock);
	test->next = sink_ins;
	sink_ins = test;
	pthread_mutex_unlock(&lock);
	return (struct media_in *)test;
}

int atl_media_in_read(struct media_in *in, void *data, int frames)
{
	pthread_mutex_lock(&lock);
	struct sink_in *test = test_in(in);
	int n = 0;
	if (test) {
		size_t bytes = in_frame_bytes(test);
		for (; n < frames && test->read < test->written; n++, test->read++)
			memcpy((char *)data + n * bytes, test->ring + (test->read % test->capacity) * bytes, bytes);
	}
	pthread_mutex_unlock(&lock);
	return test ? n : media_in_read(in, data, frames);
}

void atl_media_in_wait(struct media_in *in, int max_ms)
{
	pthread_mutex_lock(&lock);
	struct sink_in *test = test_in(in);
	if (test && test->read == test->written) {
		struct timespec until;
		clock_gettime(CLOCK_REALTIME, &until);
		until.tv_sec += max_ms / 1000;
		until.tv_nsec += (long)(max_ms % 1000) * 1000000;
		if (until.tv_nsec >= 1000000000) {
			until.tv_sec++;
			until.tv_nsec -= 1000000000;
		}
		pthread_cond_timedwait(&captured, &lock, &until);
	}
	pthread_mutex_unlock(&lock);
	if (!test)
		media_in_wait(in, max_ms);
}

static void in_started(struct media_in *in, bool started)
{
	pthread_mutex_lock(&lock);
	struct sink_in *test = test_in(in);
	if (test)
		test->started = started;
	pthread_mutex_unlock(&lock);
	if (test)
		return;
	if (started)
		media_in_start(in);
	else
		media_in_stop(in);
}

void atl_media_in_start(struct media_in *in)
{
	in_started(in, true);
}

void atl_media_in_stop(struct media_in *in)
{
	in_started(in, false);
}

void atl_media_in_close(struct media_in *in)
{
	pthread_mutex_lock(&lock);
	struct sink_in *test = NULL;
	for (struct sink_in **at = &sink_ins; *at; at = &(*at)->next) {
		if (*at == (struct sink_in *)in) {
			test = *at;
			*at = test->next;
			break;
		}
	}
	pthread_mutex_unlock(&lock);
	if (!test) {
		media_in_close(in);
		return;
	}
	free(test->ring);
	free(test);
}

void atl_test_media_microphone(const int16_t *samples, int count)
{
	pthread_mutex_lock(&lock);
	for (struct sink_in *test = sink_ins; test; test = test->next) {
		if (!test->started)
			continue;
		size_t bytes = in_frame_bytes(test);
		for (int frame = 0; frame < count / test->channels && test->written - test->read < test->capacity; frame++) {
			char *to = test->ring + (test->written++ % test->capacity) * bytes;
			for (int channel = 0; channel < test->channels; channel++) {
				int16_t sample = samples[frame * test->channels + channel];
				if (test->is_float)
					((float *)to)[channel] = sample / 32768.0f;
				else
					((int16_t *)to)[channel] = sample;
			}
		}
	}
	pthread_cond_broadcast(&captured);
	pthread_mutex_unlock(&lock);
}

void atl_test_media_take_sink(void)
{
	pthread_once(&once, read_env);
	pthread_mutex_lock(&lock);
	sink = STEPPED;
	pthread_mutex_unlock(&lock);
}

void atl_test_media_release_sink(void)
{
	pthread_once(&once, read_env);
	pthread_mutex_lock(&lock);
	sink = start_sink;
	pthread_mutex_unlock(&lock);
	atomic_store(&latency, 0);
}

void atl_test_media_step(int frames)
{
	// the upcall runs outside lock: it takes the service's
	for (bool found = true; found;) {
		found = false;
		uint64_t token;
		pthread_mutex_lock(&lock);
		for (struct sink_sound *sound = sink_sounds; sound && !found; sound = sound->next) {
			if (sound->loading) {
				sound->loading = false;
				token = sound->token;
				found = true;
			}
		}
		pthread_mutex_unlock(&lock);
		if (found)
			atl_upcall_media_sound_loaded(token, true);
	}
	media_clock_step(frames);
	pthread_mutex_lock(&lock);
	for (struct sink_voice *voice = sink_voices; voice; voice = voice->next) {
		if (voice->stepped)
			voice_play_frames(voice, frames > 0 ? frames : 0);
	}
	for (struct sink_player *player = sink_players; player; player = player->next) {
		if (player->stepped) {
			player_play_frames(player, frames > 0 ? frames : 0);
			tell_end(player);
		}
	}
	pthread_mutex_unlock(&lock);
}

int atl_test_media_open_streams(void)
{
	pthread_mutex_lock(&lock);
	int open = n_streams;
	pthread_mutex_unlock(&lock);
	return open;
}

int atl_test_media_playing_voices(void)
{
	int playing = 0;
	pthread_mutex_lock(&lock);
	for (struct sink_voice *voice = sink_voices; voice; voice = voice->next) {
		voice_advance(voice);
		playing += !voice->ended && !voice->paused;
	}
	pthread_mutex_unlock(&lock);
	return playing;
}

bool atl_test_media_player_gain(float *left, float *right)
{
	pthread_mutex_lock(&lock);
	bool open = sink_players != NULL;
	if (open) {
		*left = sink_players->left;
		*right = sink_players->right;
	}
	pthread_mutex_unlock(&lock);
	return open;
}

int atl_test_media_playing_players(void)
{
	int playing = 0;
	pthread_mutex_lock(&lock);
	for (struct sink_player *player = sink_players; player; player = player->next)
		playing += player->playing;
	pthread_mutex_unlock(&lock);
	return playing;
}

void atl_test_media_latency(int frames)
{
	atomic_store(&latency, frames > 0 ? frames : 0);
}

void atl_upcall_media_rendered(uint64_t frames)
{
	atomic_fetch_add_explicit(&rendered, frames, memory_order_relaxed);
}

uint64_t atl_test_media_rendered_frames(void)
{
	return atomic_load_explicit(&rendered, memory_order_relaxed);
}

static atomic_int session_sets;

void atl_media_session_set(enum media_session_policy policy, bool recording)
{
	atomic_fetch_add(&session_sets, 1);
	atomic_store(&session, (int)policy + (recording ? 4 : 0));
	media_session_set(policy, recording);
}

int atl_test_media_session(void)
{
	return atomic_load(&session);
}

int atl_test_media_session_sets(void)
{
	return atomic_load(&session_sets);
}

static atomic_int activation = -1;

enum media_session_take atl_media_session_try(enum media_session_policy policy, bool recording)
{
	int answer = atomic_load(&activation);
	if (answer < 0)
		return media_session_try(policy, recording);
	if (answer != MEDIA_SESSION_KEPT)
		atl_upcall_media_interruption(false, answer == MEDIA_SESSION_NONE);
	return answer;
}

void atl_test_media_activation(int answer)
{
	atomic_store(&activation, answer);
}

struct sink_speech {
	struct sink_speech *next; // under lock, as the rest
	void *owner;
	bool stepped;
	uint64_t utterance; // 0: it says nothing
	char *last;
};

static struct sink_speech *sink_speeches;

// under lock
static struct sink_speech *test_speech(struct media_speech *speech)
{
	for (struct sink_speech *s = sink_speeches; s; s = s->next) {
		if (s == (struct sink_speech *)speech)
			return s;
	}
	return NULL;
}

// under lock
static struct sink_speech *speech_of(void *owner)
{
	for (struct sink_speech *s = sink_speeches; s; s = s->next) {
		if (s->owner == owner)
			return s;
	}
	return NULL;
}

struct media_speech *atl_media_speech_open(void *owner, struct media_speech_voice **voices, int *n_voices)
{
	enum sink now = sink_now();
	if (now == OFF)
		return media_speech_open(owner, voices, n_voices);
	static const char *const LANGUAGES[] = {"en-US", "en-GB", "de-DE"};
	int n = sizeof(LANGUAGES) / sizeof(*LANGUAGES);
	struct sink_speech *test = calloc(1, sizeof(*test));
	struct media_speech_voice *list = calloc(n, sizeof(*list));
	if (!test || !list)
		abort();
	for (int i = 0; i < n; i++) {
		if (asprintf(&list[i].id, "test-%s", LANGUAGES[i]) < 0 || !(list[i].language = strdup(LANGUAGES[i])))
			abort();
		list[i].quality = 300; // Voice.QUALITY_NORMAL
		list[i].preferred = true;
	}
	*voices = list;
	*n_voices = n;
	test->owner = owner;
	test->stepped = now == STEPPED;
	pthread_mutex_lock(&lock);
	test->next = sink_speeches;
	sink_speeches = test;
	pthread_mutex_unlock(&lock);
	return (struct media_speech *)test;
}

bool atl_media_speech_say(struct media_speech *speech, uint64_t utterance, const char *text, const struct media_speech_params *params)
{
	pthread_mutex_lock(&lock);
	struct sink_speech *test = test_speech(speech);
	bool stepped = test && test->stepped;
	void *owner = test ? test->owner : NULL;
	if (test) {
		free(test->last);
		if (asprintf(&test->last, "%s %d %d %.2f %s", params->voice, params->rate, params->pitch, params->volume, text) < 0)
			abort();
		test->utterance = stepped ? utterance : 0;
	}
	pthread_mutex_unlock(&lock);
	if (!test)
		return media_speech_say(speech, utterance, text, params);
	atl_upcall_media_speech(owner, utterance, MEDIA_SPEECH_STARTED);
	if (!stepped)
		atl_upcall_media_speech(owner, utterance, MEDIA_SPEECH_DONE);
	return true;
}

void atl_media_speech_stop(struct media_speech *speech)
{
	pthread_mutex_lock(&lock);
	struct sink_speech *test = test_speech(speech);
	if (test)
		test->utterance = 0;
	pthread_mutex_unlock(&lock);
	if (!test)
		media_speech_stop(speech);
}

bool atl_media_speech_alive(struct media_speech *speech)
{
	pthread_mutex_lock(&lock);
	struct sink_speech *test = test_speech(speech);
	pthread_mutex_unlock(&lock);
	return test || media_speech_alive(speech);
}

void atl_media_speech_close(struct media_speech *speech)
{
	pthread_mutex_lock(&lock);
	struct sink_speech *test = NULL;
	for (struct sink_speech **at = &sink_speeches; *at; at = &(*at)->next) {
		if (*at == (struct sink_speech *)speech) {
			test = *at;
			*at = test->next;
			break;
		}
	}
	pthread_mutex_unlock(&lock);
	if (!test) {
		media_speech_close(speech);
		return;
	}
	free(test->last);
	free(test);
}

bool atl_test_media_speech_end(void *owner, bool ok)
{
	pthread_mutex_lock(&lock);
	struct sink_speech *test = speech_of(owner);
	uint64_t utterance = test ? test->utterance : 0;
	if (test)
		test->utterance = 0;
	pthread_mutex_unlock(&lock);
	// outside lock: the upcall takes the service's
	if (utterance)
		atl_upcall_media_speech(owner, utterance, ok ? MEDIA_SPEECH_DONE : MEDIA_SPEECH_FAILED);
	return utterance != 0;
}

char *atl_test_media_speech_last(void *owner)
{
	pthread_mutex_lock(&lock);
	struct sink_speech *test = speech_of(owner);
	char *last = test && test->last ? strdup(test->last) : NULL;
	pthread_mutex_unlock(&lock);
	return last;
}

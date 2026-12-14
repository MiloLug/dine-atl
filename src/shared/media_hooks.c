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

static struct sink_sound *sink_sounds;
static struct sink_voice *sink_voices;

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

struct media_sound *atl_media_sound_load(const char *path, uint64_t token)
{
	enum sink now = sink_now();
	if (now == OFF)
		return media_sound_load(path, token);
	struct sink_sound *sound = calloc(1, sizeof(*sound));
	if (!sound)
		abort();
	long size = 0;
	FILE *file = fopen(path, "rb");
	if (file) {
		if (!fseek(file, 0, SEEK_END))
			size = ftell(file);
		fclose(file);
	}
	bool ok = size > 0;
	sound->frames = ok ? (uint64_t)size / SINK_FRAME_BYTES : 0;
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
	pthread_mutex_unlock(&lock);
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

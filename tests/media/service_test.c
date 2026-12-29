/* SPDX-License-Identifier: MIT */
/* The shared media service on a fake backend whose streams play only stepped frames and log the
 * first sample of each frame written: AudioTrack.cpp's blocking write (waits only while started,
 * a pause, a stop, a release or the app's end returns it), writers taking turns, a static track's
 * feeder with its loops, place and stop, gain and duck, flush, recorders, sounds and voices, and an
 * app's end racing a blocked writer. The fake counts calls on a closed stream and overlapping calls
 * on one stream; its sound unload calls an upcall, which hangs a service holding its lock. Main loops
 * are a queue the test runs, so a load's end comes as SoundPool's natives get it. */

#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "src/slots/loop.h"
#include "src/shared/media_clock.h"
#include "src/shared/media_service.h"
#include "src/shared/upcall.h"
#include "tests/shared/services_over.h"

static int failures;

static void check(bool ok, const char *what)
{
	if (!ok) {
		failures++;
		printf("FAIL: %s\n", what);
	}
}

static void sleep_ms(int ms)
{
	struct timespec ts = {ms / 1000, (ms % 1000) * 1000000L};
	nanosleep(&ts, NULL);
}

static char apps[16];
#define APP(i) ((struct atl_app *)&apps[i])

static atomic_int overlaps, after_close;

#define LOG_FRAMES 8192
struct media_out {
	struct media_clock *clock;
	int channels;
	bool closed;
	atomic_int busy, waiting;
	short log[LOG_FRAMES];
	int logged;
	int flush_mark; // logged at the last flush
	int starts, stops, flushes, closes;
	float left, right;
};
static struct media_out *last_out;
static int opens;

static struct media_track *held;  // dropped at the release's unlock, before the stream closes
static bool flushed; // by that release: its next unlock is the handle's

int __real_pthread_mutex_unlock(pthread_mutex_t *mutex);

int __wrap_pthread_mutex_unlock(pthread_mutex_t *mutex)
{
	int result = __real_pthread_mutex_unlock(mutex);
	if (flushed) {
		flushed = false;
		media_service_track_drop(held);
	}
	return result;
}

// the fake's streams, tracks and sounds stay allocated on purpose
const char *__asan_default_options(void)
{
	return "detect_leaks=0";
}

static void enter(struct media_out *out)
{
	if (atomic_fetch_add(&out->busy, 1))
		overlaps++;
	if (out->closed)
		after_close++;
}

static void leave(struct media_out *out)
{
	atomic_fetch_sub(&out->busy, 1);
}

struct media_out *media_out_open(int rate, int channels, enum media_encoding encoding, int buffer_frames)
{
	struct media_out *out = calloc(1, sizeof(*out)); // never freed: a call after its close stays safe to count
	out->clock = media_clock_open(MEDIA_CLOCK_STEPPED, rate, buffer_frames);
	out->channels = channels;
	out->left = out->right = 1;
	last_out = out;
	opens++;
	return out;
}

int media_out_frames(struct media_out *out)
{
	return media_clock_frames(out->clock);
}

int media_out_write(struct media_out *out, const void *data, int frames)
{
	enter(out);
	int n = out->closed ? 0 : media_clock_write(out->clock, frames);
	const short *samples = data;
	for (int i = 0; i < n && out->logged < LOG_FRAMES; i++)
		out->log[out->logged++] = samples[i * out->channels];
	leave(out);
	return n;
}

void media_out_wait(struct media_out *out, int max_ms)
{
	out->waiting++;
	if (out->closed)
		after_close++;
	else
		media_clock_wait(out->clock, max_ms);
	out->waiting--;
}

uint64_t media_out_played(struct media_out *out)
{
	enter(out);
	uint64_t played = out->closed ? 0 : media_clock_played(out->clock);
	leave(out);
	return played;
}

bool media_out_timestamp(struct media_out *out, uint64_t *frame, int64_t *time_ns)
{
	enter(out);
	if (!out->closed)
		media_clock_timestamp(out->clock, frame, time_ns);
	leave(out);
	return !out->closed;
}

void media_out_start(struct media_out *out)
{
	enter(out);
	out->starts++;
	if (!out->closed)
		media_clock_start(out->clock);
	leave(out);
}

void media_out_pause(struct media_out *out)
{
	enter(out);
	if (!out->closed)
		media_clock_pause(out->clock);
	leave(out);
}

void media_out_stop(struct media_out *out)
{
	enter(out);
	out->stops++;
	if (!out->closed)
		media_clock_stop(out->clock);
	leave(out);
}

void media_out_flush(struct media_out *out)
{
	enter(out);
	out->flushes++;
	out->flush_mark = out->logged;
	if (!out->closed)
		media_clock_flush(out->clock);
	leave(out);
	flushed = held != NULL;
}

void media_out_gain(struct media_out *out, float left, float right)
{
	enter(out);
	out->left = left;
	out->right = right;
	leave(out);
}

void media_out_close(struct media_out *out)
{
	enter(out);
	if (out->waiting)
		after_close++;
	out->closes++;
	if (!out->closed)
		media_clock_close(out->clock);
	out->closed = true;
	leave(out);
}

int media_out_rate(void)
{
	return 48000;
}

int media_out_frames_per_buffer(void)
{
	return 256;
}

// the microphone: frames come only from mic_push
struct media_in {
	atomic_int waiting;
	int buffer, available;
	bool started, closed;
	int stops, closes;
};
static pthread_mutex_t mic_lock = PTHREAD_MUTEX_INITIALIZER;
static struct media_in *last_in;
static bool no_microphone;

static void mic_push(struct media_in *in, int frames)
{
	pthread_mutex_lock(&mic_lock);
	if (in->started) {
		in->available += frames;
		if (in->available > in->buffer)
			in->available = in->buffer;
	}
	pthread_mutex_unlock(&mic_lock);
}

struct media_in *media_in_open(int rate, int channels, enum media_encoding encoding, int buffer_frames)
{
	if (no_microphone)
		return NULL;
	struct media_in *in = calloc(1, sizeof(*in));
	in->buffer = buffer_frames;
	last_in = in;
	return in;
}

int media_in_read(struct media_in *in, void *data, int frames)
{
	pthread_mutex_lock(&mic_lock);
	if (in->closed)
		after_close++;
	int n = frames < in->available ? frames : in->available;
	in->available -= n;
	pthread_mutex_unlock(&mic_lock);
	memset(data, 7, (size_t)n * 2);
	return n;
}

void media_in_wait(struct media_in *in, int max_ms)
{
	in->waiting++;
	if (in->closed)
		after_close++;
	sleep_ms(1 < max_ms ? 1 : max_ms);
	in->waiting--;
}

void media_in_start(struct media_in *in)
{
	pthread_mutex_lock(&mic_lock);
	in->started = true;
	pthread_mutex_unlock(&mic_lock);
}

void media_in_stop(struct media_in *in)
{
	pthread_mutex_lock(&mic_lock);
	in->started = false;
	in->stops++;
	pthread_mutex_unlock(&mic_lock);
}

void media_in_close(struct media_in *in)
{
	if (in->closed || in->waiting)
		after_close++;
	in->closed = true;
	in->closes++;
}

struct media_sound {
	bool unloaded;
};
struct media_voice {
	bool stopped;
	int pauses;
};
static uint64_t later_token;
static int voice_plays;
static struct media_voice *last_voice;
static atomic_bool slow_play, play_entered;

struct media_sound *media_sound_load(const char *path, uint64_t token)
{
	struct media_sound *sound = calloc(1, sizeof(*sound));
	if (!strcmp(path, "now"))
		atl_upcall_media_sound_loaded(token, true);
	else if (!strcmp(path, "bad"))
		atl_upcall_media_sound_loaded(token, false);
	else
		later_token = token;
	return sound;
}

void media_sound_unload(struct media_sound *sound)
{
	if (sound->unloaded)
		after_close++;
	sound->unloaded = true;
	atl_upcall_media_sound_loaded(UINT64_MAX, true);
}

struct media_voice *media_voice_play(struct media_sound *sound, float left, float right, int loops, float rate)
{
	if (slow_play) {
		play_entered = true;
		sleep_ms(50);
	}
	if (sound->unloaded)
		after_close++;
	voice_plays++;
	return last_voice = calloc(1, sizeof(struct media_voice));
}

static void voice_call(struct media_voice *voice)
{
	if (voice->stopped)
		after_close++;
}

void media_voice_stop(struct media_voice *voice)
{
	voice_call(voice);
	voice->stopped = true;
}

void media_voice_pause(struct media_voice *voice)
{
	voice_call(voice);
	voice->pauses++;
}

void media_voice_resume(struct media_voice *voice)
{
	voice_call(voice);
}

void media_voice_gain(struct media_voice *voice, float left, float right)
{
	voice_call(voice);
}

void media_voice_rate(struct media_voice *voice, float rate)
{
	voice_call(voice);
}

void media_voice_loops(struct media_voice *voice, int loops)
{
	voice_call(voice);
}

bool media_voice_active(struct media_voice *voice)
{
	voice_call(voice);
	return !voice->stopped;
}

void media_session_set(enum media_session_policy policy, bool recording)
{
}

float media_volume_get(void)
{
	return 1;
}

void media_volume_set(float level)
{
}

// an app's main loop: the app itself; posts queue until run_posts, none to an ended app's
struct post {
	void (*fn)(void *data);
	void *data;
};
static struct post posts[64];
static int n_posts;
static struct atl_app *loopless; // its loop is gone

struct loop_main *atl_app_loop(struct atl_app *app)
{
	return app == loopless ? NULL : (struct loop_main *)app;
}

bool loop_main_post(struct loop_main *loop, void (*fn)(void *data), void *data)
{
	if (!loop || n_posts == 64)
		return false;
	posts[n_posts++] = (struct post){fn, data};
	return true;
}

static void run_posts(void)
{
	for (int i = 0; i < n_posts; i++)
		posts[i].fn(posts[i].data);
	n_posts = 0;
}

struct loaded {
	struct atl_app *app;
	uint64_t key;
	bool ok;
};
static struct loaded loaded[16];
static int n_loaded;

void media_service_sound_loaded(struct atl_app *app, uint64_t key, bool ok)
{
	if (n_loaded < 16)
		loaded[n_loaded] = (struct loaded){app, key, ok};
	n_loaded++;
}

struct writer {
	struct media_track *track;
	const short *data;
	int frames;
	bool blocking, hold;
	int result;
	atomic_bool done;
	pthread_t thread;
};

static void *write_thread(void *arg)
{
	struct writer *w = arg;
	w->result = media_service_track_write(w->track, w->data, w->frames, w->blocking);
	if (w->hold)
		media_service_track_drop(w->track);
	w->done = true;
	return NULL;
}

// hold: the writer takes a hold first, as the glue does where another thread may release
static void start_writer(struct writer *w, struct media_track *track, const short *data, int frames, bool hold)
{
	*w = (struct writer){.track = track, .data = data, .frames = frames, .blocking = true, .hold = hold};
	if (hold)
		media_service_track_hold(track);
	pthread_create(&w->thread, NULL, write_thread, w);
}

// the writer's or reader's interrupt count is taken once it waits
static bool waits(atomic_int *waiting)
{
	for (int i = 0; i < 5000 && !*waiting; i++)
		sleep_ms(1);
	return *waiting;
}

static bool finished(atomic_bool *done, int ms)
{
	for (int i = 0; i < ms && !*done; i++)
		sleep_ms(1);
	return *done;
}

// steps every started stream until done, a few frames at a time
static bool step_until(atomic_bool *done, int frames)
{
	for (int i = 0; i < 2000 && !*done; i++) {
		media_clock_step(frames);
		sleep_ms(1);
	}
	return *done;
}

// steps frames in chunks, giving a feeder time to refill between them
static void step_fed(int frames, int chunk)
{
	for (; frames > 0; frames -= chunk) {
		media_clock_step(frames < chunk ? frames : chunk);
		sleep_ms(5);
	}
}

// a feeder leaves on its own thread: its stream closes soon after the release
static bool closed_soon(const struct media_out *out)
{
	for (int i = 0; i < 1000 && !out->closes; i++)
		sleep_ms(1);
	return out->closes == 1;
}

static short ramp[1000];

static void blocking_writes(void)
{
	struct media_track *track = media_service_track_open(APP(0), 48000, 1, MEDIA_ENCODING_PCM_16, 100, false);
	struct media_out *out = last_out;
	check(track && out, "a stream track opens");
	check(media_service_track_frames(track) == 100, "its frames are its stream's");

	check(media_service_track_write(track, ramp, 1000, true) == 100,
	      "a blocking write to a stopped track writes what fits and returns, as AudioTrack.cpp's");
	media_service_track_start(track);
	struct writer w;
	start_writer(&w, track, ramp + 100, 900, false);
	sleep_ms(40);
	check(!w.done, "a blocking write waits while a started stream is full");
	check(step_until(&w.done, 50) && w.result == 900, "it returns once every frame went in");
	pthread_join(w.thread, NULL);
	bool in_order = out->logged == 1000;
	for (int i = 0; i < out->logged && in_order; i++)
		in_order = out->log[i] == ramp[i];
	check(in_order, "the stream got the frames whole and in order");

	media_clock_step(1000);
	check(media_service_track_write(track, ramp, 1000, false) == 100, "a non-blocking write takes what fits");
	start_writer(&w, track, ramp, 1000, false);
	sleep_ms(30);
	media_service_track_pause(track);
	check(finished(&w.done, 1000) && w.result == 0, "a pause returns a blocked write, as AudioTrack::pause's interrupt");
	pthread_join(w.thread, NULL);
	check(media_service_track_write(track, ramp, 1000, true) == 0, "a blocking write to a full paused track returns at once");
	media_service_track_start(track);
	start_writer(&w, track, ramp, 1000, false);
	check(waits(&out->waiting), "the writer waits");
	media_service_track_pause(track);
	media_service_track_start(track);
	check(finished(&w.done, 1000) && w.result == 0, "also when a start follows at once");
	pthread_join(w.thread, NULL);
	media_service_track_pause(track);

	media_service_track_start(track);
	start_writer(&w, track, ramp, 1000, false);
	sleep_ms(30);
	media_service_track_stop(track);
	check(finished(&w.done, 1000), "a stop returns a blocked write");
	pthread_join(w.thread, NULL);
	check(out->stops == 1, "a stream track's stop is the stream's: what was written plays out");
	media_service_track_start(track);
	start_writer(&w, track, ramp, 1000, false);
	check(waits(&out->waiting), "the writer waits");
	media_service_track_stop(track);
	media_service_track_start(track);
	check(finished(&w.done, 1000), "also when a start follows at once");
	pthread_join(w.thread, NULL);
	media_service_track_stop(track);
	media_service_track_stop(track);
	check(out->stops == 3, "a stop of a stopped track does nothing");

	int flushes = out->flushes;
	media_service_track_flush(track);
	check(out->flushes == flushes + 1, "a stopped stream track flushes");
	media_service_track_start(track);
	media_service_track_flush(track);
	check(out->flushes == flushes + 1, "a started one doesn't, as AudioTrack::flush");
	media_service_track_release(track);
	check(out->closes == 1 && out->closed, "the release closes the stream");
}

static void writers_take_turns(void)
{
	static short ones[300], twos[300];
	for (int i = 0; i < 300; i++) {
		ones[i] = 1;
		twos[i] = 2;
	}
	struct media_track *track = media_service_track_open(APP(1), 48000, 1, MEDIA_ENCODING_PCM_16, 100, false);
	struct media_out *out = last_out;
	media_service_track_start(track);
	struct writer a, b;
	start_writer(&a, track, ones, 300, true);
	start_writer(&b, track, twos, 300, true);
	atomic_bool both = false;
	for (int i = 0; i < 2000 && !both; i++) {
		media_clock_step(37);
		sleep_ms(1);
		both = a.done && b.done;
	}
	check(both && a.result == 300 && b.result == 300, "two blocking writers both finish");
	pthread_join(a.thread, NULL);
	pthread_join(b.thread, NULL);
	int switches = 0;
	for (int i = 1; i < out->logged; i++)
		switches += out->log[i] != out->log[i - 1];
	check(out->logged == 600 && switches == 1, "each write goes in whole, one after the other");
	media_service_track_release(track);
}

static void release_and_end_race_a_writer(void)
{
	struct media_track *track = media_service_track_open(APP(2), 48000, 1, MEDIA_ENCODING_PCM_16, 100, false);
	struct media_out *out = last_out;
	media_service_track_start(track);
	struct writer w;
	start_writer(&w, track, ramp, 1000, true);
	sleep_ms(30);
	media_service_track_release(track);
	check(finished(&w.done, 1000) && w.result == 100, "a release returns a blocked writer with its count");
	pthread_join(w.thread, NULL);
	check(out->closes == 1, "the stream closed once, after its writer left");

	track = media_service_track_open(APP(3), 48000, 1, MEDIA_ENCODING_PCM_16, 100, false);
	out = last_out;
	struct media_track *other = media_service_track_open(APP(4), 48000, 1, MEDIA_ENCODING_PCM_16, 100, false);
	struct media_out *other_out = last_out;
	media_service_track_start(track);
	start_writer(&w, track, ramp, 1000, true);
	sleep_ms(30);
	uint64_t frame;
	int64_t time_ns;
	check(media_service_track_timestamp(track, &frame, &time_ns) && frame == 0, "a track's timestamp is its stream's");
	end_app(APP(3), media_service_app_end);
	check(finished(&w.done, 1000) && w.result == 100, "the app's end returns a blocked writer with its count");
	pthread_join(w.thread, NULL);
	check(out->closes == 1, "the app's end closed its stream once");
	check(other_out->closes == 0, "another app's stream stays");
	int starts = out->starts;
	media_service_track_start(track);
	check(out->starts == starts, "an ended track does nothing");
	check(media_service_track_write(track, ramp, 10, false) == 0 && media_service_track_played(track) == 0
	          && media_service_track_frames(track) == 0 && !media_service_track_timestamp(track, &frame, &time_ns),
	      "and answers 0, with no timestamp");
	int opened = opens;
	check(!media_service_track_open(APP(3), 48000, 1, MEDIA_ENCODING_PCM_16, 100, false) && opens == opened + 1
	              && last_out->closes == 1,
	      "an ended app opens no track: the stream opened for it closes");
	media_service_track_release(track);
	check(out->closes == 1, "the release after the app's end closes nothing again");
	media_service_track_release(other);
}

// a write that just finished drops the last hold between the release's unlock and its close
static void a_drop_overtakes_the_release(void)
{
	struct media_track *track = media_service_track_open(APP(13), 48000, 1, MEDIA_ENCODING_PCM_16, 100, false);
	struct media_out *out = last_out;
	media_service_track_hold(track);
	held = track;
	media_service_track_release(track);
	held = NULL;
	check(out->closes == 1, "the release closes the stream of a handle a drop just freed");
}

static short frames100[100];

// a static track of 100 frames 0..99 at 2500 Hz: its stream holds 100 frames
static struct media_track *static_track(struct atl_app *app, struct media_out **out)
{
	struct media_track *track = media_service_track_open(app, 2500, 1, MEDIA_ENCODING_PCM_16, 100, true);
	*out = last_out;
	check(media_service_track_load(track, frames100, 150) == 100, "a static load copies up to the track's frames");
	return track;
}

static bool log_is(const struct media_out *out, int from, const short *want, int n)
{
	if (out->logged - from != n)
		return false;
	for (int i = 0; i < n; i++) {
		if (out->log[from + i] != want[i])
			return false;
	}
	return true;
}

static void static_tracks(void)
{
	for (int i = 0; i < 100; i++)
		frames100[i] = i;
	struct media_out *out;
	struct media_track *track = static_track(APP(5), &out);
	check(!media_service_track_set_loop(track, 20, 30, 2), "a loop under 16 frames is BAD_VALUE");
	check(!media_service_track_set_loop(track, 20, 101, 2), "a loop past the frames is BAD_VALUE");
	check(!media_service_track_set_loop(track, 20, 60, -2), "a count under -1 is BAD_VALUE");
	check(media_service_track_set_loop(track, 20, 60, 2), "a loop sets");
	check(media_service_track_write(track, ramp, 10, false) == 0, "a static track takes no stream writes");
	media_service_track_start(track);
	sleep_ms(30);
	step_fed(70, 35);
	check(media_service_track_position(track) == 30, "70 frames in: the loop's first wrap, then 10 more");
	step_fed(40, 20);
	check(media_service_track_position(track) == 30, "110 in: both wraps, then 10 past the loop's start");
	step_fed(2000, 20);
	short want[180];
	int n = 0;
	for (int i = 0; i < 60; i++)
		want[n++] = i;
	for (int loop = 0; loop < 2; loop++) {
		for (int i = 20; i < 60; i++)
			want[n++] = i;
	}
	for (int i = 60; i < 100; i++)
		want[n++] = i;
	check(log_is(out, 0, want, 180), "the feeder plays the frames with the loop region three times, then the rest");
	check(media_service_track_position(track) == 100, "it ends at the frames' end");

	media_service_track_stop(track);
	check(media_service_track_position(track) == 0, "a stop goes back to the start");
	int mark = out->logged;
	sleep_ms(50);
	check(out->logged == mark, "a stopped track's feeder feeds nothing");
	media_service_track_start(track);
	step_fed(2000, 20);
	check(log_is(out, mark, frames100, 100), "with its loop cleared, as AudioTrack::stop");
	media_service_track_release(track);
	check(closed_soon(out), "the feeder left and the stream closed once");

	track = static_track(APP(5), &out);
	media_service_track_start(track);
	sleep_ms(30);
	media_clock_step(10);
	media_service_track_pause(track);
	check(media_service_track_position(track) == 10, "a paused static track holds its place");
	check(media_service_track_set_position(track, 50) && out->flushes == 1, "a new place drops what was fed ahead");
	check(media_service_track_position(track) == 50, "and is where playing goes on");
	check(!media_service_track_set_position(track, 101), "a place past the frames is BAD_VALUE");
	mark = out->flush_mark;
	media_service_track_start(track);
	step_fed(2000, 20);
	check(log_is(out, mark, frames100 + 50, 50), "playing goes on from the new place");

	media_service_track_stop(track);
	check(media_service_track_set_loop(track, 0, 100, -1), "an endless loop sets");
	media_service_track_start(track);
	sleep_ms(30);
	step_fed(250, 50);
	check(media_service_track_position(track) == 50, "an endless loop wraps for ever");
	media_service_track_set_loop(track, 20, 40, 1);
	check(media_service_track_position(track) == 20, "a loop that ends before the place starts it at the loop's start");
	media_service_track_release(track);
	check(closed_soon(out), "a release stops an endless feeder");
	check(media_service_track_set_position(track = static_track(APP(5), &out), 100), "the frames' end is a place");
	media_service_track_flush(track);
	check(out->flushes == 1, "a static track's flush does nothing (the set_position's own flush only)");
	media_service_track_release(track);

	track = static_track(APP(5), &out);
	media_service_track_set_loop(track, 20, 60, 2);
	media_service_track_set_position(track, 70);
	media_service_track_set_position(track, 10);
	mark = out->flush_mark;
	media_service_track_start(track);
	step_fed(2000, 20);
	check(log_is(out, mark, frames100 + 10, 90), "a place set past the loop's end ends the loop, as AOSP");
	media_service_track_release(track);
}

static void gain_and_duck(void)
{
	struct media_track *track = media_service_track_open(APP(6), 48000, 2, MEDIA_ENCODING_PCM_16, 100, false);
	struct media_out *out = last_out;
	struct media_track *other = media_service_track_open(APP(7), 48000, 2, MEDIA_ENCODING_PCM_16, 100, false);
	struct media_out *other_out = last_out;
	media_service_track_volume(track, 0.5f, 0.25f);
	check(out->left == 0.5f && out->right == 0.25f, "the volume is the stream's gain");
	media_service_app_duck(APP(6), 0.2f);
	check(out->left == 0.5f * 0.2f && out->right == 0.25f * 0.2f, "a duck scales the app's tracks");
	check(other_out->left == 1 && other_out->right == 1, "not another app's");
	struct media_track *later = media_service_track_open(APP(6), 48000, 2, MEDIA_ENCODING_PCM_16, 100, false);
	check(last_out->left == 0.2f && last_out->right == 0.2f, "a track opened while ducked starts ducked");
	media_service_app_duck(APP(6), 1);
	check(out->left == 0.5f && out->right == 0.25f && last_out->left == 1, "an unduck restores each volume");
	media_service_track_release(track);
	media_service_track_release(other);
	media_service_track_release(later);
}

struct reader {
	struct media_recorder *recorder;
	int frames, result;
	atomic_bool done;
	pthread_t thread;
};

static void *read_thread(void *arg)
{
	struct reader *r = arg;
	short data[200];
	r->result = media_service_recorder_read(r->recorder, data, r->frames, true);
	r->done = true;
	return NULL;
}

static void recorders(void)
{
	no_microphone = true;
	check(!media_service_recorder_open(APP(8), 8000, 1, MEDIA_ENCODING_PCM_16, 400), "no input stream, no recorder");
	no_microphone = false;
	struct media_recorder *recorder = media_service_recorder_open(APP(8), 8000, 1, MEDIA_ENCODING_PCM_16, 400);
	struct media_in *in = last_in;
	short data[200];
	check(media_service_recorder_read(recorder, data, 100, true) == 0, "a stopped recorder's blocking read returns");
	media_service_recorder_start(recorder);
	mic_push(in, 50);
	check(media_service_recorder_read(recorder, data, 100, false) == 50, "a non-blocking read takes what was captured");
	struct reader r = {.recorder = recorder, .frames = 100};
	pthread_create(&r.thread, NULL, read_thread, &r);
	mic_push(in, 30);
	sleep_ms(30);
	check(!r.done, "a blocking read waits for its frames");
	mic_push(in, 70);
	check(finished(&r.done, 1000) && r.result == 100, "and returns with all of them");
	pthread_join(r.thread, NULL);
	r = (struct reader){.recorder = recorder, .frames = 100};
	pthread_create(&r.thread, NULL, read_thread, &r);
	sleep_ms(30);
	media_service_recorder_stop(recorder);
	check(finished(&r.done, 1000) && in->stops == 1, "a stop returns a blocked read");
	pthread_join(r.thread, NULL);
	media_service_recorder_start(recorder);
	r = (struct reader){.recorder = recorder, .frames = 100};
	pthread_create(&r.thread, NULL, read_thread, &r);
	check(waits(&in->waiting), "the reader waits");
	media_service_recorder_stop(recorder);
	media_service_recorder_start(recorder);
	check(finished(&r.done, 1000), "also when a start follows at once");
	pthread_join(r.thread, NULL);
	media_service_recorder_stop(recorder);
	media_service_recorder_start(recorder);
	media_service_recorder_hold(recorder);
	r = (struct reader){.recorder = recorder, .frames = 100};
	pthread_create(&r.thread, NULL, read_thread, &r);
	sleep_ms(30);
	end_app(APP(8), media_service_app_end);
	check(finished(&r.done, 1000), "the app's end returns a blocked read");
	pthread_join(r.thread, NULL);
	media_service_recorder_drop(recorder);
	check(in->closes == 1, "and closes its input stream once");
	check(!media_service_recorder_open(APP(8), 8000, 1, MEDIA_ENCODING_PCM_16, 400) && last_in->closes == 1,
	      "an ended app opens no recorder");
	media_service_recorder_release(recorder);
	check(in->closes == 1, "the release after it closes nothing again");
}

static void sounds(void)
{
	struct media_service_sound *now = media_service_sound_load(APP(9), "now", 1);
	check(media_service_sound_state(now) == MEDIA_SERVICE_SOUND_LOADED, "an upcall inside the load counts");
	check(n_loaded == 0, "its delivery waits for the app's main loop");
	struct media_service_sound *bad = media_service_sound_load(APP(9), "bad", 2);
	check(media_service_sound_state(bad) == MEDIA_SERVICE_SOUND_FAILED, "a failed decode");
	struct media_service_sound *later = media_service_sound_load(APP(9), "later", 3);
	check(media_service_sound_state(later) == MEDIA_SERVICE_SOUND_LOADING, "loading until its upcall");
	check(!media_service_voice_play(later, 1, 1, 0, 1), "no voice before it loaded");
	check(!media_service_voice_play(bad, 1, 1, 0, 1), "nor of a failed sound");
	atl_upcall_media_sound_loaded(later_token, true);
	check(media_service_sound_state(later) == MEDIA_SERVICE_SOUND_LOADED, "loaded at its upcall");
	run_posts();
	check(n_loaded == 3 && loaded[0].app == APP(9) && loaded[0].key == 1 && loaded[0].ok && loaded[1].key == 2 && !loaded[1].ok
	          && loaded[2].key == 3 && loaded[2].ok,
	      "each load's end delivered on its app's loop, with its key and result");
	struct media_service_voice *voice = media_service_voice_play(now, 1, 1, 0, 1);
	check(voice && media_service_voice_active(voice), "a loaded sound plays");
	media_service_voice_pause(voice);
	struct media_service_sound *gone = media_service_sound_load(APP(10), "later", 4);
	uint64_t gone_token = later_token;
	media_service_sound_unload(gone);
	atl_upcall_media_sound_loaded(gone_token, true); // after its unload: nothing to mark
	loopless = APP(12);
	struct media_service_sound *lost = media_service_sound_load(APP(12), "now", 5);
	run_posts();
	check(n_loaded == 3, "no delivery for an unloaded sound, nor to a gone loop");
	check(!media_service_sound_load(NULL, "now", 6), "no sound for a thread with no app");

	end_app(APP(9), media_service_app_end);
	check(last_voice->stopped && !media_service_voice_active(voice), "the app's end stops its voices");
	media_service_voice_pause(voice);
	media_service_voice_gain(voice, 0, 0);
	media_service_voice_stop(voice);
	check(!media_service_voice_play(now, 1, 1, 0, 1), "an ended app's sound plays no more");
	media_service_sound_unload(now);
	media_service_sound_unload(bad);
	media_service_sound_unload(later);
	media_service_sound_unload(lost);
	check(!media_service_sound_load(APP(9), "now", 6), "an ended app loads no sound");
	media_service_app_duck(APP(9), 0.2f);
	check(media_service_app_duck_factor(APP(9)) == 1, "and keeps no duck");
	run_posts();
	check(n_loaded == 3, "and delivers nothing");
	check(voice_plays == 1, "one voice played");
}

struct player {
	struct media_service_sound *sound;
	struct media_service_voice *voice;
};

static void *play_thread(void *arg)
{
	struct player *p = arg;
	p->voice = media_service_voice_play(p->sound, 1, 1, 0, 1);
	return NULL;
}

static void end_races_a_play(void)
{
	struct player p = {.sound = media_service_sound_load(APP(11), "now", 7)};
	pthread_t thread;
	slow_play = true;
	pthread_create(&thread, NULL, play_thread, &p);
	for (int i = 0; i < 5000 && !play_entered; i++)
		sleep_ms(1);
	end_app(APP(11), media_service_app_end);
	pthread_join(thread, NULL);
	slow_play = false;
	check(play_entered && p.voice && last_voice->stopped,
	      "an app's end during a play stops the voice once it plays, and unloads its sound after");
	media_service_voice_stop(p.voice);
	media_service_sound_unload(p.sound);
	run_posts();
}

int main(void)
{
	alarm(60);
	for (int i = 0; i < 1000; i++)
		ramp[i] = (short)i;
	blocking_writes();
	writers_take_turns();
	release_and_end_race_a_writer();
	a_drop_overtakes_the_release();
	static_tracks();
	gain_and_duck();
	recorders();
	sounds();
	end_races_a_play();
	check(overlaps == 0, "no two calls on one stream at once, but for a wait");
	check(after_close == 0, "no call on a closed stream, voice or sound");
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}

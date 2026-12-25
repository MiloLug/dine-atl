/* SPDX-License-Identifier: MIT */
/* The media slot's test hooks in front of a fake backend: the machine's output until a take, then
 * the test sink's stepped streams, which play only stepped frames (a stop's play-out, pause,
 * flush, a starved stream's lost steps, a wait woken by a step), never reach the machine and answer
 * none's rate; each stream stays with the side it opened on; a release back to the machine, or to
 * the real-time sink ATL_TEST_MEDIA_SINK=realtime started the process with; the rendered count. Sink
 * sounds, the file's size in frames, loaded at the next step, and their voices on the sink's clock:
 * loops, rate, pause, a loop count changed while playing. The test microphone: input opened after a
 * take captures only fed samples, while started, as far as its buffer has room, in its encoding.
 * Players opened after a take: prepared or failed inside the open, played on the sink's clock with
 * their speed, loop, seeks and one end each; real-time ones end by themselves.
 * Speech opened after a take: silent, ended when told, each owner's apart. */

#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

#include "src/shared/media_hooks.h"
#include "src/shared/upcall.h"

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

static int64_t now_ms(void)
{
	struct timespec ts;
	clock_gettime(CLOCK_MONOTONIC, &ts);
	return ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

struct media_out {
	int calls;
};
static int machine_opens, machine_calls;

struct media_out *media_out_open(int rate, int channels, enum media_encoding encoding, int buffer_frames)
{
	machine_opens++;
	return calloc(1, sizeof(struct media_out));
}

int media_out_frames(struct media_out *out)
{
	machine_calls++;
	return 5;
}

int media_out_write(struct media_out *out, const void *data, int frames)
{
	machine_calls++;
	return 3;
}

void media_out_wait(struct media_out *out, int max_ms)
{
	machine_calls++;
}

uint64_t media_out_played(struct media_out *out)
{
	machine_calls++;
	return 7;
}

bool media_out_timestamp(struct media_out *out, uint64_t *frame, int64_t *time_ns)
{
	machine_calls++;
	*frame = 5;
	*time_ns = 9;
	return true;
}

void media_out_start(struct media_out *out)
{
	machine_calls++;
}

void media_out_pause(struct media_out *out)
{
	machine_calls++;
}

void media_out_stop(struct media_out *out)
{
	machine_calls++;
}

void media_out_flush(struct media_out *out)
{
	machine_calls++;
}

void media_out_gain(struct media_out *out, float left, float right)
{
	machine_calls++;
}

void media_out_close(struct media_out *out)
{
	machine_calls++;
	free(out);
}

int media_out_rate(void)
{
	return 44100;
}

int media_out_frames_per_buffer(void)
{
	return 1024;
}

struct media_sound {
	int unused;
};
struct media_voice {
	int unused;
};
static int machine_sounds, machine_voices;
static uint64_t loaded_token = UINT64_MAX;
static bool loaded_ok;
static int loaded_count;

struct media_sound *media_sound_load(const char *path, uint64_t token)
{
	machine_sounds++;
	return calloc(1, sizeof(struct media_sound));
}

void media_sound_unload(struct media_sound *sound)
{
	machine_sounds--;
	free(sound);
}

struct media_voice *media_voice_play(struct media_sound *sound, float left, float right, int loops, float rate)
{
	machine_voices++;
	return calloc(1, sizeof(struct media_voice));
}

void media_voice_stop(struct media_voice *voice)
{
	machine_voices--;
	free(voice);
}

void media_voice_pause(struct media_voice *voice)
{
}

void media_voice_resume(struct media_voice *voice)
{
}

void media_voice_gain(struct media_voice *voice, float left, float right)
{
}

void media_voice_rate(struct media_voice *voice, float rate)
{
}

void media_voice_loops(struct media_voice *voice, int loops)
{
}

bool media_voice_active(struct media_voice *voice)
{
	return true;
}

struct media_in {
	int unused;
};
static int machine_ins, machine_in_calls;

struct media_in *media_in_open(int rate, int channels, enum media_encoding encoding, int buffer_frames)
{
	machine_ins++;
	return calloc(1, sizeof(struct media_in));
}

int media_in_read(struct media_in *in, void *data, int frames)
{
	machine_in_calls++;
	return 0;
}

void media_in_wait(struct media_in *in, int max_ms)
{
	machine_in_calls++;
}

void media_in_start(struct media_in *in)
{
	machine_in_calls++;
}

void media_in_stop(struct media_in *in)
{
	machine_in_calls++;
}

void media_in_close(struct media_in *in)
{
	machine_ins--;
	free(in);
}

static int backend_session = -1;
static int backend_tries, ends, resumes;

void media_session_set(enum media_session_policy policy, bool recording)
{
	backend_session = (int)policy + (recording ? 4 : 0);
}

enum media_session_take media_session_try(enum media_session_policy policy, bool recording)
{
	backend_tries++;
	return policy == MEDIA_SESSION_DUCK ? MEDIA_SESSION_TAKEN : MEDIA_SESSION_KEPT;
}

void atl_upcall_media_interruption(bool began, bool should_resume)
{
	if (!began)
		*(should_resume ? &resumes : &ends) += 1;
}

void atl_upcall_media_sound_loaded(uint64_t token, bool ok)
{
	loaded_token = token;
	loaded_ok = ok;
	loaded_count++;
}

struct media_player {
	int unused;
};
static int machine_players, machine_player_calls;

struct media_player *media_player_open(uint64_t token, const struct media_player_source *source)
{
	machine_players++;
	return calloc(1, sizeof(struct media_player));
}

void media_player_start(struct media_player *player)
{
	machine_player_calls++;
}

void media_player_pause(struct media_player *player)
{
	machine_player_calls++;
}

void media_player_seek(struct media_player *player, int ms, enum media_player_seek_mode mode)
{
	machine_player_calls++;
}

void media_player_loop(struct media_player *player, bool loop)
{
	machine_player_calls++;
}

void media_player_gain(struct media_player *player, float left, float right)
{
	machine_player_calls++;
}

bool media_player_speed(struct media_player *player, float speed)
{
	machine_player_calls++;
	return false;
}

int media_player_position(struct media_player *player)
{
	machine_player_calls++;
	return 77;
}

void media_player_close(struct media_player *player)
{
	machine_player_calls++;
	free(player);
}

// the last player upcall, and how many came
static uint64_t player_token;
static int player_event, player_a, player_b;
static atomic_int player_events;

void atl_upcall_media_player(uint64_t token, enum media_player_event event, int a, int b)
{
	player_token = token;
	player_event = event;
	player_a = a;
	player_b = b;
	player_events++;
}

// n upcalls so far, the last this one
static bool player_was(int n, uint64_t token, enum media_player_event event)
{
	return player_events == n && player_token == token && player_event == (int)event;
}

// a file of frames sink frames (4 bytes each)
static const char *sound_file(const char *name, int frames)
{
	static char path[64];
	snprintf(path, sizeof(path), "/tmp/media-hooks-%d-%s", (int)getpid(), name);
	FILE *file = fopen(path, "wb");
	for (int i = 0; i < frames * 4; i++)
		fputc(0, file);
	fclose(file);
	return path;
}

static short silence[1000];

struct waiter {
	struct media_out *out;
	atomic_bool done;
};

static void *wait_thread(void *arg)
{
	struct waiter *w = arg;
	atl_media_out_wait(w->out, 5000);
	w->done = true;
	return NULL;
}

static void stepped(void)
{
	struct media_out *machine = atl_media_out_open(48000, 2, MEDIA_ENCODING_PCM_16, 100);
	check(machine_opens == 1, "the machine's output before a take");
	check(atl_media_out_write(machine, silence, 10) == 3 && atl_media_out_played(machine) == 7 && machine_calls == 2,
	      "its calls reach the machine");
	check(atl_media_out_rate() == 44100 && atl_media_out_frames_per_buffer() == 1024, "the machine's rate");
	check(atl_media_out_frames(machine) == 5, "the machine's frames");

	atl_test_media_take_sink();
	struct media_out *out = atl_media_out_open(48000, 2, MEDIA_ENCODING_PCM_16, 100);
	check(out && machine_opens == 1, "a take: new streams open on the test sink");
	check(atl_media_out_rate() == 48000 && atl_media_out_frames_per_buffer() == 256, "the sink answers none's rate");
	int calls = machine_calls;
	check(atl_media_out_frames(out) == 100 && machine_calls == calls, "a sink stream's frames: its buffer");
	check(atl_media_out_write(out, silence, 150) == 100, "a sink stream takes what fits its buffer");
	atl_test_media_step(30);
	check(atl_media_out_played(out) == 0, "nothing plays before a start");
	atl_media_out_start(out);
	check(atl_media_out_played(out) == 0, "steps from before the start don't count");
	atl_test_media_step(30);
	check(atl_media_out_played(out) == 30, "a step plays its frames");
	atl_media_out_write(out, silence, 30);
	struct waiter w = {.out = out};
	pthread_t thread;
	pthread_create(&thread, NULL, wait_thread, &w);
	sleep_ms(30);
	check(!w.done, "a wait on a full stepped stream waits for a step");
	atl_test_media_step(10);
	for (int i = 0; i < 1000 && !w.done; i++)
		sleep_ms(1);
	check(w.done, "a step ends it");
	pthread_join(thread, NULL);
	check(atl_media_out_played(out) == 40, "40 played");
	uint64_t frame;
	int64_t time_ns;
	int64_t before = now_ms();
	check(atl_media_out_timestamp(out, &frame, &time_ns) && frame == 40 && time_ns / 1000000 >= before
	          && time_ns / 1000000 <= now_ms(),
	      "a sink stream's timestamp: played at the call's time");
	atl_test_media_latency(30);
	check(atl_media_out_timestamp(out, &frame, &time_ns) && frame == 10, "a latency: the timestamp trails played by it");
	atl_test_media_latency(50);
	check(!atl_media_out_timestamp(out, &frame, &time_ns), "nothing heard while the latency exceeds played");

	atl_media_out_pause(out);
	atl_test_media_step(10);
	check(atl_media_out_played(out) == 40, "a paused stream holds");
	atl_media_out_start(out);
	atl_test_media_step(100);
	check(atl_media_out_played(out) == 130, "a starved stream plays what it has");
	atl_media_out_write(out, silence, 20);
	atl_test_media_step(5);
	check(atl_media_out_played(out) == 135, "the steps it starved through are lost");
	atl_media_out_stop(out);
	check(atl_media_out_write(out, silence, 10) == 10, "a stopped stream takes frames");
	atl_test_media_step(100);
	check(atl_media_out_played(out) == 150, "a stop plays out what came before it, then holds");
	atl_media_out_start(out);
	atl_test_media_step(100);
	check(atl_media_out_played(out) == 160, "a start plays what came after the stop");
	atl_media_out_write(out, silence, 50);
	atl_media_out_pause(out);
	atl_media_out_flush(out);
	atl_media_out_start(out);
	atl_test_media_step(100);
	check(atl_media_out_played(out) == 160, "a flush drops what wasn't played");
	atl_media_out_gain(out, 0, 0);
	check(machine_calls == calls, "no call on a sink stream reaches the machine");

	check(atl_media_out_write(machine, silence, 10) == 3 && machine_calls == calls + 1,
	      "the machine's stream stays the machine's during a take");
	check(atl_media_out_timestamp(machine, &frame, &time_ns) && frame == 5 && time_ns == 9 && machine_calls == calls + 2,
	      "its timestamp is the machine's, without the sink's latency");
	atl_test_media_release_sink();
	struct media_out *after = atl_media_out_open(48000, 2, MEDIA_ENCODING_PCM_16, 100);
	check(machine_opens == 2, "a release: the machine's output again");
	calls = machine_calls;
	atl_media_out_write(out, silence, 10);
	atl_test_media_step(10);
	check(atl_media_out_played(out) == 170 && machine_calls == calls, "the sink's stream stays the sink's");
	check(atl_media_out_timestamp(out, &frame, &time_ns) && frame == 170, "a release clears the latency");
	atl_media_out_close(out);
	check(machine_calls == calls, "and closes there");
	atl_media_out_close(after);
	atl_media_out_close(machine);
	check(machine_calls == calls + 2, "the machine's streams close on the machine");

	atl_upcall_media_rendered(100);
	atl_upcall_media_rendered(28);
	check(atl_test_media_rendered_frames() == 128, "the rendered count adds up the upcalls");
}

static void sounds(void)
{
	struct media_sound *machine = atl_media_sound_load("any", 1);
	struct media_voice *machine_voice = atl_media_voice_play(machine, 1, 1, 0, 1);
	check(machine_sounds == 1 && machine_voices == 1, "sounds and voices on the machine before a take");

	atl_test_media_take_sink();
	const char *path = sound_file("hundred", 100);
	struct media_sound *sound = atl_media_sound_load(path, 2);
	unlink(path);
	check(loaded_count == 0, "a stepped sink sound loads at the next step");
	struct media_sound *missing = atl_media_sound_load("/nonexistent/sound", 3);
	check(loaded_count == 1 && loaded_token == 3 && !loaded_ok, "a missing file fails at once");
	path = sound_file("empty", 0);
	struct media_sound *empty = atl_media_sound_load(path, 4);
	unlink(path);
	check(loaded_count == 2 && loaded_token == 4 && !loaded_ok, "so does an empty one");
	atl_test_media_step(0);
	check(loaded_count == 3 && loaded_token == 2 && loaded_ok && machine_sounds == 1, "the step ends the load, off the machine");

	struct media_voice *once_again = atl_media_voice_play(sound, 1, 1, 1, 1);
	check(machine_voices == 1 && atl_media_voice_active(once_again), "a sink sound's voice plays on the sink");
	atl_test_media_step(150);
	check(atl_media_voice_active(once_again), "into its loop");
	atl_test_media_step(60);
	check(!atl_media_voice_active(once_again), "and ends after it");
	atl_media_voice_stop(once_again);

	struct media_voice *fast = atl_media_voice_play(sound, 1, 1, 0, 2);
	atl_test_media_step(49);
	check(atl_media_voice_active(fast), "at twice the rate, 98 frames in");
	atl_test_media_step(1);
	check(!atl_media_voice_active(fast), "ends after 50 steps");
	atl_media_voice_stop(fast);

	struct media_voice *paused = atl_media_voice_play(sound, 1, 1, 0, 1);
	check(atl_test_media_playing_voices() == 1, "the one voice playing counts");
	atl_media_voice_pause(paused);
	atl_test_media_step(1000);
	check(atl_media_voice_active(paused) && atl_test_media_playing_voices() == 0, "a paused voice holds, not counted");
	atl_media_voice_resume(paused);
	check(atl_test_media_playing_voices() == 1, "counted again once resumed");
	atl_test_media_step(100);
	check(!atl_media_voice_active(paused), "and plays on from the resume");
	atl_media_voice_stop(paused);

	struct media_voice *looping = atl_media_voice_play(sound, 1, 1, 0, 1);
	atl_test_media_step(50);
	atl_media_voice_loops(looping, -1);
	atl_test_media_step(1000);
	check(atl_media_voice_active(looping), "a loop count raised while it plays");
	atl_media_voice_loops(looping, 0);
	atl_media_voice_rate(looping, 0.5f);
	atl_media_voice_gain(looping, 0, 0);
	atl_test_media_step(99);
	check(atl_media_voice_active(looping), "at half the rate after the loop count dropped");
	atl_media_sound_unload(sound);
	atl_test_media_step(2);
	check(!atl_media_voice_active(looping), "ends its play, also after its sound's unload");
	atl_media_voice_stop(looping);

	struct media_voice *none = atl_media_voice_play(empty, 1, 1, 0, 1);
	check(!atl_media_voice_active(none), "a sound of no frames plays none");
	atl_media_voice_stop(none);
	atl_media_sound_unload(missing);
	atl_media_sound_unload(empty);

	atl_test_media_release_sink();
	atl_media_voice_stop(machine_voice);
	atl_media_sound_unload(machine);
	check(machine_sounds == 0 && machine_voices == 0, "the machine's sound and voice end on the machine");
}

static void microphone(void)
{
	struct media_in *machine = atl_media_in_open(8000, 1, MEDIA_ENCODING_PCM_16, 100);
	atl_media_in_start(machine);
	check(machine_ins == 1 && machine_in_calls == 1, "input opens on the machine before a take");
	atl_test_media_take_sink();
	struct media_in *in = atl_media_in_open(8000, 2, MEDIA_ENCODING_PCM_16, 3);
	struct media_in *f = atl_media_in_open(8000, 1, MEDIA_ENCODING_PCM_FLOAT, 4);
	check(machine_ins == 1 && machine_in_calls == 1, "after a take it opens on the test microphone");
	int16_t samples[] = {1, -2, 3, -4, 5, -6, 7, -8, 16384};
	atl_test_media_microphone(samples, 8);
	int16_t got[8] = {0};
	check(atl_media_in_read(in, got, 4) == 0, "a stopped input captures nothing");
	atl_media_in_start(in);
	atl_media_in_start(f);
	atl_test_media_microphone(samples, 8);
	check(atl_media_in_read(in, got, 4) == 3 && got[0] == 1 && got[1] == -2 && got[4] == 5 && got[5] == -6,
	      "a started one captures fed frames of its channels, as many as its buffer holds");
	check(atl_media_in_read(in, got, 4) == 0, "read once");
	float floats[4] = {0};
	check(atl_media_in_read(f, floats, 4) == 4 && floats[0] == 1 / 32768.0f && floats[3] == -4 / 32768.0f,
	      "a float one gets each sample / 32768");
	atl_test_media_microphone(samples + 8, 1);
	check(atl_media_in_read(f, floats, 4) == 1 && floats[0] == 0.5f, "frames fed later follow");

	int64_t before = now_ms();
	atl_media_in_wait(in, 40);
	check(now_ms() - before >= 30, "a wait with nothing captured lasts its time");
	atl_media_in_stop(in);
	atl_test_media_microphone(samples, 2);
	check(atl_media_in_read(in, got, 4) == 0, "a stopped one captures no more");
	atl_media_in_close(in);
	atl_media_in_close(f);
	atl_test_media_release_sink();
	atl_media_in_read(machine, got, 1);
	atl_media_in_stop(machine);
	atl_media_in_close(machine);
	check(machine_ins == 0 && machine_in_calls == 3, "the machine's input stays the machine's");
}

static int machine_speeches, speech_starts, speech_dones, speech_fails;
static uint64_t last_utterance;

void atl_upcall_media_speech(void *owner, uint64_t utterance, enum media_speech_event event)
{
	last_utterance = utterance;
	*(event == MEDIA_SPEECH_STARTED ? &speech_starts : event == MEDIA_SPEECH_DONE ? &speech_dones : &speech_fails) += 1;
}

struct media_speech *media_speech_open(void *owner, struct media_speech_voice **voices, int *n_voices)
{
	machine_speeches++;
	return NULL;
}

bool media_speech_say(struct media_speech *speech, uint64_t utterance, const char *text, const struct media_speech_params *params)
{
	machine_speeches++;
	return false;
}

void media_speech_stop(struct media_speech *speech)
{
	machine_speeches++;
}

bool media_speech_alive(struct media_speech *speech)
{
	machine_speeches++;
	return false;
}

void media_speech_close(struct media_speech *speech)
{
	machine_speeches++;
}

static struct media_speech *open_speech(void *owner)
{
	struct media_speech_voice *voices = NULL;
	int n = 0;
	struct media_speech *speech = atl_media_speech_open(owner, &voices, &n);
	check(speech && n == 3 && !strcmp(voices[2].language, "de-DE"), "the sink's speech and its voices");
	for (int i = 0; i < n; i++) {
		free(voices[i].id);
		free(voices[i].language);
	}
	free(voices);
	return speech;
}

static void speech(void)
{
	struct media_speech_voice *voices;
	int n;
	check(!atl_media_speech_open(&n, &voices, &n) && machine_speeches == 1, "the machine's speech before a take");
	atl_test_media_take_sink();
	int one, other;
	struct media_speech *speech = open_speech(&one), *second = open_speech(&other);
	atl_test_media_release_sink();
	struct media_speech_params params = {"v", 150, 50, 0.25f};
	check(!atl_test_media_speech_end(&one, true) && !atl_test_media_speech_last(&one), "it says nothing yet");
	check(atl_media_speech_say(speech, 5, "a text", &params) && speech_starts == 1 && !speech_dones, "says, and starts at once");
	char *last = atl_test_media_speech_last(&one);
	check(last && !strcmp(last, "v 150 50 0.25 a text"), "what it was given");
	free(last);
	check(!atl_test_media_speech_end(&other, true), "another owner's says nothing");
	check(atl_test_media_speech_end(&one, true) && speech_dones == 1 && last_utterance == 5, "ends when told");
	atl_media_speech_say(speech, 6, "a text", &params);
	check(atl_test_media_speech_end(&one, false) && speech_fails == 1 && last_utterance == 6, "or fails");
	atl_media_speech_say(speech, 7, "a text", &params);
	atl_media_speech_stop(speech);
	check(!atl_test_media_speech_end(&one, true), "a stopped one is over");
	check(atl_media_speech_alive(speech), "alive");
	atl_media_speech_close(speech);
	atl_media_speech_close(second);
	check(machine_speeches == 1, "none of it reached the machine");
}

// in a child: ATL_TEST_MEDIA_SINK is read once per process
static void players(void)
{
	struct media_player_source source = {.path = "any"};
	struct media_player *machine = atl_media_player_open(1, &source);
	atl_media_player_start(machine);
	atl_media_player_pause(machine);
	atl_media_player_seek(machine, 1, MEDIA_PLAYER_SEEK_CLOSEST);
	atl_media_player_loop(machine, true);
	atl_media_player_gain(machine, 1, 1);
	check(!atl_media_player_speed(machine, 2) && atl_media_player_position(machine) == 77, "a machine player's answers");
	check(machine_players == 1 && machine_player_calls == 7 && player_events == 0, "a player on the machine before a take");

	atl_test_media_take_sink();
	source.path = "/nonexistent/player";
	struct media_player *missing = atl_media_player_open(2, &source);
	check(player_was(1, 2, MEDIA_PLAYER_ERROR) && player_a == MEDIA_PLAYER_ERROR_UNKNOWN && player_b == MEDIA_PLAYER_ERROR_IO,
	      "a missing file fails inside the open");
	source.path = sound_file("empty", 0);
	struct media_player *empty = atl_media_player_open(3, &source);
	unlink(source.path);
	check(player_was(2, 3, MEDIA_PLAYER_ERROR), "so does an empty one");
	atl_media_player_close(missing);
	atl_media_player_close(empty);

	source.path = sound_file("second", 48000);
	struct media_player *player = atl_media_player_open(4, &source);
	unlink(source.path);
	check(player_was(3, 4, MEDIA_PLAYER_PREPARED) && player_a == 1000, "a second of frames prepares inside the open");
	atl_test_media_step(4800);
	check(atl_media_player_position(player) == 0, "it plays only once started");
	check(atl_test_media_playing_players() == 0, "nor counts as playing");
	atl_media_player_start(player);
	atl_test_media_step(4800);
	check(atl_media_player_position(player) == 100, "on the sink's steps");
	check(atl_test_media_playing_players() == 1, "it counts as playing");
	atl_media_player_pause(player);
	check(atl_test_media_playing_players() == 0, "not while paused");
	atl_test_media_step(4800);
	check(atl_media_player_position(player) == 100, "a paused one holds");
	atl_media_player_seek(player, 900, MEDIA_PLAYER_SEEK_CLOSEST);
	check(player_was(4, 4, MEDIA_PLAYER_SEEKED) && atl_media_player_position(player) == 900, "a seek is done inside the call");
	check(atl_media_player_speed(player, 2), "a speed");
	atl_media_player_start(player);
	atl_test_media_step(2399);
	check(player_events == 4, "at twice the speed, not yet at its end");
	atl_test_media_step(1);
	check(player_was(5, 4, MEDIA_PLAYER_COMPLETED) && atl_media_player_position(player) == 1000, "it ends once, holding there");
	atl_test_media_step(48000);
	check(player_events == 5, "and tells it once");
	atl_media_player_speed(player, 1);
	atl_media_player_loop(player, true);
	atl_media_player_start(player);
	atl_test_media_step(2 * 48000 + 4800);
	check(player_events == 5 && atl_media_player_position(player) == 100, "from its start again, looping with no end");
	atl_media_player_loop(player, false);
	atl_test_media_step(48000);
	check(player_was(6, 4, MEDIA_PLAYER_COMPLETED), "its loop off, it ends");
	atl_media_player_start(player);
	atl_test_media_step(4800);
	check(atl_media_player_position(player) == 100, "a start after the end plays from the start");
	atl_media_player_seek(player, 1000, MEDIA_PLAYER_SEEK_CLOSEST);
	atl_media_player_start(player);
	atl_test_media_step(480);
	check(player_was(8, 4, MEDIA_PLAYER_COMPLETED), "a seek to the end while it plays ends it");
	atl_media_player_seek(player, 1000, MEDIA_PLAYER_SEEK_CLOSEST);
	atl_media_player_start(player);
	atl_test_media_step(480);
	check(player_was(10, 4, MEDIA_PLAYER_COMPLETED), "after a seek to the end a start only ends again");
	float left, right;
	check(atl_test_media_player_gain(&left, &right) && left == 1 && right == 1, "a player opens at full gain");
	atl_media_player_gain(player, 0.25f, 0.5f);
	check(atl_test_media_player_gain(&left, &right) && left == 0.25f && right == 0.5f, "and keeps the one it is given");
	atl_media_player_close(player);
	check(!atl_test_media_player_gain(&left, &right), "no open player, no gain");
	check(machine_players == 1 && machine_player_calls == 7, "no call on a sink player reaches the machine");
	atl_test_media_release_sink();
	atl_media_player_close(machine);
	check(machine_player_calls == 8, "the machine's player closes on the machine");
}

static int realtime(void)
{
	setenv("ATL_TEST_MEDIA_SINK", "realtime", 1);
	struct media_out *out = atl_media_out_open(10000, 1, MEDIA_ENCODING_PCM_16, 10000);
	check(machine_opens == 0, "ATL_TEST_MEDIA_SINK=realtime: streams open on the sink from the start");
	atl_media_out_write(out, silence, 1000);
	atl_media_out_start(out);
	int64_t before = now_ms();
	sleep_ms(50);
	uint64_t played = atl_media_out_played(out);
	int64_t elapsed = now_ms() - before;
	check(played >= 300 && played <= (uint64_t)elapsed * 10 + 10, "it plays on the monotonic clock, at its rate");
	atl_test_media_take_sink();
	atl_test_media_release_sink();
	atl_media_out_open(10000, 1, MEDIA_ENCODING_PCM_16, 10000);
	check(machine_opens == 0, "a release goes back to the real-time sink");

	const char *path = sound_file("tenth", 4800);
	struct media_sound *sound = atl_media_sound_load(path, 5);
	unlink(path);
	check(loaded_count == 1 && loaded_token == 5 && loaded_ok && machine_sounds == 0, "a real-time sink sound loads at once");
	struct media_voice *voice = atl_media_voice_play(sound, 1, 1, 0, 1);
	check(atl_media_voice_active(voice), "its voice plays");
	sleep_ms(150);
	check(!atl_media_voice_active(voice), "for its 100 ms on the monotonic clock");
	atl_media_voice_stop(voice);
	atl_media_sound_unload(sound);

	struct media_player_source source = {.path = sound_file("tenth", 4800)};
	struct media_player *longer = atl_media_player_open(6, &source);
	struct media_player *player = atl_media_player_open(7, &source);
	unlink(source.path);
	check(player_was(2, 7, MEDIA_PLAYER_PREPARED) && player_a == 100 && machine_players == 0, "a real-time sink player prepares");
	before = now_ms();
	atl_media_player_speed(longer, 0.5f);
	atl_media_player_start(longer);
	atl_media_player_start(player);
	while (player_events < 3 && now_ms() - before < 5000)
		sleep_ms(1);
	check(player_was(3, 7, MEDIA_PLAYER_COMPLETED) && now_ms() - before >= 100, "it ends by itself after its 100 ms");
	while (player_events < 4 && now_ms() - before < 5000)
		sleep_ms(1);
	check(player_was(4, 6, MEDIA_PLAYER_COMPLETED) && now_ms() - before >= 200, "one at half speed after 200 ms");
	atl_media_player_start(player);
	atl_media_player_close(player);
	sleep_ms(150);
	check(player_events == 4, "a closed one tells no end");
	atl_media_player_close(longer);
	return failures;
}

int main(void)
{
	alarm(30);
	pid_t child = fork();
	if (child == 0)
		_exit(realtime() ? 1 : 0);
	int status;
	waitpid(child, &status, 0);
	check(WIFEXITED(status) && WEXITSTATUS(status) == 0, "the real-time sink's checks");
	stepped();
	sounds();
	players();
	microphone();
	speech();
	check(atl_test_media_session() == -1, "no session before the first");
	atl_media_session_set(MEDIA_SESSION_DUCK, true);
	check(atl_test_media_session() == 6 && backend_session == 6, "the session goes to the backend and stays readable");
	atl_media_session_set(MEDIA_SESSION_TAKE, false);
	check(atl_test_media_session() == 1 && backend_session == 1, "the last session");
	atl_media_session_set(MEDIA_SESSION_TAKE, false);
	check(atl_test_media_session_sets() == 3, "every set counts, an unchanged one too");
	check(atl_media_session_try(MEDIA_SESSION_DUCK, false) == MEDIA_SESSION_TAKEN
	          && atl_media_session_try(MEDIA_SESSION_TAKE, false) == MEDIA_SESSION_KEPT && backend_tries == 2,
	      "a try is the backend's");
	atl_test_media_activation(MEDIA_SESSION_TAKEN);
	check(atl_media_session_try(MEDIA_SESSION_TAKE, false) == MEDIA_SESSION_TAKEN && backend_tries == 2 && ends == 1 && !resumes,
	      "a hook's take-over upcalls the end");
	atl_test_media_activation(MEDIA_SESSION_NONE);
	check(atl_media_session_try(MEDIA_SESSION_TAKE, false) == MEDIA_SESSION_NONE && ends == 1 && resumes == 1,
	      "a hook's end before the try, with should_resume");
	atl_test_media_activation(MEDIA_SESSION_KEPT);
	check(atl_media_session_try(MEDIA_SESSION_DUCK, false) == MEDIA_SESSION_KEPT && backend_tries == 2 && ends == 1 && resumes == 1,
	      "a hook's refusal");
	atl_test_media_activation(-1);
	check(atl_media_session_try(MEDIA_SESSION_DUCK, false) == MEDIA_SESSION_TAKEN && backend_tries == 3, "the backend's again");
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}

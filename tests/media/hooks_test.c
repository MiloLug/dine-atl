/* The media slot's test hooks in front of a fake backend: the machine's output until a take, then
 * the test sink's stepped streams, which play only stepped frames (a stop's play-out, pause,
 * flush, a starved stream's lost steps, a wait woken by a step), never reach the machine and answer
 * none's rate; each stream stays with the side it opened on; a release back to the machine, or to
 * the real-time sink ATL_TEST_MEDIA_SINK=realtime started the process with; the rendered count. */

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

// in a child: ATL_TEST_MEDIA_SINK is read once per process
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
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}

/* SPDX-License-Identifier: MIT */
/* The NDK looper (src/libandroid/looper.c) on the glib main loop, as app native code meets it:
 * fds added to the main thread's ALooper fire while GLib's loop runs. */

#define _GNU_SOURCE // pipe2

// android/looper.h marks ALooper_pollAll with bionic's __REMOVED_IN, which glibc lacks
#ifndef __REMOVED_IN
#define __REMOVED_IN(api)
#endif
#include <android/looper.h>
#include <fcntl.h>
#include <glib.h>
#include <pthread.h>
#include <stdio.h>
#include <unistd.h>

#include "src/libandroid/looper.h"
#include "src/slots/loop.h"

static int failed;
#define CHECK(condition) do { \
		if (!(condition)) { \
			printf("%s:%d: %s\n", __FILE__, __LINE__, #condition); \
			failed = 1; \
		} \
	} while (0)

void atl_upcall_looper_loop(void) {}

static int calls;
static int last_events;
static int callback_result;

static int callback(int fd, int events, void *data)
{
	char c;
	if (read(fd, &c, 1) != 1)
		return 0;
	calls++;
	last_events = events;
	return callback_result;
}

static void run_until(int want, int ms)
{
	gint64 end = g_get_monotonic_time() + ms * 1000;
	while (calls < want && g_get_monotonic_time() < end) {
		while (g_main_context_iteration(NULL, FALSE))
			;
		g_usleep(1000);
	}
}

static void *poll_forever(void *data)
{
	struct loop_worker *worker = loop_worker_new();
	g_atomic_pointer_set((struct loop_worker **)data, worker);
	loop_worker_poll(worker, -1);
	return NULL;
}

int main(void)
{
	loop_main_prepare();
	ALooper *looper = ALooper_forThread();
	CHECK(looper != NULL);
	int pipe_fds[2];
	CHECK(pipe2(pipe_fds, O_NONBLOCK) == 0); // a read of a byte a callback took fails, not hangs

	// a callback that keeps its fd fires with ALOOPER_EVENT_INPUT, once per byte
	callback_result = 1;
	CHECK(ALooper_addFd(looper, pipe_fds[0], 0, ALOOPER_EVENT_INPUT, callback, NULL) == 1);
	CHECK(write(pipe_fds[1], "a", 1) == 1);
	run_until(1, 1000);
	CHECK(calls == 1);
	CHECK(last_events & ALOOPER_EVENT_INPUT);
	CHECK(write(pipe_fds[1], "b", 1) == 1);
	run_until(2, 1000);
	CHECK(calls == 2);

	// removeFd stops it
	CHECK(ALooper_removeFd(looper, pipe_fds[0]) == 1);
	CHECK(write(pipe_fds[1], "c", 1) == 1);
	run_until(3, 200);
	CHECK(calls == 2);
	char c;
	CHECK(read(pipe_fds[0], &c, 1) == 1);

	// a callback returning 0 is removed
	callback_result = 0;
	CHECK(ALooper_addFd(looper, pipe_fds[0], 0, ALOOPER_EVENT_INPUT, callback, NULL) == 1);
	CHECK(write(pipe_fds[1], "d", 1) == 1);
	run_until(3, 1000);
	CHECK(calls == 3);
	CHECK(write(pipe_fds[1], "e", 1) == 1);
	run_until(4, 200);
	CHECK(calls == 3);
	CHECK(ALooper_removeFd(looper, pipe_fds[0]) == 0);

	// the main looper takes no fd without a callback, and the process goes on
	CHECK(ALooper_addFd(looper, pipe_fds[0], 1, ALOOPER_EVENT_INPUT, NULL, NULL) == -1);

	// a worker idles exactly while it polls
	struct loop_worker *worker = NULL;
	pthread_t thread;
	pthread_create(&thread, NULL, poll_forever, &worker);
	gint64 end = g_get_monotonic_time() + 1000 * 1000;
	while (!(g_atomic_pointer_get(&worker) && loop_worker_is_idling(g_atomic_pointer_get(&worker))) && g_get_monotonic_time() < end)
		g_usleep(1000);
	CHECK(worker && loop_worker_is_idling(worker));
	loop_worker_wake(worker);
	pthread_join(thread, NULL);
	CHECK(!loop_worker_is_idling(worker));
	loop_worker_free(worker);

	if (!failed)
		printf("all checks passed\n");
	return failed;
}

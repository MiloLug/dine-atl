/* SPDX-License-Identifier: MIT */
/* MessageQueue's native poll beside the end of the thread's app, over a fake loop slot. */
#include <stdbool.h>
#include <stdio.h>

#include <art_embedder.h>

#include "src/slots/loop.h"
#include "jni_calls.h"

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_os_MessageQueue.h"
#include "src/api-impl-jni/util.h"

static int failures;

#define CHECK(ok) check_at(__LINE__, ok, #ok)

static void check_at(int line, bool ok, const char *what)
{
	if (ok)
		return;
	failures++;
	printf("FAIL: line %d: %s\n", line, what);
}

static bool stopping, stops_in_the_wait, has_main;
static int polls, polled_ms, schedules;

bool art_thread_is_stopping(void)
{
	return stopping;
}

struct loop_main *loop_main_current(void)
{
	return has_main ? (struct loop_main *)&has_main : NULL;
}

struct loop_worker *loop_worker_new(void)
{
	return (struct loop_worker *)&polls;
}

void loop_worker_free(struct loop_worker *worker) {}
void loop_worker_wake(struct loop_worker *worker) {}
void loop_main_wake(struct loop_main *loop) {}

void loop_worker_poll(struct loop_worker *worker, int timeout_ms)
{
	polls++;
	polled_ms = timeout_ms;
	stopping |= stops_in_the_wait;
}

bool loop_worker_is_idling(struct loop_worker *worker)
{
	return false;
}

void loop_main_schedule(struct loop_main *loop, int delay_ms)
{
	schedules++;
}

bool loop_main_yield(struct loop_main *loop)
{
	return false;
}

struct loop_main *loop_main_prepare(void)
{
	return NULL;
}

void exit_on_exception(JNIEnv *env) {}

static bool poll_once(jlong queue, int timeout_ms)
{
	polls = polled_ms = 0;
	return Java_android_os_MessageQueue_nativePollOnce(NULL, NULL, queue, timeout_ms, true);
}

int main(void)
{
	jlong queue = Java_android_os_MessageQueue_nativeInit(NULL, NULL);
	CHECK(!poll_once(queue, -1) && polls == 1 && polled_ms == -1);
	CHECK(!poll_once(queue, 0) && polls == 1 && polled_ms == 0);
	stops_in_the_wait = true;
	CHECK(poll_once(queue, -1) == ATL_ONE_PROCESS && polls == 1);
	CHECK(poll_once(queue, -1) == ATL_ONE_PROCESS && polls == !ATL_ONE_PROCESS); // stopped before the wait
	CHECK(poll_once(queue, 0) == ATL_ONE_PROCESS && polls == !ATL_ONE_PROCESS);
	Java_android_os_MessageQueue_nativeDestroy(NULL, NULL, queue);

	has_main = true;
	queue = Java_android_os_MessageQueue_nativeInit(NULL, NULL);
	CHECK(!poll_once(queue, 0) && poll_once(queue, -1) && !schedules && poll_once(queue, 5) && schedules == 1 && !polls);
	Java_android_os_MessageQueue_nativeDestroy(NULL, NULL, queue);
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}

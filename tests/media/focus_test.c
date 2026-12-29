/* SPDX-License-Identifier: MIT */
/* The host's interruptions on their way to ATLAudioFocus (media_focus.c): events queue in order
 * and come as deliveries to every joined app's loop; a doubled began and a stray end drop; with no
 * app joined only the change from the state taken last waits; an ended app joins no more. Main
 * loops are a queue the test reads. */

#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>

#include "src/slots/loop.h"
#include "src/shared/media_focus.h"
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

static char apps[4];
#define APP(i) ((struct atl_app *)&apps[i])

struct post {
	void (*fn)(void *data);
	void *data;
};
static struct post posts[64];
static int n_posts;

struct loop_main *atl_app_loop(struct atl_app *app)
{
	return (struct loop_main *)app;
}

bool loop_main_post(struct loop_main *loop, void (*fn)(void *data), void *data)
{
	if (n_posts == 64)
		return false;
	posts[n_posts++] = (struct post){fn, data};
	return true;
}

static struct atl_app *delivered[64];
static int n_delivered;

void media_focus_deliver(struct atl_app *app)
{
	delivered[n_delivered++] = app;
}

void media_java_app_end(struct atl_app *app) {}

static void run_posts(void)
{
	n_delivered = 0;
	for (int i = 0; i < n_posts; i++)
		posts[i].fn(posts[i].data);
	n_posts = 0;
}

// the events taken, as a string: B<gain> began, R an end that resumes, E one that doesn't
static const char *take(void)
{
	static char text[64];
	int n;
	int *events = media_focus_take(&n);
	int at = 0;
	for (int i = 0; i < n; i++) {
		if (events[i] & MEDIA_FOCUS_HOST_BEGAN)
			at += snprintf(text + at, sizeof(text) - at, "B%d", events[i] >> MEDIA_FOCUS_HOST_GAIN_SHIFT);
		else
			at += snprintf(text + at, sizeof(text) - at, "%c", events[i] & MEDIA_FOCUS_HOST_RESUME ? 'R' : 'E');
	}
	text[at] = 0;
	free(events);
	return text;
}

static bool is(const char *a, const char *b)
{
	while (*a && *a == *b)
		a++, b++;
	return *a == *b;
}

static void no_app_joined(void)
{
	atl_upcall_media_interruption(true, false);
	check(n_posts == 0, "no app joined: no delivery");
	atl_upcall_media_interruption(false, true);
	atl_upcall_media_interruption(true, false);
	atl_upcall_media_interruption(false, false);
	check(is(take(), ""), "no app joined: interruptions that came and went leave nothing");
	atl_upcall_media_interruption(true, false);
	atl_upcall_media_interruption(false, true);
	atl_upcall_media_interruption(true, false);
	check(is(take(), "B2"), "no app joined: the one began from the state taken last, with an interruption's gain");
	media_focus_host_event(false, true, 0);
	check(is(take(), "R"), "no app joined: its end");
}

static void joined_apps(void)
{
	media_focus_join(APP(0));
	media_focus_join(APP(1));
	media_focus_join(APP(0));
	media_focus_host_event(true, false, 3);
	check(n_posts == 2, "a delivery for each joined app, once each");
	run_posts();
	check(n_delivered == 2 && delivered[0] != delivered[1], "to each joined app's loop");
	atl_upcall_media_interruption(true, false);
	check(n_posts == 0, "a began while interrupted is dropped");
	atl_upcall_media_interruption(false, false);
	atl_upcall_media_interruption(false, true);
	check(n_posts == 2, "a stray end is dropped");
	atl_upcall_media_interruption(true, false);
	atl_upcall_media_interruption(false, true);
	run_posts();
	check(is(take(), "B3EB2R"), "joined: every event waits, in order");
	check(is(take(), ""), "a take empties the queue");
}

static void ended_apps(void)
{
	end_app(APP(0), media_focus_app_end);
	media_focus_join(APP(0));
	atl_upcall_media_interruption(true, false);
	check(n_posts == 1 && posts[0].data == APP(1), "an ended app gets no delivery and joins no more");
	end_app(APP(1), media_focus_app_end);
	run_posts();
	atl_upcall_media_interruption(false, true);
	atl_upcall_media_interruption(true, false);
	check(n_posts == 0 && is(take(), "B2"), "after the last app's end, the queue collapses to the change from the state taken");
}

int main(void)
{
	alarm(10);
	no_app_joined();
	joined_apps();
	ended_apps();
	printf("%s: %d failure(s)\n", failures ? "FAIL" : "ok", failures);
	return failures ? 1 : 0;
}

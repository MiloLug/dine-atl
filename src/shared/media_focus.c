/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdlib.h>

#include "src/slots/loop.h"

#include "media_focus.h"
#include "upcall.h"

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct atl_app **joined; // under lock, as the rest
static int n_joined, cap_joined;
// never shrinks; a pointer here names its ended app only because no atl_app is ever freed
static struct atl_app **ended_apps;
static int n_ended_apps;
static int *events;
static int n_events, cap_events;
static bool interrupted;       // after every event
static bool taken_interrupted; // after the events taken

static bool ended(struct atl_app *app)
{
	for (int i = 0; i < n_ended_apps; i++) {
		if (ended_apps[i] == app)
			return true;
	}
	return false;
}

static void push(int event)
{
	if (n_events == cap_events) {
		cap_events = cap_events ? 2 * cap_events : 4;
		events = realloc(events, cap_events * sizeof(*events));
		if (!events)
			abort();
	}
	events[n_events++] = event;
}

static void deliver(void *data)
{
	media_focus_deliver(data);
}

void media_focus_host_event(bool began, bool should_resume, int gain)
{
	pthread_mutex_lock(&lock);
	if (began == interrupted) {
		pthread_mutex_unlock(&lock);
		return;
	}
	interrupted = began;
	int event = began ? MEDIA_FOCUS_HOST_BEGAN | gain << MEDIA_FOCUS_HOST_GAIN_SHIFT : should_resume ? MEDIA_FOCUS_HOST_RESUME : 0;
	if (n_joined == 0) {
		n_events = 0;
		if (interrupted != taken_interrupted)
			push(event);
	} else {
		push(event);
	}
	for (int i = 0; i < n_joined; i++)
		loop_main_post(atl_app_loop(joined[i]), deliver, joined[i]);
	pthread_mutex_unlock(&lock);
}

void atl_upcall_media_interruption(bool began, bool should_resume)
{
	media_focus_host_event(began, should_resume, MEDIA_FOCUS_HOST_GAIN);
}

void media_focus_join(struct atl_app *app)
{
	pthread_mutex_lock(&lock);
	bool known = ended(app);
	for (int i = 0; i < n_joined && !known; i++)
		known = joined[i] == app;
	if (!known) {
		if (n_joined == cap_joined) {
			cap_joined = cap_joined ? 2 * cap_joined : 4;
			joined = realloc(joined, cap_joined * sizeof(*joined));
			if (!joined)
				abort();
		}
		joined[n_joined++] = app;
	}
	pthread_mutex_unlock(&lock);
}

int *media_focus_take(int *n)
{
	pthread_mutex_lock(&lock);
	int *taken = events;
	*n = n_events;
	events = NULL;
	n_events = cap_events = 0;
	taken_interrupted = interrupted;
	pthread_mutex_unlock(&lock);
	return taken;
}

void media_focus_app_end(struct atl_app *app)
{
	pthread_mutex_lock(&lock);
	for (int i = 0; i < n_joined; i++) {
		if (joined[i] == app) {
			joined[i] = joined[--n_joined];
			break;
		}
	}
	if (!ended(app)) {
		struct atl_app **grown = realloc(ended_apps, (n_ended_apps + 1) * sizeof(*grown));
		if (!grown)
			abort();
		ended_apps = grown;
		ended_apps[n_ended_apps++] = app;
	}
	pthread_mutex_unlock(&lock);
}

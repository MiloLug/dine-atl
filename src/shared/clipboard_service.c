/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdlib.h>

#include "src/slots/loop.h"

#include "clipboard_service.h"
#include "system_hooks.h"
#include "upcall.h"

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct atl_app **watchers; // under lock, as the rest
static int n_watchers, cap_watchers;
// never shrinks; a pointer here names its ended app only because no atl_app is ever freed
static struct atl_app **ended_apps; // a watch made for one is dropped
static int n_ended_apps;

static bool ended(struct atl_app *app)
{
	for (int i = 0; i < n_ended_apps; i++) {
		if (ended_apps[i] == app)
			return true;
	}
	return false;
}

static void drop(struct atl_app *app)
{
	for (int i = 0; i < n_watchers; i++) {
		if (watchers[i] == app) {
			watchers[i] = watchers[--n_watchers];
			return;
		}
	}
}

void clipboard_service_watch(struct atl_app *app, bool watch)
{
	pthread_mutex_lock(&lock);
	drop(app);
	if (watch && !ended(app)) {
		if (n_watchers == cap_watchers) {
			cap_watchers = cap_watchers ? 2 * cap_watchers : 4;
			watchers = realloc(watchers, cap_watchers * sizeof(*watchers));
			if (!watchers)
				abort();
		}
		watchers[n_watchers++] = app;
	}
	pthread_mutex_unlock(&lock);
}

void clipboard_service_app_end(struct atl_app *app)
{
	pthread_mutex_lock(&lock);
	drop(app);
	if (!ended(app)) {
		struct atl_app **grown = realloc(ended_apps, (n_ended_apps + 1) * sizeof(*grown));
		if (!grown)
			abort();
		ended_apps = grown;
		ended_apps[n_ended_apps++] = app;
	}
	pthread_mutex_unlock(&lock);
}

struct delivery {
	struct atl_app *app;
	uint64_t count;
};

static void deliver(void *data)
{
	struct delivery *delivery = data;
	clipboard_service_deliver(delivery->app, delivery->count);
	free(delivery);
}

/* The count read here, not at delivery, gives each change its call, as AOSP's listeners get one
 * per change. UIKit's thread calls it after a text field's Copy: only short locks, none held
 * across a wait. */
void atl_upcall_clipboard_changed(void)
{
	uint64_t count = atl_system_clipboard_count();
	pthread_mutex_lock(&lock);
	for (int i = 0; i < n_watchers; i++) {
		struct delivery *delivery = malloc(sizeof(*delivery));
		if (!delivery)
			abort();
		*delivery = (struct delivery){watchers[i], count};
		if (!loop_main_post(atl_app_loop(watchers[i]), deliver, delivery))
			free(delivery);
	}
	pthread_mutex_unlock(&lock);
}

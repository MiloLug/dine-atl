/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdbool.h>
#include <stdlib.h>

#include "connectivity_service.h"
#include "upcall.h"

struct connectivity_watch {
	struct connectivity_watch *next;
	struct atl_app *app;
	void (*signal)(void *owner);
	void (*release)(void *owner);
	void *owner;
};

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct connectivity_watch *watches;
// never shrinks; a pointer here names its ended app only because no atl_app is ever freed
static struct atl_app **ended_apps; // a watch made for one is released at once
static int n_ended_apps;

static bool ended(struct atl_app *app)
{
	for (int i = 0; i < n_ended_apps; i++) {
		if (app && ended_apps[i] == app)
			return true;
	}
	return false;
}

void connectivity_service_watch(struct atl_app *app, void (*signal)(void *owner),
                                void (*release)(void *owner), void *owner)
{
	pthread_mutex_lock(&lock);
	if (ended(app)) {
		release(owner);
		pthread_mutex_unlock(&lock);
		return;
	}
	struct connectivity_watch *watch = malloc(sizeof(*watch));
	if (!watch)
		abort();
	*watch = (struct connectivity_watch){
		.next = watches, .app = app, .signal = signal, .release = release, .owner = owner};
	watches = watch;
	pthread_mutex_unlock(&lock);
}

void connectivity_service_app_end(struct atl_app *app)
{
	pthread_mutex_lock(&lock);
	if (!ended(app)) {
		struct atl_app **grown = realloc(ended_apps, (n_ended_apps + 1) * sizeof(*grown));
		if (!grown)
			abort();
		ended_apps = grown;
		ended_apps[n_ended_apps++] = app;
	}
	for (struct connectivity_watch **link = &watches; *link;) {
		struct connectivity_watch *watch = *link;
		if (watch->app != app) {
			link = &watch->next;
			continue;
		}
		*link = watch->next;
		watch->release(watch->owner);
		free(watch);
	}
	pthread_mutex_unlock(&lock);
}

void atl_upcall_network_changed(void)
{
	pthread_mutex_lock(&lock);
	for (struct connectivity_watch *watch = watches; watch; watch = watch->next)
		watch->signal(watch->owner);
	pthread_mutex_unlock(&lock);
}

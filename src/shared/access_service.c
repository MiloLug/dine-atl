/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdbool.h>
#include <stdlib.h>

#include "access_service.h"
#include "device_hooks.h"
#include "upcall.h"

struct access_wait {
	struct access_wait *next;
	struct atl_app *app;
	enum device_access_kind kind;
	void (*done)(void *owner);
	void (*release)(void *owner);
	void *owner;
};

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct access_wait *waits; // oldest first
static bool asking[DEVICE_ACCESS_KINDS];
// never shrinks; a pointer here names its ended app only because no atl_app is ever freed
static struct atl_app **ended_apps; // a wait made for one is released at once
static int n_ended_apps;

static bool ended(struct atl_app *app)
{
	for (int i = 0; i < n_ended_apps; i++) {
		if (app && ended_apps[i] == app)
			return true;
	}
	return false;
}

void access_service_wait(struct atl_app *app, enum device_access_kind kind, void (*done)(void *owner),
                         void (*release)(void *owner), void *owner)
{
	pthread_mutex_lock(&lock);
	if (ended(app)) {
		release(owner);
		pthread_mutex_unlock(&lock);
		return;
	}
	struct access_wait *wait = malloc(sizeof(*wait));
	if (!wait)
		abort();
	*wait = (struct access_wait){.app = app, .kind = kind, .done = done, .release = release, .owner = owner};
	struct access_wait **last = &waits;
	while (*last)
		last = &(*last)->next;
	*last = wait;
	bool ask = !asking[kind];
	asking[kind] = true;
	pthread_mutex_unlock(&lock);
	// the request's upcall may come on this thread before it returns
	if (ask)
		atl_device_access_request(kind);
}

void access_service_app_end(struct atl_app *app)
{
	pthread_mutex_lock(&lock);
	if (!ended(app)) {
		struct atl_app **grown = realloc(ended_apps, (n_ended_apps + 1) * sizeof(*grown));
		if (!grown)
			abort();
		ended_apps = grown;
		ended_apps[n_ended_apps++] = app;
	}
	for (struct access_wait **link = &waits; *link;) {
		struct access_wait *wait = *link;
		if (wait->app != app) {
			link = &wait->next;
			continue;
		}
		*link = wait->next;
		wait->release(wait->owner);
		free(wait);
	}
	pthread_mutex_unlock(&lock);
}

void atl_upcall_device_access_changed(int kind)
{
	pthread_mutex_lock(&lock);
	asking[kind] = false;
	for (struct access_wait **link = &waits; *link;) {
		struct access_wait *wait = *link;
		if (wait->kind != (enum device_access_kind)kind) {
			link = &wait->next;
			continue;
		}
		*link = wait->next;
		wait->done(wait->owner);
		free(wait);
	}
	pthread_mutex_unlock(&lock);
}

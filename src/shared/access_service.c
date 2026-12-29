/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdbool.h>
#include <stdlib.h>

#include "access_service.h"
#include "app_services.h"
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

void access_service_wait(struct atl_app *app, enum device_access_kind kind, void (*done)(void *owner),
                         void (*release)(void *owner), void *owner)
{
	pthread_mutex_lock(&lock);
	if (atl_app_services_over(app)) {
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

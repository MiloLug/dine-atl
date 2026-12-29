/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdbool.h>
#include <stdlib.h>

#include "app_services.h"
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

bool connectivity_service_watch(struct atl_app *app, void (*signal)(void *owner),
                                void (*release)(void *owner), void *owner)
{
	pthread_mutex_lock(&lock);
	if (atl_app_services_over(app)) {
		pthread_mutex_unlock(&lock);
		return false;
	}
	struct connectivity_watch *watch = malloc(sizeof(*watch));
	if (!watch)
		abort();
	*watch = (struct connectivity_watch){
		.next = watches, .app = app, .signal = signal, .release = release, .owner = owner};
	watches = watch;
	pthread_mutex_unlock(&lock);
	return true;
}

void connectivity_service_app_end(struct atl_app *app)
{
	pthread_mutex_lock(&lock);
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

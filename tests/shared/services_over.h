/* SPDX-License-Identifier: MIT */
/* app.c's atl_app_services_over for a test of one service, whose apps are any pointers. */
#ifndef TESTS_SERVICES_OVER_H
#define TESTS_SERVICES_OVER_H

#include <pthread.h>
#include <stdbool.h>
#include <stdlib.h>

#include "src/shared/app_services.h"

static pthread_mutex_t over_lock = PTHREAD_MUTEX_INITIALIZER;
static struct atl_app **over;
static size_t n_over;

bool atl_app_services_over(struct atl_app *app)
{
	bool found = false;
	pthread_mutex_lock(&over_lock);
	for (size_t i = 0; app && i < n_over; i++)
		found |= over[i] == app;
	pthread_mutex_unlock(&over_lock);
	return found;
}

/* The end of app, as atl_app_services_end has it for a service. */
static void end_app(struct atl_app *app, void (*service_app_end)(struct atl_app *app))
{
	pthread_mutex_lock(&over_lock);
	over = realloc(over, (n_over + 1) * sizeof(*over));
	if (!over)
		abort();
	over[n_over++] = app;
	pthread_mutex_unlock(&over_lock);
	service_app_end(app);
}

#endif

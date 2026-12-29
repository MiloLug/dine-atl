/* SPDX-License-Identifier: MIT */
#include "test_ends.h"

#if ATL_ONE_PROCESS
#include <pthread.h>
#include <stdatomic.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "app.h"
#include "app_end.h"

static struct atl_app *_Atomic first;
static struct atl_app *_Atomic was_held;
static struct atl_app *_Atomic hangs;
static struct atl_app *_Atomic holds_end;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t changed = PTHREAD_COND_INITIALIZER;
static bool open;

void atl_test_start_at(struct atl_app *app, const char *step)
{
	const char *held = getenv("ATL_HOLD_START");
	struct atl_app *none = NULL;
	if (!held || (!atomic_compare_exchange_strong(&first, &none, app) && none != app) || strcmp(held, step))
		return;
	printf("atl: start held at %s\n", step);
	fflush(stdout);
	was_held = app;
	while (!atl_app_has_ended(app))
		usleep(5000);
}

static bool main_is_over(const struct atl_app *app)
{
	return app->main_over;
}

void atl_test_before_stop(struct atl_app *app)
{
	if (app == was_held)
		atl_app_end_wait(app, main_is_over, 2000);
}

void atl_test_block(void)
{
	pthread_mutex_lock(&lock);
	while (!open)
		pthread_cond_wait(&changed, &lock);
	pthread_mutex_unlock(&lock);
}

void atl_test_unblock(void)
{
	pthread_mutex_lock(&lock);
	open = true;
	pthread_cond_broadcast(&changed);
	pthread_mutex_unlock(&lock);
}

void atl_test_hang_clean_up(struct atl_app *app)
{
	hangs = app;
}

void atl_test_clean_up(struct atl_app *app)
{
	if (app == hangs)
		atl_test_block();
}

void atl_test_hold_end(struct atl_app *app)
{
	holds_end = app;
}

void atl_test_before_ended(struct atl_app *app)
{
	if (app == holds_end)
		atl_test_block();
}

void atl_test_let_go(const char *name)
{
	fprintf(stderr, "atl: let go: %s\n", name);
}
#endif

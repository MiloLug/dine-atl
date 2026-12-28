/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>

#include "src/shared/app.h"
#include "src/shared/nav.h"
#include "src/shared/upcall.h"
#include "src/slots/host.h"
#include "src/slots/loop.h"

#include "host_cli.h"

/* The process's apps, numbered from 1 as they were added. */
struct hosted {
	struct hosted *next;
	struct atl_app *app;
	const char *name; // what a start that failed was given
	int number;
	bool ended;       // under lock
};
static struct hosted *hosted; // the newest first; under lock
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t ends_changed = PTHREAD_COND_INITIALIZER;
static int n_running; // under lock, as exit_status
static int exit_status; // of the first app that ended with another than 0

int cli_host_add(struct atl_app *app, const char *name)
{
	struct hosted *added = malloc(sizeof(*added));
	if (!added)
		abort();
	pthread_mutex_lock(&lock);
	int number = !hosted ? 1 : n_running ? hosted->number + 1 : 0;
	if (number) {
		*added = (struct hosted){.next = hosted, .app = app, .name = name, .number = number};
		hosted = added;
		n_running++;
	}
	pthread_mutex_unlock(&lock);
	if (!number)
		free(added);
	return number;
}

static struct hosted *hosted_of(const struct atl_app *app)
{
	pthread_mutex_lock(&lock);
	struct hosted *at = hosted;
	while (at->app != app)
		at = at->next;
	pthread_mutex_unlock(&lock);
	return at;
}

bool cli_host_ended(const struct atl_app *app)
{
	const struct hosted *at = hosted_of(app);
	pthread_mutex_lock(&lock);
	bool ended = at->ended;
	pthread_mutex_unlock(&lock);
	return ended;
}

int cli_host_wait(void)
{
	pthread_mutex_lock(&lock);
	while (n_running)
		pthread_cond_wait(&ends_changed, &lock);
	int status = exit_status;
	pthread_mutex_unlock(&lock);
	return status;
}

void host_app_ending(struct atl_app *app)
{
	if (!ATL_ONE_PROCESS)
		return;
	const struct hosted *ending = hosted_of(app);
	printf("atl: app %d ending: %s\n", ending->number, atl_app_package(app) ?: ending->name);
	fflush(stdout);
}

void host_app_failed(struct atl_app *app, const struct atl_failure *failure, const char *report) {}

void host_app_ended(struct atl_app *app, const struct atl_failure *failure, const char *report, int status)
{
	struct hosted *ended = hosted_of(app);
	if (ATL_ONE_PROCESS) { // before the wait returns: the process then exits
		printf("atl: app %d ended: %s %d\n", ended->number, atl_app_package(app) ?: ended->name, status);
		fflush(stdout);
	}
	pthread_mutex_lock(&lock);
	ended->ended = true;
	n_running--;
	if (!exit_status)
		exit_status = status;
	pthread_cond_broadcast(&ends_changed);
	pthread_mutex_unlock(&lock);
}

// watchdog.c prints them
void host_app_hung(struct atl_app *app, bool start) {}
void host_app_answered(struct atl_app *app) {}
void host_vm_stuck(struct atl_app *app) {}
void host_vm_answered(struct atl_app *app) {}

void host_failed_outside(const char *report) {}

bool host_task_to_back(struct atl_app *app)
{
	return true;
}

void host_task_moved(struct atl_app *app, bool front, bool by_host)
{
	printf("host: task %s %s\n", front ? "front" : "back", by_host ? "host" : "app");
	fflush(stdout);
}

void host_keep_screen_on(struct atl_app *app, bool on)
{
	printf("host: keep screen on %d\n", on);
	fflush(stdout);
}

void host_screen_brightness(struct atl_app *app, float brightness)
{
	printf("host: brightness %.2f\n", brightness);
	fflush(stdout);
}

static void print_spans(const struct atl_span *spans, int count)
{
	if (!count)
		printf("-");
	for (int i = 0; i < count; i++)
		printf("%s%.0f-%.0f", i ? "," : "", spans[i].top, spans[i].bottom);
}

void host_gesture_exclusion_changed(struct atl_app *app, const struct atl_gesture_exclusion *exclusion)
{
	flockfile(stdout); // whole, beside other apps' main threads
	printf("host: exclusion left ");
	print_spans(exclusion->left, exclusion->left_count);
	printf(" right ");
	print_spans(exclusion->right, exclusion->right_count);
	printf("\n");
	fflush(stdout);
	funlockfile(stdout);
}

// its thread returns from loop_main_run; main.c has the rest of the end
void host_app_end(struct atl_app *app)
{
	loop_main_quit(atl_app_loop(app));
}

bool host_starts_external_services(void)
{
	return false;
}

void host_start_external_service(struct atl_app *app, struct atl_ref *intent) {}

/* SPDX-License-Identifier: MIT */
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "src/slots/loop.h"
#include "src/slots/ui.h"

#include "app.h"
#include "input.h"
#include "test_hooks.h"
#include "upcall.h"

#define BUSY_MS 1000
#define WAIT_MS 5000

/* The thread's next answer, copied into answer; false when none is left. */
static bool next_answer(char **answer)
{
	static _Thread_local const char *rest; // each app's main thread goes through the answers on its own
	if (!rest)
		rest = getenv("ATL_DIALOG_ANSWERS");
	if (!rest || !*rest)
		return false;
	size_t length = strcspn(rest, ";");
	*answer = strndup(rest, length);
	if (!*answer)
		abort();
	rest += length;
	if (*rest)
		rest++;
	return true;
}

static bool scripted(void)
{
	const char *answers = getenv("ATL_DIALOG_ANSWERS");
	return answers && *answers;
}

static void no_match(const char *title, const char *answer)
{
	fflush(stdout);
	fprintf(stderr, "dialog: no scripted answer for \"%s\" (next answer: %s)\n", title ? title : "", answer ? answer : "none");
	exit(1);
}

static bool alert_match(const struct ui_alert *alert, const char *answer, int *which)
{
	if (!strcmp(answer, "!cancel")) {
		*which = UI_DIALOG_CANCEL;
		return true;
	}
	for (int i = 0; i < 3; i++) {
		if (alert->buttons[i] && !alert->disabled[i] && !strcmp(alert->buttons[i], answer)) {
			*which = -1 - i; // DialogInterface.BUTTON_POSITIVE, NEGATIVE, NEUTRAL
			return true;
		}
	}
	for (int i = 0; i < alert->n_items; i++) {
		if (alert->items[i] && !strcmp(alert->items[i], answer)) {
			*which = i;
			return true;
		}
	}
	return false;
}

bool atl_dialog_scripted(const struct ui_alert *alert, int *which)
{
	if (!scripted())
		return false;
	char *answer = NULL;
	if (!next_answer(&answer) || !alert_match(alert, answer, which))
		no_match(alert->title, answer);
	free(answer);
	return true;
}

bool atl_dialog_answer_waits(int64_t *since)
{
	if (!scripted())
		return false;
	int64_t now = atl_uptime_ms();
	if (!*since)
		*since = now;
	return now - *since < BUSY_MS && atl_upcall_looper_message_waits();
}

static bool menu_match(const struct ui_menu_item *items, int n, const char *answer, int *index)
{
	if (!strcmp(answer, "!cancel")) {
		*index = UI_MENU_DISMISSED;
		return true;
	}
	for (int i = 0; i < n; i++) {
		if (items[i].enabled && !items[i].has_submenu && items[i].title && !strcmp(items[i].title, answer)) {
			*index = i;
			return true;
		}
	}
	return false;
}

bool atl_menu_scripted(const struct ui_menu_item *items, int n, int *index)
{
	if (!scripted())
		return false;
	char *answer = NULL;
	if (!next_answer(&answer) || !menu_match(items, n, answer, index))
		no_match("menu", answer);
	free(answer);
	return true;
}

static bool dumps(void)
{
	return getenv("ATL_DUMP_VIEWTREE") != NULL;
}

static void print_line(const char *format, const char *value)
{
	flockfile(stdout);
	printf(format, value);
	fflush(stdout);
	funlockfile(stdout);
}

// the whole dump in one write: other apps print meanwhile
static void print_tree(struct ui_window *window)
{
	char *text = NULL;
	size_t length = 0;
	FILE *out = open_memstream(&text, &length);
	if (!out)
		abort();
	ui_window_dump(window, out);
	fclose(out);
	flockfile(stdout);
	fwrite(text, 1, length, stdout);
	fflush(stdout);
	funlockfile(stdout);
	free(text);
}

void atl_test_window_ready(struct ui_window *window)
{
	if (dumps())
		print_tree(window);
}

void atl_test_dialog_freed(void)
{
	if (dumps())
		print_line("%s\n", "dialogfreed:");
}

void atl_test_drawable_freed(const char *kind)
{
	if (dumps())
		print_line("drawablefreed: %s\n", kind);
}

struct dump {
	pthread_mutex_t lock;
	pthread_cond_t done_cond;
	bool done;
	int refs; // the caller's, which may give up, and the posted run's
	struct atl_app *app;
	struct timespec posted;
	const char *problem; // NULL: it printed the tree
};

static void dump_unref(struct dump *dump) // takes over the lock
{
	bool last = --dump->refs == 0;
	pthread_mutex_unlock(&dump->lock);
	if (!last)
		return;
	pthread_cond_destroy(&dump->done_cond);
	pthread_mutex_destroy(&dump->lock);
	free(dump);
}

static void dump_finish(struct dump *dump)
{
	pthread_mutex_lock(&dump->lock);
	dump->done = true;
	pthread_cond_signal(&dump->done_cond);
	dump_unref(dump);
}

static void dump_run(void *data)
{
	struct dump *dump = data;
	if (atl_upcall_looper_message_due()) {
		struct timespec now;
		clock_gettime(CLOCK_MONOTONIC, &now);
		int64_t waited_ms = (now.tv_sec - dump->posted.tv_sec) * INT64_C(1000) + (now.tv_nsec - dump->posted.tv_nsec) / 1000000;
		if (waited_ms < BUSY_MS && loop_main_post(atl_app_loop(dump->app), dump_run, dump))
			return;
		print_line("dump: busy: %s\n", "a Java message stayed due for 1000 ms");
	}
	if (dump->app->window) {
		print_tree(dump->app->window);
	} else {
		dump->problem = "no window";
		print_line("dump: %s\n", dump->problem);
	}
	dump_finish(dump);
}

const char *atl_test_dump(struct atl_app *app)
{
	struct dump *dump = calloc(1, sizeof(*dump));
	if (!dump)
		abort();
	pthread_mutex_init(&dump->lock, NULL);
	pthread_cond_init(&dump->done_cond, NULL);
	dump->refs = 2;
	dump->app = app;
	clock_gettime(CLOCK_MONOTONIC, &dump->posted);
	if (!loop_main_post(atl_app_loop(app), dump_run, dump)) {
		print_line("dump: %s\n", "not posted");
		dump->refs = 1;
		pthread_mutex_lock(&dump->lock);
		dump_unref(dump);
		return "not posted";
	}
	struct timespec end;
	clock_gettime(CLOCK_REALTIME, &end);
	end.tv_sec += WAIT_MS / 1000;
	pthread_mutex_lock(&dump->lock);
	int error = 0;
	while (!dump->done && !error)
		error = pthread_cond_timedwait(&dump->done_cond, &dump->lock, &end);
	bool done = dump->done;
	const char *problem = dump->problem;
	dump_unref(dump);
	if (done)
		return problem;
	print_line("dump: %s\n", "timed out");
	return "timed out";
}

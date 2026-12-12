#include <errno.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "src/slots/loop.h"
#include "src/slots/ui.h"

#include "app.h"
#include "input.h"
#include "test_hooks.h"
#include "upcall.h"

// per Android main thread: each app answers its dialogs from the list's start
static __thread bool loaded, scripted;
static __thread char *rest; // the answers not given yet

static bool match(const struct ui_alert *alert, const char *answer, int *which)
{
	if (!strcmp(answer, "!cancel")) {
		*which = UI_DIALOG_CANCEL;
		return true;
	}
	for (int i = 0; i < 3; i++) {
		if (alert->buttons[i] && !alert->disabled[i] && !strcmp(alert->buttons[i], answer)) {
			*which = -1 - i;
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

// the next answer, NULL at the end; scripted: whether there are answers at all
static char *next_answer(void)
{
	if (!loaded) {
		loaded = true;
		const char *answers = getenv("ATL_DIALOG_ANSWERS");
		scripted = answers != NULL;
		rest = answers ? strdup(answers) : NULL;
	}
	return scripted && rest ? strsep(&rest, ";") : NULL;
}

// a test that waits for a click would hang until its timeout
static void no_answer(const char *what, const char *title, const char *answer)
{
	fflush(stdout);
	fprintf(stderr, "%s: no scripted answer for \"%s\" (next answer: %s)\n", what, title, answer ?: "none");
	_exit(1);
}

bool atl_dialog_scripted(const struct ui_alert *alert, int *which)
{
	char *answer = next_answer();
	if (!scripted)
		return false;
	if (answer && match(alert, answer, which))
		return true;
	no_answer("dialog", alert->title ?: "", answer);
	return false;
}

bool atl_menu_scripted(const struct ui_menu_item *items, int n, int *index)
{
	char *answer = next_answer();
	if (!scripted)
		return false;
	if (answer && !strcmp(answer, "!cancel")) {
		*index = UI_MENU_DISMISSED;
		return true;
	}
	for (int i = 0; answer && i < n; i++) {
		if (items[i].enabled && !items[i].has_submenu && !strcmp(items[i].title, answer)) {
			*index = i;
			return true;
		}
	}
	no_answer("menu", n ? items[0].title : "", answer);
	return false;
}

void atl_test_window_ready(struct ui_window *window)
{
	if (getenv("ATL_DUMP_VIEWTREE")) {
		flockfile(stdout); // whole, beside other apps' main threads
		ui_window_dump(window, stdout);
		funlockfile(stdout);
	}
}

static void print_freed(const char *line)
{
	if (!getenv("ATL_DUMP_VIEWTREE"))
		return;
	puts(line);
	fflush(stdout);
}

void atl_test_dialog_freed(void)
{
	print_freed("dialogfreed:");
}

void atl_test_drawable_freed(const char *kind)
{
	char line[128];
	snprintf(line, sizeof(line), "drawablefreed: %s", kind);
	print_freed(line);
}

#define DUMP_DUE_MS 1000  // how long due Java messages may hold the dump back
#define DUMP_WAIT_MS 5000 // how long the caller waits for the print

struct posted_dump {
	struct atl_app *app;
	int64_t deadline;
	pthread_mutex_t lock;
	pthread_cond_t done;
	bool printed;
	const char *problem; // the post's, once printed
	int refs; // the caller's and the posted one's: a caller that gave up leaves it to the post
};

static void dump_release(struct posted_dump *posted)
{
	pthread_mutex_lock(&posted->lock);
	bool last = --posted->refs == 0;
	pthread_mutex_unlock(&posted->lock);
	if (!last)
		return;
	pthread_cond_destroy(&posted->done);
	pthread_mutex_destroy(&posted->lock);
	free(posted);
}

// The dump waits for the Java messages already due: a host's input runs between two of them
// (:=bug-tracker::ATL-189=:), so a dump right after a click's log line would show the press its posted unset clears.
static void on_dump(void *data)
{
	struct posted_dump *posted = data;
	struct atl_app *app = posted->app;
	bool due = atl_upcall_looper_message_due(), late = atl_uptime_ms() >= posted->deadline;
	if (due && !late && loop_main_post(app->loop, on_dump, posted))
		return; // the next batch of posts comes after Java's dispatch
	const char *problem = NULL;
	if (!atomic_load(&app->running) || !app->window) {
		problem = "no window";
	} else {
		flockfile(stdout); // whole, beside other apps' main threads
		if (due && late)
			printf("dump: busy: a Java message stayed due for %d ms\n", DUMP_DUE_MS);
		ui_window_dump(app->window, stdout);
		funlockfile(stdout);
	}
	pthread_mutex_lock(&posted->lock);
	posted->problem = problem;
	posted->printed = true;
	pthread_cond_signal(&posted->done);
	pthread_mutex_unlock(&posted->lock);
	dump_release(posted);
}

const char *atl_test_dump(struct atl_app *app)
{
	const char *problem = NULL;
	if (!atomic_load(&app->running) || !app->window) {
		problem = "no window";
	} else {
		struct posted_dump *posted = calloc(1, sizeof(*posted));
		*posted = (struct posted_dump){.app = app, .deadline = atl_uptime_ms() + DUMP_DUE_MS, .refs = 2};
		pthread_mutex_init(&posted->lock, NULL);
		pthread_cond_init(&posted->done, NULL);
		if (!loop_main_post(app->loop, on_dump, posted)) {
			problem = "not posted";
			posted->refs = 1;
		} else {
			// CLOCK_REALTIME: Darwin's condition variables take no other clock
			struct timespec until;
			clock_gettime(CLOCK_REALTIME, &until);
			until.tv_sec += DUMP_WAIT_MS / 1000;
			pthread_mutex_lock(&posted->lock);
			while (!posted->printed && pthread_cond_timedwait(&posted->done, &posted->lock, &until) != ETIMEDOUT)
				;
			problem = posted->printed ? posted->problem : "timed out";
			pthread_mutex_unlock(&posted->lock);
		}
		dump_release(posted);
	}
	if (problem) {
		printf("dump: %s\n", problem);
		fflush(stdout);
	}
	return problem;
}

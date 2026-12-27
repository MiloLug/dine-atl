/* SPDX-License-Identifier: MIT */
#ifndef SHARED_WATCHDOG_H
#define SHARED_WATCHDOG_H

#include <stdbool.h>
#include <stdint.h>

#include "src/slots/loop.h"

#include "upcall.h"

/* With several apps in the process: a native thread that finds the app on screen that doesn't answer
 * an input or doesn't finish its start, and a VM that lets no thread go on. It never attaches to the
 * VM. What it finds goes to the host (host_app_hung and what follows it in slots/host.h). */

struct atl_app;

enum atl_hang {
	ATL_HANG_NONE,
	ATL_HANG_INPUT,
	ATL_HANG_START,
};

/* watchdog.c's part of struct atl_app, under its own lock */
struct atl_watch {
	struct atl_app *next;
	bool listed, over;
	bool starting;
	bool hidden;  // the host doesn't show the app
	bool left;    // the app moved its task to the back
	int waiting;  // inputs posted and not answered
	int persons;  // answers of a person that its main thread waits for
	int age_ms;   // since the last answer, or the first input after it
	enum atl_hang asked; // the host was told, and nothing has answered since
	enum { ATL_WATCH_TOLD, ATL_WATCH_TELL_HUNG, ATL_WATCH_TELL_ANSWERED } tell;
#ifdef ATL_TEST_HOOKS
	int64_t since_ms, longest_ms; // ATL_WATCH_LOG
#endif
};

#if ATL_ONE_PROCESS
/* loop_main_post to app's main thread, for what a person does. The input is answered once fn and the
 * messages it sent have run: a click handler runs in one of those. app: NULL as a NULL loop. */
bool atl_input_post(struct atl_app *app, void (*fn)(void *data), void *data);
/* An answered input's message ran, on app's main thread. */
void atl_watch_answered(struct atl_app *app);

/* app's start begins: the first thing on its own thread, before that attaches to the VM. */
void atl_watch_start(struct atl_app *app);
/* It is finished: an activity has resumed, or the instrumentation runs. */
void atl_watch_started(struct atl_app *app);
/* app has ended. Final: what comes later for it does nothing. Any lock may be held. */
void atl_watch_over(struct atl_app *app);
/* The host shows app, or hides it. shown: the app's own move to the back doesn't count any more. */
void atl_watch_shown(struct atl_app *app, bool shown);
/* app's own move of its task to the back, or any move to the front, has run. */
void atl_watch_left(struct atl_app *app, bool left);
/* app's main thread begins or ends a wait for a person's answer that iOS asked for. */
void atl_watch_person(struct atl_app *app, bool waits);
/* What the host was told of app, with the limit in ms. */
enum atl_hang atl_watch_asked(struct atl_app *app, int *limit_ms);

/* On the new VM: starts the thread that answers for it. -1 on error, after printing it. */
int atl_watch_vm_init(void);

/* One look, ms after the last one: the thread's, and a test's. */
void atl_watch_tick(int ms);
/* Whether a debugger is attached to the process. */
bool atl_watch_traced(void);
#else
static inline bool atl_input_post(struct atl_app *app, void (*fn)(void *data), void *data)
{
	return app && loop_main_post(atl_app_loop(app), fn, data);
}
static inline void atl_watch_start(struct atl_app *app) {}
static inline void atl_watch_started(struct atl_app *app) {}
static inline void atl_watch_over(struct atl_app *app) {}
static inline void atl_watch_shown(struct atl_app *app, bool shown) {}
static inline void atl_watch_left(struct atl_app *app, bool left) {}
static inline void atl_watch_person(struct atl_app *app, bool waits) {}
static inline int atl_watch_vm_init(void)
{
	return 0;
}
#endif

#endif

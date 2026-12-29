/* SPDX-License-Identifier: MIT */
#ifndef SHARED_TEST_FAIL_H
#define SHARED_TEST_FAIL_H

/* Makes the n-th Java method or constructor call of an app's main thread fail, for tests/app-ui/crashes/native.py.
 * One armed thread per process. A Looper.loop counts only with a message due, and once until the next settle ends.
 * "<n> throw": the call throws; "<n> stop": the app ends in it. n 0: prints the calls. */

#include <stdbool.h>

struct atl_app;

#if ATL_ONE_PROCESS && defined(ATL_TEST_HOOKS)
// on the app's main thread: from ATL_FAIL, if that is set
void atl_fail_at_start(struct atl_app *app);
/* "<n> <kind>" counts from here on; "settle" waits until app's main thread is quiet; "end" does too, then ends
 * the app. False: none of them. Not on that main thread. */
bool atl_fail_command(struct atl_app *app, const char *arguments);
/* The end of an armed app (app_end.c), before and after its threads are stopped, waits here for "end":
 * after it if the armed call ended the app, before it if anything else did. */
void atl_fail_wait(struct atl_app *app, bool stopped);
// on the app's main thread, after its loop or a start that returned early; its end goes on from here
void atl_fail_main_over(struct atl_app *app);
// after that
void atl_fail_print(struct atl_app *app);
#else
static inline void atl_fail_at_start(struct atl_app *app) {}
static inline bool atl_fail_command(struct atl_app *app, const char *arguments) { return false; }
static inline void atl_fail_wait(struct atl_app *app, bool stopped) {}
static inline void atl_fail_main_over(struct atl_app *app) {}
static inline void atl_fail_print(struct atl_app *app) {}
#endif

#endif

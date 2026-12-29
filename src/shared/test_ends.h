/* SPDX-License-Identifier: MIT */
#ifndef SHARED_TEST_ENDS_H
#define SHARED_TEST_ENDS_H

/* Points where an app's start or its end waits, for tests. */

struct atl_app;

#if ATL_ONE_PROCESS && defined(ATL_TEST_HOOKS)
/* The start of the first app is at step. If ATL_HOLD_START names it, prints "atl: start held at <step>" and
 * waits until the app has ended. */
void atl_test_start_at(struct atl_app *app, const char *step);
/* Before the stop of the app held there: gives its main thread 2 s to end by itself, so that what its start
 * still does shows. */
void atl_test_before_stop(struct atl_app *app);
// on "atl-cleanup"; waits if app asked for it (ATLTestHooks.hangCleanUp)
void atl_test_clean_up(struct atl_app *app);
void atl_test_hang_clean_up(struct atl_app *app);
// before the host hears that app is over; waits if app asked for it (ATLTestHooks.holdEnd)
void atl_test_before_ended(struct atl_app *app);
void atl_test_hold_end(struct atl_app *app);
// a line once nothing of the run of name holds what it had open
void atl_test_let_go(const char *name);
/* Waits in native code until atl_test_unblock. */
void atl_test_block(void);
void atl_test_unblock(void);
#else
static inline void atl_test_start_at(struct atl_app *app, const char *step) {}
static inline void atl_test_before_stop(struct atl_app *app) {}
static inline void atl_test_clean_up(struct atl_app *app) {}
static inline void atl_test_before_ended(struct atl_app *app) {}
static inline void atl_test_let_go(const char *name) {}
#endif

#endif

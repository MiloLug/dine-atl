/* SPDX-License-Identifier: MIT */
#ifndef SHARED_TEST_FAIL_H
#define SHARED_TEST_FAIL_H

/* Makes the n-th Java method or constructor call of an app's main thread fail, for tests/interpreter/fail.py.
 * One armed thread per process. A Looper.loop counts only with a message due, and once until the next settle ends.
 * "<n> throw": the call throws; "<n> stop": the app ends in it. n 0: prints the calls. */

#include <stdbool.h>

struct atl_app;

#if ATL_ONE_PROCESS && defined(ATL_TEST_HOOKS)
// for good, and for every app of the process (exit_on_exception)
bool atl_fail_used(void);
// on the app's main thread: from ATL_FAIL, if that is set
void atl_fail_at_start(void);
/* "<n> <kind>" counts from here on; "settle" waits until app's main thread is quiet; "end" does too, then closes
 * its window. False: none of them. Not on that main thread. */
bool atl_fail_command(struct atl_app *app, const char *arguments);
// on the app's main thread, after its loop
void atl_fail_print(void);
#else
static inline bool atl_fail_used(void) { return false; }
static inline void atl_fail_at_start(void) {}
static inline bool atl_fail_command(struct atl_app *app, const char *arguments) { return false; }
static inline void atl_fail_print(void) {}
#endif

#endif

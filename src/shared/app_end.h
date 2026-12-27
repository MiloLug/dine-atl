/* SPDX-License-Identifier: MIT */
#ifndef SHARED_APP_END_H
#define SHARED_APP_END_H

#include <jni.h>
#include <stdbool.h>

#include "failure.h"

struct atl_app;

/* The end of an app's run. With several apps in the process a thread of its own ends each run, after
 * the thread that found the end has gone on: ART stops the app's threads, its services end, its main
 * loop quits, and what Java holds for it goes. */

enum atl_end_reason {
	ATL_END_FINISHED, // its last activity or its instrumentation
	ATL_END_EXITED,   // System.exit
	ATL_END_FAILED,
	ATL_END_CLOSED,   // from outside
};

#define ATL_FAILED_STATUS 10 // what an uncaught exception ends an Android process with

/* ThreadGroup.mainThreadGroup, for threads of no app; a global ref from atl_ends_init on. */
extern jobject atl_no_app_group;

/* On the new VM, before the first app: the failures ART and libcore find come here. -1 on error,
 * after printing it. */
int atl_ends_init(JNIEnv *env);
/* Ends app; the first caller decides the reason and the status. With several apps in the process it
 * waits for nothing and makes no JNI call, and a later caller on a thread of app is stopped
 * (art_stop_current_thread), so hold no lock. Else the app's services end here and its loop quits, on
 * a thread of the VM. */
void atl_app_end(struct atl_app *app, enum atl_end_reason reason, int status);
#if ATL_ONE_PROCESS
/* A failure known where ART's locks may be held: this only records it, copied. failure's app, package
 * and version are ignored: the report takes app's. False: app had ended already. */
bool atl_app_end_recorded(struct atl_app *app, const struct atl_failure *failure);
#endif
/* exception ends app, on a thread of it with nothing pending, with a report. With several apps in the
 * process the thread is stopped, so hold no lock; else this returns once the report is written, for
 * the caller to end the process. */
void atl_app_failed(JNIEnv *env, struct atl_app *app, jthrowable exception);
/* Whether app has ended or failed: none of its code is called any more. Any thread. */
bool atl_app_has_ended(struct atl_app *app);

/* Waits until done(app), which app->end_lock covers, for at most ms, or without a limit if ms is
 * negative; whoever makes it true broadcasts app->end_changed. False: the time was up. The time the
 * process is suspended doesn't count. */
bool atl_app_end_wait(struct atl_app *app, bool (*done)(const struct atl_app *app), int ms);

#endif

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

/* The work of an end that a lock of a thread left over, or of another app's end, can hold up: each on
 * a thread of its own, for which nothing that the host waits for waits without a limit. */
enum atl_end_part_id {
	ATL_END_SERVICES, // the C services
	ATL_END_POOLS,    // the run's pools and channel groups, whose threads leave only by it
	ATL_END_CLEANUP,  // what shared Java classes hold for the app
	ATL_END_PARTS,
};
struct atl_end_part {
	struct atl_app *app;
	enum {
		ATL_END_PART_WAITS,
		ATL_END_PART_RUNS,
		ATL_END_PART_REFUSED, // no thread for it
		ATL_END_PART_DONE,
	} state; // under app->end_lock
	const char *_Atomic at; // what it is in, a literal
};
/* What part of app's end does next, for the line about one that hangs. */
void atl_end_at(struct atl_app *app, enum atl_end_part_id part, const char *what);

/* ThreadGroup.mainThreadGroup, for threads of no app; a global ref from atl_ends_init on. */
extern jobject atl_no_app_group;

/* On the new VM, before the first app: the failures ART and libcore find come here. -1 on error,
 * after printing it. */
int atl_ends_init(JNIEnv *env);
/* Ends app; the first caller decides the reason and the status, and the host hears of it on this
 * thread (host_app_ending). With several apps in the process it waits for nothing and makes no JNI
 * call, so any thread may call it, and a later caller on a thread of app is stopped
 * (art_stop_current_thread), so hold no lock. Else the app's services end here and its loop quits, on
 * a thread of the VM. */
void atl_app_end(struct atl_app *app, enum atl_end_reason reason, int status);
/* app's start failed before or in its first code: A10, status 1. summary: why, or NULL for the
 * exception that is pending on this thread, which is cleared. env: NULL with a summary. */
void atl_app_start_failed(JNIEnv *env, struct atl_app *app, const char *summary);
/* The last act of app's main thread, attached, also when a start failed; without such a thread the
 * host's in its place, attached or not. The window closes, and an app that nothing has ended has
 * finished. */
void atl_app_main_over(struct atl_app *app);
/* Runs free_fn(data) on the app's main thread, or, once that is over, on the thread that ends it or on this
 * one. An app whose main thread is left over keeps data (:=multi-app::MA4=:). Any attached thread. */
void atl_app_free_on_main(struct atl_app *app, void (*free_fn)(void *data), void *data);
/* The same behind every post that app's main loop has taken so far, for data that one of those may still read: when
 * the loop refuses it, it waits for the main thread's end. It makes no JNI call and waits for no thread of app; free_fn
 * may run on this thread. */
void atl_app_free_after_posts(struct atl_app *app, void (*free_fn)(void *data), void *data);
#if ATL_ONE_PROCESS
/* A failure known where ART's locks may be held: this only records it, copied. failure's app, package
 * and version are ignored: the report takes app's. False: app had ended already. */
bool atl_app_end_recorded(struct atl_app *app, const struct atl_failure *failure);
/* There is and will be no VM: the host hears of the apps that ended before this, and of later ones at
 * their end. */
void atl_ends_no_vm(void);
#endif
/* exception ends app, on a thread of it with nothing pending, with a report. With several apps in the
 * process the thread is stopped, so hold no lock; else this returns once the report is written, for
 * the caller to end the process. */
void atl_app_failed(JNIEnv *env, struct atl_app *app, jthrowable exception);
/* Waits until done(app), which app->end_lock covers, for at most ms, or without a limit if ms is
 * negative; whoever makes it true broadcasts app->end_changed. False: the time was up. The time the
 * process is suspended doesn't count. */
bool atl_app_end_wait(struct atl_app *app, bool (*done)(const struct atl_app *app), int ms);

/* app's main thread begins to install and load its package, or is through with it. */
void atl_app_set_preparing(struct atl_app *app, bool preparing);
/* Whether nothing of last, a run that has ended, comes in the way of the package's next one. */
bool atl_app_is_over(struct atl_app *last);
/* On the main thread of next, a run of the same package as last, which has ended: waits until last is over.
 * False: next has ended, from outside or since last's end takes longer than its own limits (A11). */
bool atl_app_await_over(JNIEnv *env, struct atl_app *last, struct atl_app *next);

#endif

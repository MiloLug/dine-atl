/* SPDX-License-Identifier: MIT */
#ifndef SLOTS_HOST_H
#define SLOTS_HOST_H

#include <stdbool.h>

/* host slot: what runs ATL. Called on the app's Android main thread, for that app, unless a call says otherwise. */

struct atl_app;
struct atl_failure;

/* Whether the task may move to the back (Activity.moveTaskToBack); else the activity finishes. */
bool host_task_to_back(struct atl_app *app);
/* The task moved to the front or back: by_host for atl_nav_home and atl_nav_front, else by the app.
 * Not for the first start. */
void host_task_moved(struct atl_app *app, bool front, bool by_host);
/* Whether a drawn window keeps the screen on (FLAG_KEEP_SCREEN_ON, View.setKeepScreenOn). */
void host_keep_screen_on(struct atl_app *app, bool on);
/* The brightness of the topmost drawn window that sets one (LayoutParams.screenBrightness): 0 to 1,
 * or a negative value for the screen's own. Sent on change. */
void host_screen_brightness(struct atl_app *app, float brightness);
struct atl_gesture_exclusion;
/* The drawn windows' gesture exclusion changed (nav.h). */
void host_gesture_exclusion_changed(struct atl_app *app, const struct atl_gesture_exclusion *exclusion);
/* The end of an app's run, in this order, each once, on any thread and without JNI. */
/* It has begun, in whatever way (enum atl_end_reason): no code of the app is called any more, but for
 * its exit hooks. */
void host_app_ending(struct atl_app *app);
/* The app failed, and its report is written, at most two seconds after it. report: its path, NULL when
 * there is none. One app per process: the process ends after this call. */
void host_app_failed(struct atl_app *app, const struct atl_failure *failure, const char *report);
/* Its main loop stops. */
void host_app_end(struct atl_app *app);
/* It is over, up to 17 s after host_app_ending with several apps in the process: 5 s of exit hooks, 2 s
 * for a failure's texts, 7 s for its threads, 3 s for what shared classes hold. A thread that is left
 * over may still use the app's handle. failure: NULL unless it failed, valid during the call as report
 * is. status: its exit status. */
void host_app_ended(struct atl_app *app, const struct atl_failure *failure, const char *report, int status);

/* The watch for hangs (watchdog.h), with several apps in the process only, on its own thread: what the
 * listener's calls of those names say (nav.h). */
void host_app_hung(struct atl_app *app, bool start);
void host_app_answered(struct atl_app *app);
void host_vm_stuck(struct atl_app *app);
void host_vm_answered(struct atl_app *app);

/* A failure of no app (D02) was reported, on any thread and without JNI. report: its path, NULL when there
 * is none. */
void host_failed_outside(const char *report);

struct atl_ref;
/* Whether the host starts services of apps outside the VM: bindService answers with it before any
 * start. Any thread. */
bool host_starts_external_services(void);
/* Starts the service an intent names, in the app of the intent's package, outside the VM; a host
 * that starts none does nothing. intent: the Intent, valid for the call. Any thread. */
void host_start_external_service(struct atl_app *app, struct atl_ref *intent);

#endif

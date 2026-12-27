/* SPDX-License-Identifier: MIT */
#ifndef SLOTS_HOST_H
#define SLOTS_HOST_H

#include <stdbool.h>

/* host slot: what runs ATL. Called on the app's Android main thread, for that app. */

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
/* The app's run ended, in whatever way (enum atl_end_reason): its main loop stops. Any thread. */
void host_app_end(struct atl_app *app);
/* One app per process: failure ends the process after this call. report: its path, NULL when none was
 * written. Any thread. */
void host_process_failed(const struct atl_failure *failure, const char *report);

struct atl_ref;
/* Whether the host starts services of apps outside the VM: bindService answers with it before any
 * start. Any thread. */
bool host_starts_external_services(void);
/* Starts the service an intent names, in the app of the intent's package, outside the VM; a host
 * that starts none does nothing. intent: the Intent, valid for the call. Any thread. */
void host_start_external_service(struct atl_app *app, struct atl_ref *intent);

#endif

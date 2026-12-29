/* SPDX-License-Identifier: MIT */
#ifndef ATL_NAV_H
#define ATL_NAV_H

#include <stdbool.h>

#ifdef __cplusplus
extern "C" {
#endif

struct atl_app; // a host's handle of an app (atl_embedded.h, startup.h)
struct atl_failure; // failure.h

/* System navigation for the host, from any thread, for one app. Each posts to the app's Android
 * main thread. */

/* Back: the BACK key, for the shown dialog, then the focused views and the current activity
 * (onBackPressed). Nothing while the task is in the back; false when the app isn't running. */
bool atl_nav_back(struct atl_app *app);
/* Home: the task to the back (onPause, onStop). Nothing while it is in the back. Also before the
 * app starts: its first activity is then only created until the task comes to the front. */
void atl_nav_home(struct atl_app *app);
/* The task to the front (onRestart, onStart, onResume). Nothing while it is in front. Also before
 * the app starts, after a Home. */
void atl_nav_front(struct atl_app *app);

/* dp from the window's edges */
struct atl_edges {
	float left, top, right, bottom;
};
/* What the host takes from the window's edges, as WindowInsets types; apps decide what to avoid. */
struct atl_window_insets {
	struct atl_edges system_gestures;    // the host's gesture strips
	struct atl_edges mandatory_gestures; // the part apps can't exclude
	struct atl_edges navigation_bars;    // also the system window insets apps read before API 30
	struct atl_edges status_bars;        // where the window covers the status bar
	struct atl_edges ime;                // the keyboard's overlap with the window
};
/* From any thread, also before the app starts: the drawn windows get them now, later ones when
 * shown. */
void atl_nav_set_insets(struct atl_app *app, const struct atl_window_insets *insets);
/* Ends the app from outside, as Android's force stop: no callback of it runs. Any thread, also before
 * and during its start. With several apps in the process only: with one, the host ends the process. */
void atl_app_close(struct atl_app *app);
/* Whether app has ended or failed: none of its code is called any more. Any thread. */
bool atl_app_has_ended(struct atl_app *app);

/* The watch for hangs, with several apps in the process only. An app counts while it is on screen: from
 * its start and from atl_nav_front until atl_nav_home or its own move to the back. Any thread. */

/* The host's window for the app goes off the screen, or is there again, without a move of the task. */
void atl_app_on_screen(struct atl_app *app, bool on_screen);
/* The person's answer to `hung`: it comes again once the app hasn't answered for another full limit. The
 * other answer is atl_app_close, whose report then says that the app hung (A07, A08). */
void atl_app_wait(struct atl_app *app);
/* The app's window size in dp, from any thread, also before the start (then the host's config or
 * the screen): its windows lay out again. */
void atl_nav_set_window_size(struct atl_app *app, float width, float height);
/* The display's night mode for the app (Configuration.UI_MODE_NIGHT_YES, _NO or _UNDEFINED), from any
 * thread, also before the start; the host calls it for each app it runs. The app's configuration
 * and Resources take it; Application and the activities whose manifest's configChanges covers
 * uiMode get onConfigurationChanged, the others keep theirs. */
void atl_nav_set_night(struct atl_app *app, int night);

/* The window's side edges where the app takes the gestures back (View.setSystemGestureExclusionRects):
 * dp in the window, within the system gesture strips, the bottom-most 200 dp per edge. */
struct atl_span {
	float top, bottom;
};
#define ATL_EXCLUSION_SPANS_MAX 16
struct atl_gesture_exclusion {
	int left_count, right_count;
	struct atl_span left[ATL_EXCLUSION_SPANS_MAX], right[ATL_EXCLUSION_SPANS_MAX];
};

/* What ATL tells an embedding host about an app, on its Android main thread unless a line says
 * otherwise. NULL callbacks are skipped. */
#ifdef __swift__ // a closure that is bound to Swift's main actor traps on ATL's threads: no callback takes one
#pragma clang attribute push(__attribute__((swift_attr("@Sendable"))), apply_to = field)
#endif
struct atl_embedded_listener {
	void *context;
	/* by_host: atl_nav_home or atl_nav_front moved it, else the app (Back on the task root) */
	void (*task_moved)(void *context, struct atl_app *app, bool front, bool by_host);
	/* its first activity has resumed; never once the app has ended */
	void (*started)(void *context, struct atl_app *app);
	/* The app's end: ending, failed if it failed, ended, each once. Any thread, the caller's of
	 * atl_app_close too; they may not wait. */
	/* it has begun: none of the app's callbacks runs any more, so its window can go */
	void (*ending)(void *context, struct atl_app *app);
	/* at most 2 s after the failure; report: the file's path, NULL without one. Both are valid during
	 * the call. */
	void (*failed)(void *context, struct atl_app *app, const struct atl_failure *failure, const char *report);
	/* It is over, at most 17 s after ending, and its views are no longer used. failure and report: as
	 * failed got them, else NULL. status: its exit status, 1 when it couldn't be started, 10 for a crash. */
	void (*ended)(void *context, struct atl_app *app, const struct atl_failure *failure, const char *report, int status);
	/* the drawn windows keep the screen on (any: FLAG_KEEP_SCREEN_ON, View.setKeepScreenOn) or stop */
	void (*keep_screen_on)(void *context, struct atl_app *app, bool on);
	/* the drawn windows' exclusion changed; valid during the call */
	void (*exclusion_changed)(void *context, struct atl_app *app, const struct atl_gesture_exclusion *exclusion);
	/* The watch for hangs, on a thread of its own that may not wait. Not while a debugger is attached. */
	/* The app on screen hasn't answered an input for the limit, or start: hasn't finished its start. It can
	 * cross with ending: an app that has ended has no question. */
	void (*hung)(void *context, struct atl_app *app, bool start);
	/* the question of hung is over: the app went on, or left the screen */
	void (*answered)(void *context, struct atl_app *app);
	/* No thread can run Java code, so no app is to blame. The report (D01) is written, and stays when the VM
	 * answers. Both go to the listener of the app that was waited for, also when it has ended meanwhile. */
	void (*vm_stuck)(void *context);
	void (*vm_answered)(void *context);
};

/* What an embedding host hears of the VM, which belongs to no app. Any thread, which may not wait. report: the
 * file's path, valid during the call, NULL without one. */
struct atl_embedded_vm_listener {
	void *context;
	/* Something failed on a thread of no app (D02); the like within a minute only counts up in the log. */
	void (*failed_outside)(void *context, const char *report);
	/* There is no VM and won't be in this process (D03), so no app can run. Once. */
	void (*no_vm)(void *context, const char *report);
};
#ifdef __swift__
#pragma clang attribute pop
#endif

#ifdef __cplusplus
}
#endif

#endif

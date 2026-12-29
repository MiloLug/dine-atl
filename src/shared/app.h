/* SPDX-License-Identifier: MIT */
#ifndef SHARED_APP_H
#define SHARED_APP_H

#include <jni.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdbool.h>
#include <stddef.h>

#include "src/slots/ui.h"

#include "app_end.h"
#include "app_services.h"
#include "nav.h"
#include "watchdog.h"

struct device_delivery;
struct loop_main;
struct speech_app;
struct ui_window;

#define ATL_ADJUST_RESIZE 0x10 // WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE

/* What a window asks of the host: the shown activity's, or one over it (windows.c) */
struct atl_window_state {
	bool keep_screen_on;
	bool fullscreen;
	bool hide_navigation, immersive;
	float brightness;     // negative: the screen's own
	int *exclusion_rects; // px in the window: left, top, right, bottom per rect
	int n_exclusion_rects;
	int adjust; // its SOFT_INPUT_ADJUST_* for the keyboard, unspecified resolved
	int pan;    // px its root moves up for the keyboard (adjustPan)
};

/* An app ATL runs: the C half of its record (ATLLoadedApp.native_app). A host makes it before the
 * app starts; nothing frees it, a present limit (:=multi-app::MA4=:). */
struct atl_app {
	jobject record; // ATLLoadedApp, global ref; NULL until atl_app_bind, which sets this, group and the texts under insets_lock
	jobject group;  // its ThreadGroup, whose embedderTag is this; global ref, set with record
	struct loop_main *loop; // its Android main thread's, set before running
	atomic_bool running;    // from atl_app_create until its loop is told to quit
	struct ui_window *window; // from atl_app_create, under insets_lock
	void *ui; // the ui backend's state for the app, or NULL
	struct device_delivery *delivery; // device_delivery.c's
	struct speech_app *speech; // speech_service.c's, NULL until the app speaks or ends
	char *package;        // NULL until atl_app_bind
	char *apk_class_path; // its APKs, the base first
	char *data_dir;
	// for a failure's report, read ahead: a failing app may be past reading its resources
	char *label;
	char *version; // NULL: the manifest has none
	char *host_name;                       // what the host calls it, for a start that fails before label is known
	struct atl_embedded_listener listener; // the embedded host's; set before the start

	atomic_bool services_over; // atl_app_services_over

	// app_end.c's
	atomic_int outcome;  // enum atl_end_reason + 1, 0 while it runs
	int end_status;      // of its end; once the host hears of it
	bool loop_over;      // the loop was told to quit, if there was one; under insets_lock
	bool ending_sent;    // the host heard that it ends; before it is in the queue of ends
	atomic_bool ended_sent;
	bool over;      // the host heard that it ended, and all that isn't left over is let go
	bool preparing; // its main thread is where the package is installed and loaded
	struct atl_app *next_end;
	pthread_mutex_t end_lock; // held for a few statements, and nothing is taken under it
	pthread_cond_t end_changed;
	struct atl_failure failure; // why it failed: the code, and its own copies of the texts
	char *threads;     // of a hang, what is known until the report takes it
	bool threads_over; // nothing comes to it any more
	jobject threads_record; // global, NULL: no thread gets them; app's end deletes it after that thread
	bool texts_here, texts_closed; // failure is complete; the report didn't wait for it
	bool report_written;
	char *report;   // its path, NULL without one
	jthrowable handled; // global: what the app's own handler dealt with when it exited, until it is described
	char *handled_thread;
	bool run_hooks, hooks_over; // of an exit; hooks_over: nothing is left to wait for
	bool exit_thread_started, exit_thread_done;
	bool main_over; // the last act of its main thread is done, or it never had one
	pthread_mutex_t free_lock; // the loop's, uikit's pending_lock and DeleteWeakGlobalRef come under it
	struct unfreed *unfreed, **unfreed_tail; // what the main thread is to free
	bool free_posted;                        // its loop has a look at it to do
	bool free_here;                          // the main thread is over: any thread frees
	struct free_after *free_after; // what a post of the main thread's is to free; under end_lock
	bool free_after_over;          // no post runs any more
	struct atl_end_part end_parts[ATL_END_PARTS];
	bool end_began, group_stopped, end_done; // of its end on "atl-end"
	bool wants_ender;                        // no thread could be had for its end
	int64_t unthreaded_ms, look_ms;          // since when; when "atl-ends" looks at it again
	int look_step_ms;

	struct atl_watch watch;
#ifdef ATL_TEST_HOOKS
	bool fail_stopped, fail_go_on; // test_fail.c's
#endif

	// activity.c's
	jobject *activities; // the stack, the top last; global refs
	size_t n_activities, activities_size;
	jobject front_activity; // the one in front, NULL for none; the stack's ref
	atomic_int starts_posted; // starts and relaunches of its activities that wait on its main thread
	bool task_front; // in the back, no activity is focused; the stack and the window stay
	bool window_ready; // the window had its first layout: a resumed activity has window focus from then on
	struct atl_subwindow *subwindows; // windows.c's
	jobject token_shown;              // windows.c's: the activity whose windows show, the stack's ref
	struct atl_menu *menus;           // android_widget_PopupMenu.c's: those that are up

	// the shown activity's window (android_view_Window.c); its status bar and top are its own
	struct atl_window_state activity_state;
	bool bar_set, bar_has_color, bar_light, cover_top;
	int bar_color;
	uint32_t background, text; // ARGB, 0: none
	// the drawn windows' together, as last sent (windows_state_changed)
	bool keep_screen_on;
	float screen_brightness;
	struct ui_frame frame;
	bool frame_sent; // frame went to the ui slot
	bool toast_shown; // a text toast is up (android_widget_Toast.c)

	// insets.c, night.c and nav's task state (activity.c); set from any thread, under insets_lock
	pthread_mutex_t insets_lock;
	bool front_wanted; // the host's last atl_nav_home or atl_nav_front, which the start takes
	// the host's last insets and size (px; 0 until it sets one or the app starts: the screen's). The
	// main thread takes them over when it dispatches them, so no pass sees one before its dispatch.
	struct atl_window_insets host_insets;
	int host_width, host_height;
	struct atl_window_insets insets; // as dispatched
	int window_width, window_height;
	int night;                       // Configuration.UI_MODE_NIGHT_*, or UI_DISPLAY_UNKNOWN
	struct atl_gesture_exclusion exclusion_sent;
};

struct atl_app *atl_app_new(void);
/* The run is over and no thread of it is left: C lets go of its Java objects. An attached thread of no app. */
void atl_app_release(JNIEnv *env, struct atl_app *app);
void activity_app_over(JNIEnv *env, struct atl_app *app);
void windows_app_over(JNIEnv *env, struct atl_app *app);
void menu_app_over(JNIEnv *env, struct atl_app *app);
/* The insets as last dispatched to the app (insets.c). */
struct atl_window_insets atl_app_insets(struct atl_app *app);
/* Ties app to its record (which ATLInstaller.prepareApp gave app): its thread group's tag
 * (art_embedder.h). -1 without the memory for all of it, perhaps with an exception pending. The record
 * and its group are app's also then, for an end to let go, unless the references to them failed. */
int atl_app_bind(JNIEnv *env, struct atl_app *app, jobject record);
/* Moves the calling thread into app's thread group. -1 with an exception pending, also when app has
 * ended. */
int atl_app_join(JNIEnv *env, struct atl_app *app);
/* Threads that attach through JNI without a group belong to app: in the per-process mode only,
 * since the VM keeps the first app given for good. */
void atl_app_take_attaches(JNIEnv *env, struct atl_app *app);
/* The app's Application, a local ref. */
jobject atl_app_application(JNIEnv *env, struct atl_app *app);
/* The running app a Context lives in (Context.atl_process_app), or a Java Window's through its
 * Context. With several apps in a process the calling thread's when they give none, as after a failure:
 * then NULL only on a thread of no app. */
struct atl_app *atl_app_of(JNIEnv *env, jobject context);
struct atl_app *atl_app_of_window(JNIEnv *env, jobject window);
/* app's package, NULL until its start knows it. Any thread. */
const char *atl_app_package(struct atl_app *app);
/* The calling thread's app, NULL for a thread of no app. */
struct atl_app *atl_app_current(void);
/* The process's one app, whose code any thread may run, once the host gave it to atl_app_take_attaches;
 * NULL with several apps in the process. */
struct atl_app *atl_app_only(void);

/* windows.c: an activity's windows show (from its start) or hide (from its pause), its own and
 * those it owns; windows_update after the task moved; an activity's close takes its windows. */
void windows_token_visible(JNIEnv *env, struct atl_app *app, jobject activity, bool visible);
void windows_update(JNIEnv *env, struct atl_app *app);
void windows_owner_closed(JNIEnv *env, struct atl_app *app, jobject activity);
/* android_view_Window.c: no activity shows: the host's defaults */
void atl_window_state_reset(struct atl_app *app);
/* night.c: the app's configuration and Resources take its night (atl_nav_set_night), on its main
 * thread; also at its start, as its configuration copies the VM's. */
void atl_night_apply(JNIEnv *env, struct atl_app *app);
/* activity.c: the start takes the task state the host asked for before it (atl_nav_home). */
void atl_task_apply(struct atl_app *app);
/* The state a Java Window's natives set: its sub-window's, the shown activity's, else NULL. */
struct atl_window_state *atl_window_state_of(JNIEnv *env, struct atl_app *app, jobject window, jlong subwindow);
/* android_widget_Toast.c: the task went to the back: a text toast up goes */
void atl_toast_hide(struct atl_app *app);
/* insets.c: the drawn windows' exclusion rects changed, or where those windows are */
void atl_exclusion_update(struct atl_app *app);

#endif

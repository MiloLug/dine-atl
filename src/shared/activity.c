/* SPDX-License-Identifier: MIT AND Apache-2.0 */
/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/app/ActivityThread.java at android-security-10.0.0_r75, Apache License 2.0; see
 * licensing/AOSP.md.
 */
#include <stdlib.h>
#include <string.h>

#include "src/api-impl-jni/app/android_app_Activity.h"
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_app_Activity.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"
#include "src/slots/host.h"
#include "src/slots/loop.h"
#include "src/slots/ui.h"

#include "app.h"
#include "app_end.h"
#include "input.h"
#include "keys.h"
#include "nav.h"
#include "test_hooks.h"

// Activity.lifecycle
enum lifecycle {
	CREATED,
	STARTED,
	RESUMED,
	STOPPED,
};

/* app->front_activity is the activity in front, from its view's show to its pause: the stack's
 * reference. Between an activity's callbacks finish() only sets its finishing field; the close
 * (nativeFinish) is a later message of the main thread. */

static bool same(JNIEnv *env, jobject a, jobject b)
{
	return (*env)->IsSameObject(env, a, b);
}

static bool finishing(JNIEnv *env, jobject activity)
{
	return jc_get_Activity_finishing(env, activity);
}

static jobject window_of(JNIEnv *env, jobject activity)
{
	return jc_get_Activity_window(env, activity);
}

static jobject decor_of(JNIEnv *env, jobject activity)
{
	jobject window = window_of(env, activity);
	jobject decor = jc_get_Window_decorView(env, window);
	(*env)->DeleteLocalRef(env, window);
	return decor;
}

static struct ui_view *root_of(JNIEnv *env, jobject activity)
{
	jobject decor = decor_of(env, activity);
	struct ui_view *root = _PTR(jc_get_View_widget(env, decor));
	(*env)->DeleteLocalRef(env, decor);
	return root;
}

static void push(JNIEnv *env, struct atl_app *app, jobject activity)
{
	if (app->n_activities == app->activities_size) {
		app->activities_size = app->activities_size ? app->activities_size * 2 : 8;
		app->activities = realloc(app->activities, app->activities_size * sizeof(*app->activities));
		if (!app->activities)
			abort();
	}
	app->activities[app->n_activities++] = _REF(activity);
}

static void window_focus(JNIEnv *env, jobject activity, bool focused)
{
	jc_Activity_atlWindowFocusChanged(env, activity, focused);
	exit_on_exception(env);
}

static void pause_activity(JNIEnv *env, struct atl_app *app, jobject activity)
{
	jc_Activity_atlPerformPause(env, activity);
	exit_on_exception(env);
	windows_token_visible(env, app, activity, false);
}

static void stop_activity(JNIEnv *env, jobject activity)
{
	jc_Activity_atlPerformStop(env, activity);
	exit_on_exception(env);
	jc_set_Activity_lifecycle(env, activity, STOPPED);
}

// also for one that finished between its start and its resume: a stop without a pause, as AOSP's
static void step_down(JNIEnv *env, struct atl_app *app, jobject activity)
{
	int lifecycle = jc_get_Activity_lifecycle(env, activity);
	if (lifecycle == RESUMED)
		pause_activity(env, app, activity);
	else if (lifecycle == STARTED) // paused for the new intent that finished it: its windows still show
		windows_token_visible(env, app, activity, false);
	if (app->front_activity && same(env, app->front_activity, activity))
		app->front_activity = NULL;
	if (lifecycle == STARTED || lifecycle == RESUMED) {
		stop_activity(env, activity);
		window_focus(env, activity, false);
	}
}

static void show(JNIEnv *env, struct atl_app *app, jobject activity)
{
	app->front_activity = activity;
	ui_window_show_activity(app->window, root_of(env, activity));
	jobject window = window_of(env, activity);
	jc_Window_updateFrame(env, window);
	exit_on_exception(env);
	jc_Window_dispatchInsets(env, window);
	exit_on_exception(env);
	(*env)->DeleteLocalRef(env, window);
}

/* Brings the stack's activity to the front. forward: AOSP's isForward, false for one that a finish
 * uncovers. Stops after the callback that finished it. */
static void bring_to_front(JNIEnv *env, struct atl_app *app, jobject activity, bool forward)
{
	jc_set_Activity_soft_forward(env, activity, forward);
	jc_Activity_atlDeliverResults(env, activity);
	exit_on_exception(env);
	if (finishing(env, activity))
		return;
	if (jc_get_Activity_lifecycle(env, activity) == STOPPED) {
		jc_Activity_onRestart(env, activity);
		exit_on_exception(env);
		if (finishing(env, activity))
			return;
	}
	jc_Activity_atlPerformStart(env, activity);
	exit_on_exception(env);
	jc_set_Activity_lifecycle(env, activity, STARTED);
	if (finishing(env, activity))
		return;
	show(env, app, activity);
	jc_Activity_atlPerformResume(env, activity);
	exit_on_exception(env);
	jc_set_Activity_lifecycle(env, activity, RESUMED);
	if (finishing(env, activity))
		return;
	jc_Activity_atlPerformPostResume(env, activity);
	exit_on_exception(env);
	if (finishing(env, activity))
		return;
	windows_token_visible(env, app, activity, true);
	if (app->window_ready && !finishing(env, activity))
		window_focus(env, activity, true);
}

// the topmost one that isn't finishing, as AOSP's topRunningActivity; NULL: none
static jobject top_running(JNIEnv *env, struct atl_app *app)
{
	for (size_t i = app->n_activities; i-- > 0;) {
		if (!finishing(env, app->activities[i]))
			return app->activities[i];
	}
	return NULL;
}

static void update_back(JNIEnv *env, struct atl_app *app)
{
	jobject current = app->front_activity;
	ui_window_set_back_enabled(app->window, app->n_activities > 1 || (current && jc_overrides(env, current, JC_Activity_onBackPressed)));
}

/* Without an activity in front, brings the topmost one there while the task is. arrived: just started or given a new
 * intent, or NULL; while a start is posted no other one comes, and the host keeps the window's state. */
static void settle(JNIEnv *env, struct atl_app *app, jobject arrived, bool forward)
{
	if (!app->front_activity && app->task_front) {
		jobject top = top_running(env, app);
		bool has_arrived = top && arrived && same(env, top, arrived);
		if (top && (has_arrived || !app->starts_posted))
			bring_to_front(env, app, top, has_arrived || forward);
	}
	if (!app->front_activity && !(app->task_front && app->starts_posted))
		atl_window_state_reset(app);
	windows_update(env, app);
	update_back(env, app);
	if (ATL_ONE_PROCESS && app->front_activity && !app->starts_posted && jc_get_Activity_lifecycle(env, app->front_activity) == RESUMED)
		atl_watch_started(app);
}

// joined: its views are in the window
static void destroy(JNIEnv *env, struct atl_app *app, jobject activity, bool joined)
{
	if (joined) {
		jobject decor = decor_of(env, activity);
		jc_View_dispatchDetachedFromWindow(env, decor);
		exit_on_exception(env);
		ui_window_remove_activity(app->window, _PTR(jc_get_View_widget(env, decor)));
		(*env)->DeleteLocalRef(env, decor);
	}
	jc_Activity_atlPerformDestroy(env, activity);
	exit_on_exception(env);
	windows_owner_closed(env, app, activity);
}

void activity_start(JNIEnv *env, struct atl_app *app, jobject activity)
{
	if (app->front_activity)
		step_down(env, app, app->front_activity);
	jc_Activity_atlPerformCreate(env, activity, NULL);
	exit_on_exception(env);
	if (!finishing(env, activity)) {
		jc_Activity_onPostCreate(env, activity, NULL);
		exit_on_exception(env);
	}
	if (finishing(env, activity)) { // its close settles
		destroy(env, app, activity, false);
		return;
	}
	push(env, app, activity);
	jobject decor = decor_of(env, activity);
	ui_window_add_activity(app->window, _PTR(jc_get_View_widget(env, decor)));
	jc_View_dispatchAttachedToWindow(env, decor);
	exit_on_exception(env);
	(*env)->DeleteLocalRef(env, decor);
	settle(env, app, activity, false);
}

JNIEXPORT void JNICALL Java_android_app_Activity_nativeStartPosted(JNIEnv *env, jclass class, jobject context, jboolean posted)
{
	atl_app_of(env, context)->starts_posted += posted ? 1 : -1;
}

JNIEXPORT void JNICALL Java_android_app_Activity_nativeStartActivity(JNIEnv *env, jclass class, jobject activity)
{
	activity_start(env, atl_app_of(env, activity), activity);
}

JNIEXPORT void JNICALL Java_android_app_Activity_nativeFinish(JNIEnv *env, jobject this)
{
	struct atl_app *app = atl_app_of(env, this);
	size_t index = 0;
	while (index < app->n_activities && !same(env, app->activities[index], this))
		index++;
	if (index == app->n_activities) { // it finished in its onCreate, or went with those above another
		if (!jc_get_Activity_recreating(env, this))
			settle(env, app, NULL, false);
		return;
	}
	jobject activity = app->activities[index];
	step_down(env, app, activity);
	memmove(&app->activities[index], &app->activities[index + 1], (--app->n_activities - index) * sizeof(*app->activities));
	// its new instance starts right after this, over the one below
	if (!jc_get_Activity_recreating(env, activity))
		settle(env, app, NULL, false);
	destroy(env, app, activity, true);
	_UNREF(activity);
}

static void end_if_empty(void *data)
{
	struct atl_app *app = data;
	if (!app->n_activities && !app->starts_posted && !atl_app_has_ended(app))
		atl_app_end(app, ATL_END_FINISHED, 0);
}

JNIEXPORT void JNICALL Java_android_app_Activity_nativeEndIfEmpty(JNIEnv *env, jobject this)
{
	struct atl_app *app = atl_app_of(env, this);
	if (!app->n_activities)
		loop_main_post(app->loop, end_if_empty, app);
}

// after a pause for a new intent; stops after the callback that finished it
static void resume_again(JNIEnv *env, jobject activity)
{
	if (finishing(env, activity))
		return;
	jc_Activity_atlDeliverResults(env, activity);
	exit_on_exception(env);
	if (finishing(env, activity))
		return;
	jc_Activity_atlPerformResume(env, activity);
	exit_on_exception(env);
	jc_set_Activity_lifecycle(env, activity, RESUMED);
	if (finishing(env, activity))
		return;
	jc_Activity_atlPerformPostResume(env, activity);
	exit_on_exception(env);
}

JNIEXPORT jboolean JNICALL Java_android_app_Activity_nativeResumeActivity(JNIEnv *env, jclass class, jobject context, jclass activity_class, jobject intent)
{
	struct atl_app *app = atl_app_of(env, context);
	jobject found = NULL;
	size_t keep = app->n_activities;
	for (; keep; keep--) {
		jobject activity = app->activities[keep - 1];
		jclass its_class = (*env)->GetObjectClass(env, activity);
		bool matches = same(env, its_class, activity_class) && !finishing(env, activity);
		(*env)->DeleteLocalRef(env, its_class);
		if (matches) {
			found = activity;
			break;
		}
	}
	if (!found)
		return false;

	size_t n_above = app->n_activities - keep;
	jobject *above = malloc((n_above + 1) * sizeof(*above));
	memcpy(above, &app->activities[keep], n_above * sizeof(*above));
	for (size_t i = n_above; i-- > 0;) {
		jc_Activity_atlFinishing(env, above[i]);
		exit_on_exception(env);
		step_down(env, app, above[i]);
	}
	app->n_activities = keep;

	jc_set_Activity_soft_forward(env, found, true);
	bool resumed = app->front_activity && jc_get_Activity_lifecycle(env, found) == RESUMED;
	if (resumed) { // an activity never gets a new intent while resumed
		jc_Activity_atlPerformPause(env, found);
		exit_on_exception(env);
		jc_set_Activity_lifecycle(env, found, STARTED);
	}
	if (!finishing(env, found)) {
		jc_Activity_onNewIntent(env, found, intent);
		exit_on_exception(env);
	}
	if (resumed)
		resume_again(env, found);
	settle(env, app, found, false);
	for (size_t i = n_above; i-- > 0;) {
		destroy(env, app, above[i], true);
		_UNREF(above[i]);
	}
	free(above);
	return true;
}

void activity_close_all(struct atl_app *app)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 16);
	while (app->n_activities) {
		jobject activity = app->activities[app->n_activities - 1];
		jc_Activity_atlFinishing(env, activity);
		exit_on_exception(env);
		step_down(env, app, activity);
		app->n_activities--;
		destroy(env, app, activity, true);
		_UNREF(activity);
	}
	(*env)->PopLocalFrame(env, NULL);
}

void activity_app_over(JNIEnv *env, struct atl_app *app)
{
	while (app->n_activities)
		(*env)->DeleteGlobalRef(env, app->activities[--app->n_activities]);
	free(app->activities);
	app->activities = NULL;
	app->front_activity = NULL;
}

void activity_window_ready(struct atl_app *app)
{
	app->window_ready = true;
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 16);
	jobject current = app->front_activity;
	if (current && jc_get_Activity_lifecycle(env, current) == RESUMED && !finishing(env, current))
		window_focus(env, current, true);
	(*env)->PopLocalFrame(env, NULL);
	atl_test_window_ready(app->window);
}

jobject activity_shown_window(JNIEnv *env, struct atl_app *app)
{
	jobject current = app->front_activity;
	return current && !finishing(env, current) ? window_of(env, current) : NULL;
}

bool activity_window_shown(JNIEnv *env, struct atl_app *app, jobject window)
{
	jobject shown = app ? activity_shown_window(env, app) : NULL;
	bool is_shown = shown && same(env, shown, window);
	(*env)->DeleteLocalRef(env, shown);
	return is_shown;
}

void activity_back(struct atl_app *app)
{
	if (!app->front_activity)
		return;
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 16);
	struct atl_ref *decor = (struct atl_ref *)decor_of(env, app->front_activity);
	int64_t now = atl_uptime_ms();
	struct atl_key key = {.action = ATL_KEY_DOWN, .code = ATL_KEYCODE_BACK, .down_time = now, .time = now};
	atl_upcall_key(decor, &key);
	key.action = ATL_KEY_UP;
	key.time = atl_uptime_ms();
	atl_upcall_key(decor, &key);
	(*env)->PopLocalFrame(env, NULL);
}

static void back(void *data)
{
	activity_back(data);
}

bool atl_nav_back(struct atl_app *app)
{
	return app->running && atl_input_post(app, back, app);
}

static void move_task(struct atl_app *app, bool front, bool by_host)
{
	if (app->task_front == front)
		return;
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 16);
	if (!front && app->front_activity)
		step_down(env, app, app->front_activity);
	app->task_front = front;
	if (front || !by_host)
		atl_watch_left(app, !front);
	settle(env, app, NULL, true);
	if (!front)
		atl_toast_hide(app);
	host_task_moved(app, front, by_host);
	(*env)->PopLocalFrame(env, NULL);
}

static void host_to_back(void *data)
{
	move_task(data, false, true);
}

static void host_to_front(void *data)
{
	move_task(data, true, true);
}

static void app_to_back(void *data)
{
	move_task(data, false, false);
}

// the wish before the start and running's change are under one lock: a call is a wish or a post, never both
static void want_task(struct atl_app *app, bool front)
{
	atl_watch_shown(app, front);
	pthread_mutex_lock(&app->insets_lock);
	bool running = app->running;
	if (!running)
		app->front_wanted = front;
	pthread_mutex_unlock(&app->insets_lock);
	if (running && front) // counted: an app that hung in the back is found
		atl_input_post(app, host_to_front, app);
	else if (running)
		loop_main_post(app->loop, host_to_back, app);
}

void atl_nav_home(struct atl_app *app)
{
	want_task(app, false);
}

void atl_nav_front(struct atl_app *app)
{
	want_task(app, true);
}

void atl_task_apply(struct atl_app *app)
{
	pthread_mutex_lock(&app->insets_lock);
	bool front = app->front_wanted;
	pthread_mutex_unlock(&app->insets_lock);
	if (front == app->task_front)
		return;
	app->task_front = front;
	host_task_moved(app, front, true);
}

JNIEXPORT jboolean JNICALL Java_android_app_Activity_nativeMoveTaskToBack(JNIEnv *env, jobject this)
{
	struct atl_app *app = atl_app_of(env, this);
	return host_task_to_back(app) && loop_main_post(app->loop, app_to_back, app);
}

JNIEXPORT jboolean JNICALL Java_android_app_Activity_isTaskRoot(JNIEnv *env, jobject this)
{
	struct atl_app *app = atl_app_of(env, this);
	return !app->n_activities || same(env, app->activities[0], this);
}

JNIEXPORT jboolean JNICALL Java_android_app_Activity_isInMultiWindowMode(JNIEnv *env, jobject this)
{
	return ui_window_is_multi_window(atl_app_of(env, this)->window);
}

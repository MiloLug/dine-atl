// SPDX-License-Identifier: MIT
#ifndef ANDROID_APP_ACTIVITY_H
#define ANDROID_APP_ACTIVITY_H

#include <jni.h>
#include <stdbool.h>

struct atl_app;

/* An app's stack of activities. All of it runs on the app's Android main thread, and what an app's own
 * code throws there ends the process. */

/** Puts a made, not created Activity on top; one that finishes itself in onCreate never gets there. Takes its own reference. */
void activity_start(JNIEnv *env, struct atl_app *app, jobject activity_object);

/** The app's window has had its first layout: the resumed activity gets the window focus. */
void activity_window_ready(struct atl_app *app);

/** A press of Back, down and up, through the dialog, the focused view and the activity. */
void activity_back(struct atl_app *app);

/** Whether the Java Window is the one of the activity that is shown or just being shown. */
bool activity_window_shown(JNIEnv *env, struct atl_app *app, jobject window);

/** That Window as a new local reference; NULL with the task in the back, no activity, or a finishing one on top. */
jobject activity_shown_window(JNIEnv *env, struct atl_app *app);

/** Closes every activity, the top one first, each with the lifecycle calls it still lacks. */
void activity_close_all(struct atl_app *app);

#endif

/* SPDX-License-Identifier: MIT */
#include <pthread.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"
#include "src/slots/loop.h"

#include "app.h"
#include "nav.h"
#include "windows.h"

void atl_night_apply(JNIEnv *env, struct atl_app *app)
{
	pthread_mutex_lock(&app->insets_lock);
	int night = app->night;
	pthread_mutex_unlock(&app->insets_lock);
	if (night < 0) // UI_DISPLAY_UNKNOWN: the host doesn't say
		return;
	(*env)->PushLocalFrame(env, 8); // posted callbacks run in the base JNI frame, which never pops
	jobjectArray activities = (*env)->NewObjectArray(env, app->n_activities, jc_class(env, JC_CLASS_Activity), NULL);
	for (size_t i = 0; activities && i < app->n_activities; i++)
		(*env)->SetObjectArrayElement(env, activities, i, app->activities[i]);
	bool changed = activities && jc_ATLLoadedApp_applyNight(env, app->record, night, activities);
	exit_on_exception(env);
	if (changed)
		windows_dispatch_configuration(app);
	(*env)->PopLocalFrame(env, NULL);
}

static void night_changed(void *data)
{
	atl_night_apply(get_jni_env(), data);
}

void atl_nav_set_night(struct atl_app *app, int night)
{
	pthread_mutex_lock(&app->insets_lock);
	app->night = night;
	pthread_mutex_unlock(&app->insets_lock);
	if (app->running) // before the start: its start applies it (atl_app_create)
		loop_main_post(app->loop, night_changed, app);
}

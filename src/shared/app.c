/* SPDX-License-Identifier: MIT */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include <art_embedder.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLLoadedApp.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLLoadedAppManager.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "access_service.h"
#include "app.h"
#include "app_end.h"
#include "clipboard_service.h"
#include "connectivity_service.h"
#include "device_delivery.h"
#include "location_service.h"
#include "media_codecs.h"
#include "media_extractors.h"
#include "media_focus.h"
#include "media_player_service.h"
#include "media_service.h"
#include "picked_files.h"
#include "push_service.h"
#include "sensor_service.h"
#include "speech_service.h"
#include "upcall.h"
#include "vibrator_service.h"

struct atl_app *atl_app_new(void)
{
	struct atl_app *app = calloc(1, sizeof(*app));
	if (!app)
		abort();
	pthread_mutex_init(&app->insets_lock, NULL);
	pthread_mutex_init(&app->end_lock, NULL);
#ifdef __APPLE__
	pthread_cond_init(&app->end_changed, NULL);
#else
	pthread_condattr_t attr;
	pthread_condattr_init(&attr);
	pthread_condattr_setclock(&attr, CLOCK_MONOTONIC);
	pthread_cond_init(&app->end_changed, &attr);
	pthread_condattr_destroy(&attr);
#endif
	app->task_front = app->front_wanted = true;
	app->screen_brightness = app->activity_state.brightness = -1;
	return app;
}

static char *copy_string(JNIEnv *env, jstring string)
{
	const char *chars = (*env)->GetStringUTFChars(env, string, NULL);
	char *copy = chars ? strdup(chars) : NULL;
	if (!copy)
		abort();
	(*env)->ReleaseStringUTFChars(env, string, chars);
	(*env)->DeleteLocalRef(env, string);
	return copy;
}

static void bind_failure_texts(JNIEnv *env, struct atl_app *app, jobject record)
{
	jstring label = jc_ATLFailures_label(env, record);
	exit_on_exception(env);
	app->label = jstring_to_utf8(env, label);
	exit_on_exception(env);
	(*env)->DeleteLocalRef(env, label);
	jstring version = jc_ATLFailures_version(env, record);
	exit_on_exception(env);
	app->version = jstring_to_utf8(env, version);
	exit_on_exception(env);
	(*env)->DeleteLocalRef(env, version);
	jc_ATLFailures_takeReserve(env);
	exit_on_exception(env);
}

void atl_app_bind(JNIEnv *env, struct atl_app *app, jobject record)
{
	jstring package = jc_ATLLoadedApp_packageName(env, record);
	exit_on_exception(env);
	app->package = copy_string(env, package);
	jstring class_path = jc_ATLLoadedApp_classPath(env, record);
	exit_on_exception(env);
	app->apk_class_path = copy_string(env, class_path);
	jstring data_dir = jc_ATLLoadedApp_dataDir(env, record);
	exit_on_exception(env);
	app->data_dir = copy_string(env, data_dir);
	bind_failure_texts(env, app, record);
	// a thread or a child group copies the tag when it is made: before the app's first of either
	jobject local_group = jc_get_ATLLoadedApp_group(env, record);
	jc_set_ThreadGroup_embedderTag(env, local_group, _INTPTR(app));
	art_set_app_info(env, local_group, jc_ATLLoadedApp_targetSdkVersion(env, record), app->package, app->data_dir);
	exit_on_exception(env);
	jobject group = _REF(local_group), global_record = _REF(record);
	(*env)->DeleteLocalRef(env, local_group);
	pthread_mutex_lock(&app->insets_lock); // the platform's UI thread takes it: no JNI call under it
	app->group = group;
	app->record = global_record;
	pthread_mutex_unlock(&app->insets_lock);
}

int atl_app_join(JNIEnv *env, struct atl_app *app)
{
	bool joined = art_join_thread_group(env, app->group);
	if (!joined) {
		(*env)->ExceptionDescribe(env);
		(*env)->ExceptionClear(env);
	}
	return joined ? 0 : -1;
}

static struct atl_app *only_app;

void atl_app_take_attaches(JNIEnv *env, struct atl_app *app)
{
	if (!art_set_default_attach_group(env, app->group))
		fprintf(stderr, "app: another app has the VM's attached threads\n");
	only_app = app;
}

struct atl_app *atl_app_only(void)
{
	return only_app;
}

jobject atl_app_application(JNIEnv *env, struct atl_app *app)
{
	return jc_ATLLoadedApp_getApplication(env, app->record);
}

struct atl_app *atl_app_of(JNIEnv *env, jobject context)
{
	jobject record = jc_Context_atl_process_app(env, context);
	struct atl_app *app = clear_app_exception(env) || !record ? NULL : _PTR(jc_get_ATLLoadedApp_native_app(env, record));
	(*env)->DeleteLocalRef(env, record);
	return app || !ATL_ONE_PROCESS ? app : atl_app_current();
}

struct atl_app *atl_app_of_window(JNIEnv *env, jobject window)
{
	jobject context = jc_get_Window_context(env, window);
	struct atl_app *app = context ? atl_app_of(env, context) : ATL_ONE_PROCESS ? atl_app_current() : NULL;
	(*env)->DeleteLocalRef(env, context);
	return app;
}

struct atl_app *atl_app_current(void)
{
	return art_thread_embedder_tag();
}

struct loop_main *atl_app_loop(struct atl_app *app)
{
	return app->loop;
}

void *atl_app_ui(struct atl_app *app)
{
	return app->ui;
}

void atl_app_set_ui(struct atl_app *app, void *ui)
{
	app->ui = ui;
}

struct ui_window *atl_app_window(struct atl_app *app)
{
	return app ? app->window : NULL;
}

struct ui_window *atl_thread_app_window(void)
{
	return atl_app_window(atl_app_current());
}

struct speech_app **atl_app_speech(struct atl_app *app)
{
	return &app->speech;
}

void atl_app_services_end(struct atl_app *app)
{
	access_service_app_end(app); // first: it lets go of threads that wait for the host's answer
	picked_files_app_end(app);
	clipboard_service_app_end(app);
	connectivity_service_app_end(app);
	location_service_app_end(app);
	push_service_app_end(app);
	sensor_service_app_end(app);
	vibrator_service_app_end(app);
	speech_service_app_end(app);
	media_service_app_end(app);
	media_player_service_app_end(app);
	media_codecs_app_end(app);
	media_extractors_app_end(app);
}

JNIEXPORT void JNICALL Java_android_atl_ATLLoadedApp_nativeEnd(JNIEnv *env, jclass class, jlong app)
{
	atl_app_end(_PTR(app), ATL_END_FINISHED, 0);
}

JNIEXPORT jobject JNICALL Java_android_atl_ATLLoadedApp_ofCurrentThread(JNIEnv *env, jclass class)
{
	struct atl_app *app = atl_app_current();
	return app ? (*env)->NewLocalRef(env, app->record) : NULL;
}

JNIEXPORT jboolean JNICALL Java_android_atl_ATLLoadedAppManager_isOneProcess(JNIEnv *env, jclass class)
{
	return ATL_ONE_PROCESS;
}

#ifdef ATL_TEST_HOOKS
static void *attach_without_group(void *app)
{
	JNIEnv *env;
	if ((*jvm)->AttachCurrentThread(jvm, (void *)&env, NULL) != JNI_OK)
		abort();
	*(struct atl_app **)app = atl_app_current();
	(*jvm)->DetachCurrentThread(jvm);
	return NULL;
}

JNIEXPORT jobject JNICALL Java_android_atl_ATLTestHooks_attachedApp(JNIEnv *env, jclass class)
{
	struct atl_app *app;
	pthread_t thread;
	if (pthread_create(&thread, NULL, attach_without_group, &app) || pthread_join(thread, NULL))
		abort();
	return app ? (*env)->NewLocalRef(env, app->record) : NULL;
}

JNIEXPORT jlong JNICALL Java_android_atl_ATLTestHooks_newAppNative(JNIEnv *env, jclass class, jobject record)
{
	struct atl_app *app = atl_app_new();
	atl_app_bind(env, app, record);
	return _INTPTR(app);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_endAppNative(JNIEnv *env, jclass class, jlong app)
{
	struct atl_app *ended = _PTR(app);
	ended->outcome = ATL_END_FINISHED + 1; // it has no loop, and its threads stay
	atl_app_services_end(ended);
	media_java_app_end(ended);
	atl_device_delivery_end(ended);
}
#endif

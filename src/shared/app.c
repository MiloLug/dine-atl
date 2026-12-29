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
#include "timed_wait.h"
#include "upcall.h"
#include "vibrator_service.h"

struct atl_app *atl_app_new(void)
{
	struct atl_app *app = calloc(1, sizeof(*app));
	if (!app)
		abort();
	pthread_mutex_init(&app->insets_lock, NULL);
	pthread_mutex_init(&app->end_lock, NULL);
	pthread_mutex_init(&app->free_lock, NULL);
	app->unfreed_tail = &app->unfreed;
	atl_cond_init(&app->end_changed);
	app->task_front = app->front_wanted = true;
	app->screen_brightness = app->activity_state.brightness = -1;
	return app;
}

// frees string, unless it gives NULL: with an exception pending, without memory, and for null
static char *take_string(JNIEnv *env, jstring string)
{
	char *utf8 = jstring_to_utf8(env, string);
	if (!utf8)
		return NULL;
	(*env)->DeleteLocalRef(env, string);
	return utf8;
}

int atl_app_bind(JNIEnv *env, struct atl_app *app, jobject record)
{
	// a thread or a child group copies the tag when it is made: before the app's first of either
	jobject local_group = jc_get_ATLLoadedApp_group(env, record);
	jobject group = (*env)->NewGlobalRef(env, local_group), global_record = group ? (*env)->NewGlobalRef(env, record) : NULL;
	if (!global_record) {
		(*env)->DeleteGlobalRef(env, group);
		(*env)->DeleteLocalRef(env, local_group);
		return -1;
	}
	jc_set_ThreadGroup_embedderTag(env, local_group, _INTPTR(app));
	char *package = take_string(env, jc_ATLLoadedApp_packageName(env, record));
	char *class_path = package ? take_string(env, jc_ATLLoadedApp_classPath(env, record)) : NULL;
	char *data_dir = class_path ? take_string(env, jc_ATLLoadedApp_dataDir(env, record)) : NULL;
	int target_sdk = data_dir ? jc_ATLLoadedApp_targetSdkVersion(env, record) : 0;
	if (data_dir && !(*env)->ExceptionCheck(env))
		art_set_app_info(env, local_group, target_sdk, package, data_dir);
	(*env)->DeleteLocalRef(env, local_group);
	char *label = data_dir && !(*env)->ExceptionCheck(env) ? take_string(env, jc_ATLFailures_label(env, record)) : NULL;
	char *version = label ? take_string(env, jc_ATLFailures_version(env, record)) : NULL;
	if (label && !(*env)->ExceptionCheck(env))
		jc_ATLFailures_takeReserve(env);

	pthread_mutex_lock(&app->insets_lock); // the platform's UI thread takes it: no JNI call under it
	app->package = package;
	app->apk_class_path = class_path;
	app->data_dir = data_dir;
	app->label = label;
	app->version = version;
	app->group = group;
	app->record = global_record;
	pthread_mutex_unlock(&app->insets_lock);
	return label && !(*env)->ExceptionCheck(env) ? 0 : -1;
}

void atl_app_release(JNIEnv *env, struct atl_app *app)
{
	activity_app_over(env, app);
	windows_app_over(env, app);
	menu_app_over(env, app);
	(*env)->DeleteGlobalRef(env, app->handled);
	app->handled = NULL;
	pthread_mutex_lock(&app->insets_lock);
	jobject record = app->record, group = app->group;
	app->record = app->group = NULL;
	pthread_mutex_unlock(&app->insets_lock);
	(*env)->DeleteGlobalRef(env, record);
	(*env)->DeleteGlobalRef(env, group);
}

int atl_app_join(JNIEnv *env, struct atl_app *app)
{
	return art_join_thread_group(env, app->group) ? 0 : -1;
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

const char *atl_app_package(struct atl_app *app)
{
	pthread_mutex_lock(&app->insets_lock);
	const char *package = app->package;
	pthread_mutex_unlock(&app->insets_lock);
	return package;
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

bool atl_app_services_over(struct atl_app *app)
{
	return app && app->services_over;
}

void atl_app_services_end(struct atl_app *app)
{
	static const struct {
		const char *name;
		void (*end)(struct atl_app *app);
	} services[] = {
		{"access", access_service_app_end}, // first: it lets go of threads that wait for the host's answer
		{"media focus", media_focus_app_end}, // before what may hang: it takes the host's events off the app
		{"picked files", picked_files_app_end},
		{"clipboard", clipboard_service_app_end},
		{"connectivity", connectivity_service_app_end},
		{"location", location_service_app_end},
		{"push", push_service_app_end},
		{"sensors", sensor_service_app_end},
		{"vibrator", vibrator_service_app_end},
		{"speech", speech_service_app_end},
		{"sound", media_service_app_end},
		{"media players", media_player_service_app_end},
		{"media codecs", media_codecs_app_end}, // these after the sound they feed
		{"media extractors", media_extractors_app_end},
	};
	app->services_over = true;
	for (size_t i = 0; i < sizeof(services) / sizeof(*services); i++) {
		atl_end_at(app, ATL_END_SERVICES, services[i].name);
		services[i].end(app);
	}
}

JNIEXPORT void JNICALL Java_android_atl_ATLLoadedApp_nativeEnd(JNIEnv *env, jclass class, jlong app)
{
	atl_app_end(_PTR(app), ATL_END_FINISHED, 0);
}

JNIEXPORT jboolean JNICALL Java_android_atl_ATLLoadedApp_nativeHasEnded(JNIEnv *env, jclass class, jlong ptr)
{
	struct atl_app *app = _PTR(ptr);
	return app && atl_app_has_ended(app);
}

JNIEXPORT jobject JNICALL Java_android_atl_ATLLoadedApp_ofCurrentThread(JNIEnv *env, jclass class)
{
	struct atl_app *app = atl_app_current();
	return app ? (*env)->NewLocalRef(env, app->record) : NULL;
}

JNIEXPORT jboolean JNICALL Java_android_atl_ATLLoadedAppManager_nativeHasEnded(JNIEnv *env, jclass class, jlong app)
{
	return atl_app_has_ended(_PTR(app));
}

JNIEXPORT jboolean JNICALL Java_android_atl_ATLLoadedAppManager_nativeIsOver(JNIEnv *env, jclass class, jlong app)
{
	return atl_app_is_over(_PTR(app));
}

JNIEXPORT jboolean JNICALL Java_android_atl_ATLLoadedAppManager_nativeAwaitOver(JNIEnv *env, jclass class, jlong last, jlong next)
{
	return atl_app_await_over(env, _PTR(last), _PTR(next));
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
	if (atl_app_bind(env, app, record))
		abort();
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

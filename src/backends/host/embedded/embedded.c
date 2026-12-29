/* SPDX-License-Identifier: MIT */
#include <limits.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>

#include "src/api-impl-jni/app/android_app_Activity.h"
#include "src/shared/app.h"
#include "src/shared/app_end.h"
#include "src/shared/failure.h"
#include "src/shared/permissions_reset.h"
#include "src/shared/startup.h"
#include "src/shared/test_hooks.h"
#include "src/slots/host.h"
#include "src/slots/loop.h"
#include "src/slots/ui.h"

#include "atl_embedded.h"

static struct atl_paths paths;

/* ART on Apple loads a library linked into the app only if this hook exists (System.loadLibrary
 * finds natives with dlsym on the main image). ART rejects JNI_VERSION_1_8. */
JNIEXPORT jint JNICALL JNI_OnLoad_translation_layer_main(JavaVM *vm, void *reserved)
{
	return JNI_VERSION_1_6;
}

JavaVMOption *atl_embedded_vm_options(const struct atl_embedded_config *config, int *count)
{
	paths = (struct atl_paths){
		.runtime_jar = (char *)config->api_impl_jar,
		.framework_apk = (char *)config->framework_res_apk,
		.instrumentation_jar = (char *)config->instrumentation_jar,
	};
	return atl_vm_options(&paths, count);
}

static struct atl_window_config window_config(const struct atl_embedded_config *config)
{
	return (struct atl_window_config){
		.width = config->window_width ?: ATL_WINDOW_WIDTH_DEFAULT,
		.height = config->window_height ?: ATL_WINDOW_HEIGHT_DEFAULT,
		.density_dpi = config->density_dpi ?: ATL_DENSITY_DPI_DEFAULT,
		.night = config->night ?: UI_DISPLAY_UNKNOWN,
	};
}

static struct atl_embedded_vm_listener vm_listener; // set before the VM and any app

int atl_embedded_open(const struct atl_embedded_config *config, const char *prefix, const struct atl_embedded_vm_listener *listener)
{
	atl_screen = window_config(config);
	if (listener)
		vm_listener = *listener;
	return prefix && !setenv("DINE_PREFIX", prefix, 1) ? atl_open_prefix() : -1;
}

int atl_embedded_vm_init(JNIEnv *env)
{
	return atl_vm_init(env, &atl_screen);
}

void atl_embedded_vm_options_free(JavaVMOption *options, int count)
{
	atl_vm_options_free(options, count);
}

struct atl_app *atl_embedded_app_new(const struct atl_embedded_listener *listener)
{
	struct atl_app *app = atl_app_new();
	if (listener)
		app->listener = *listener;
	return app;
}

bool host_task_to_back(struct atl_app *app)
{
	return true;
}

void host_task_moved(struct atl_app *app, bool front, bool by_host)
{
	if (app->listener.task_moved)
		app->listener.task_moved(app->listener.context, app, front, by_host);
}

void host_gesture_exclusion_changed(struct atl_app *app, const struct atl_gesture_exclusion *exclusion)
{
	if (app->listener.exclusion_changed)
		app->listener.exclusion_changed(app->listener.context, app, exclusion);
}

/* A no-op: no public iOS API withdraws an app's brightness request, so the user's level wouldn't
 * come back (Dine's :=general-todo::DINE-11=:). */
void host_screen_brightness(struct atl_app *app, float brightness)
{
}

void host_keep_screen_on(struct atl_app *app, bool on)
{
	if (app->listener.keep_screen_on)
		app->listener.keep_screen_on(app->listener.context, app, on);
}

void host_app_end(struct atl_app *app)
{
	loop_main_quit(app->loop);
}

void host_app_ending(struct atl_app *app)
{
	if (app->listener.ending)
		app->listener.ending(app->listener.context, app);
}

void host_app_failed(struct atl_app *app, const struct atl_failure *failure, const char *report)
{
	if (app->listener.failed)
		app->listener.failed(app->listener.context, app, failure, report);
}

void host_app_ended(struct atl_app *app, const struct atl_failure *failure, const char *report, int status)
{
	if (app->listener.ended)
		app->listener.ended(app->listener.context, app, failure, report, status);
}

void host_app_hung(struct atl_app *app, bool start)
{
	if (app->listener.hung)
		app->listener.hung(app->listener.context, app, start);
}

void host_app_answered(struct atl_app *app)
{
	if (app->listener.answered)
		app->listener.answered(app->listener.context, app);
}

void host_vm_stuck(struct atl_app *app)
{
	if (app->listener.vm_stuck)
		app->listener.vm_stuck(app->listener.context);
}

void host_vm_answered(struct atl_app *app)
{
	if (app->listener.vm_answered)
		app->listener.vm_answered(app->listener.context);
}

void host_failed_outside(const char *report)
{
	if (vm_listener.failed_outside)
		vm_listener.failed_outside(vm_listener.context, report);
}

// no calls between Dine's apps yet
bool host_starts_external_services(void)
{
	return false;
}

void host_start_external_service(struct atl_app *app, struct atl_ref *intent) {}

// false: the app has ended before its loop
static bool start(JNIEnv *env, struct atl_app *app, const struct atl_embedded_config *config)
{
	if (atl_app_prepare(env, app, (char *const[]){(char *)config->apk}, 1, NULL) < 0 ||
	    !atl_app_create(env, app, ui_window_new(app, config->surface)))
		return false;
	if (config->instrumentation) {
		bool created = atl_instrumentation_create(env, app, config->instrumentation);
		atl_watch_started(app);
		if (!created)
			return false;
	} else {
		jobject activity = atl_activity_create_main(env, app, config->activity, NULL);
		if (!activity)
			return false;
		activity_start(env, app, activity);
		(*env)->DeleteLocalRef(env, activity); // this frame lasts the app's lifetime
	}
	if (app->listener.started && !atl_app_has_ended(app))
		app->listener.started(app->listener.context, app);
	return true;
}

void atl_embedded_app_starts(struct atl_app *app)
{
	atl_watch_start(app);
}

int atl_embedded_main(JNIEnv *env, const struct atl_embedded_config *config)
{
	struct atl_app *app = config->app;
	struct atl_window_config window = window_config(config);
	pthread_mutex_lock(&app->insets_lock); // each app's own, not the screen's (atl_embedded_open)
	if (!app->host_width) {
		app->host_width = window.width;
		app->host_height = window.height;
	}
	if (!app->night) // 0: the host set none before the start (atl_nav_set_night)
		app->night = window.night;
	pthread_mutex_unlock(&app->insets_lock);
	if (!atl_app_has_ended(app) && start(env, app, config)) // closed while it waited for the VM: nothing is installed
		loop_main_run(app->loop);
	atl_app_main_over(app);
	return app->end_status;
}

void atl_embedded_start_failed(struct atl_app *app, const char *why)
{
	atl_app_start_failed(NULL, app, why);
	atl_app_main_over(app);
}

void atl_embedded_no_vm(const char *why)
{
	atl_ends_no_vm();
	struct atl_failure failure = {.code = ATL_FAILURE_NO_VM, .summary = why};
	char path[PATH_MAX];
	const char *report = atl_failure_report(&failure, path, sizeof(path)) ? path : NULL;
	if (vm_listener.no_vm)
		vm_listener.no_vm(vm_listener.context, report);
}

void atl_embedded_no_start(struct atl_app *app)
{
	atl_app_main_over(app);
}

/* Temporary (:=general-todo::DINE-18=:): Dine's launcher reset of every app's permission answers */
int atl_embedded_reset_permissions(const char *prefix)
{
	return atl_permissions_reset(prefix);
}

#ifdef ATL_TEST_HOOKS
const char *atl_embedded_test_dump(struct atl_app *app)
{
	return atl_test_dump(app);
}
#endif

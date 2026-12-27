/* SPDX-License-Identifier: MIT */
#include <stdbool.h>
#include <stdio.h>

#include "src/api-impl-jni/app/android_app_Activity.h"
#include "src/shared/app.h"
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
	};
	if (atl_open_prefix() < 0)
		return NULL;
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

int atl_embedded_vm_init(JNIEnv *env, const struct atl_embedded_config *config)
{
	struct atl_window_config window = window_config(config);
	return atl_vm_init(env, &window);
}

void atl_embedded_vm_options_free(JavaVMOption *options, int count)
{
	atl_vm_options_free(options, count);
}

struct atl_app *atl_embedded_app_new(void)
{
	return atl_app_new();
}

bool host_task_to_back(struct atl_app *app)
{
	return true;
}

void host_task_moved(struct atl_app *app, bool front, bool by_host)
{
	if (app->listener && app->listener->task_moved)
		app->listener->task_moved(app->listener->context, app, front, by_host);
}

void host_gesture_exclusion_changed(struct atl_app *app, const struct atl_gesture_exclusion *exclusion)
{
	if (app->listener && app->listener->exclusion_changed)
		app->listener->exclusion_changed(app->listener->context, app, exclusion);
}

/* A no-op: no public iOS API withdraws an app's brightness request, so the user's level wouldn't
 * come back (Dine's :=general-todo::DINE-11=:). */
void host_screen_brightness(struct atl_app *app, float brightness)
{
}

void host_keep_screen_on(struct atl_app *app, bool on)
{
	if (app->listener && app->listener->keep_screen_on)
		app->listener->keep_screen_on(app->listener->context, app, on);
}

void host_app_end(struct atl_app *app)
{
	loop_main_quit(app->loop);
}

void host_process_failed(const struct atl_failure *failure, const char *report) {}

// no calls between Dine's apps yet
bool host_starts_external_services(void)
{
	return false;
}

void host_start_external_service(struct atl_app *app, struct atl_ref *intent) {}

static int exited(struct atl_app *app, int status)
{
	if (app->listener && app->listener->exited)
		app->listener->exited(app->listener->context, app, status);
	return status;
}

int atl_embedded_main(JNIEnv *env, const struct atl_embedded_config *config)
{
	struct atl_app *app = config->app;
	app->listener = config->listener;
	struct atl_window_config window = window_config(config);
	pthread_mutex_lock(&app->insets_lock); // each app's own, not only the first's (atl_embedded_vm_init)
	if (!app->host_width) {
		app->host_width = window.width;
		app->host_height = window.height;
	}
	if (!app->night) // 0: the host set none before the start (atl_nav_set_night)
		app->night = window.night;
	pthread_mutex_unlock(&app->insets_lock);
	if (atl_app_prepare(env, app, (char *const[]){(char *)config->apk}, 1, NULL) < 0)
		return exited(app, -1);

	atl_app_create(env, app, ui_window_new(app, config->surface));
	jobject activity = atl_activity_create_main(env, app, config->activity, NULL);
	activity_start(env, app, activity);
	(*env)->DeleteLocalRef(env, activity); // this frame lasts the app's lifetime
	loop_main_run(app->loop);
	ui_window_close(app->window);
	return exited(app, app->end_status);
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

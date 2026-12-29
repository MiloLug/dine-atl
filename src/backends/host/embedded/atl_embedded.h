/* SPDX-License-Identifier: MIT */
#ifndef ATL_EMBEDDED_H
#define ATL_EMBEDDED_H

#include <jni.h>

#include "nav.h"

#ifdef __cplusplus
extern "C" {
#endif

/* ATL inside an app that owns the VM. The embedder calls atl_embedded_open, creates the one VM with its boot
 * class path, its own flags and atl_embedded_vm_options, then calls atl_embedded_vm_init. Per app it makes the
 * app's handle with atl_embedded_app_new (nav.h takes it, also before the start) and calls atl_embedded_main on a
 * thread attached to the VM, which becomes that app's Android main thread; an app may be there before the VM is.
 * The prefix (registry, apps, data) is atl_embedded_open's. */

/* listener: copied; NULL: none. */
struct atl_app *atl_embedded_app_new(const struct atl_embedded_listener *listener);

struct atl_embedded_config {
	const char *api_impl_jar;
	const char *framework_res_apk;
	const char *apk;
	const char *activity; // NULL: the manifest's main activity
	const char *instrumentation;     // class of an Instrumentation to run in place of an activity; NULL: none
	const char *instrumentation_jar; // its jar, for the VM's class path; NULL: none
	int window_width;     // px; 0: ATL's default size
	int window_height;
	int density_dpi;      // 0: 160
	int night;            // Configuration.UI_MODE_NIGHT_YES or _NO; 0: unknown
	void *surface;        // the platform view the app's views go in (ui=uikit: a UIView, which
	                      // may adopt ATLSurface from surface.h); NULL: none
	struct atl_app *app; // from atl_embedded_app_new
};

/* Once, before the VM and any app. config: only its window counts, the screen that apps read (Display,
 * DisplayMetrics) until the process ends, a present limit (:=bug-tracker::DINE-26=:). prefix: made when it isn't there;
 * NULL: none. listener: copied; NULL: none. -1 without a prefix, whose D03 has no report then. */
int atl_embedded_open(const struct atl_embedded_config *config, const char *prefix, const struct atl_embedded_vm_listener *listener);
/* The VM's options from config's jars; NULL on error, after printing it to stderr. */
JavaVMOption *atl_embedded_vm_options(const struct atl_embedded_config *config, int *count);
void atl_embedded_vm_options_free(JavaVMOption *options, int count);
/* Once, on the new VM. -1 on error. The calling thread may detach afterwards. */
int atl_embedded_vm_init(JNIEnv *env);
/* First on the app's own thread, before that waits for the VM or attaches to it: a start that doesn't
 * finish is watched from here on. */
void atl_embedded_app_starts(struct atl_app *app);
/* Runs config's app until it ends; also returns when it can't start, or has ended before its start.
 * The status it ended with, which the listener hears too: ended comes before this returns or after it. */
int atl_embedded_main(JNIEnv *env, const struct atl_embedded_config *config);
/* In place of atl_embedded_main, when app gets no thread that is attached to the VM: its start failed.
 * why: one line. Any thread. */
void atl_embedded_start_failed(struct atl_app *app, const char *why);
/* The VM couldn't be made or set up, and won't be: ends of apps need none from here on, D03 is reported and the
 * listener's no_vm hears it. why: the step that failed, one line. Any thread. */
void atl_embedded_no_vm(const char *why);
/* In place of atl_embedded_main, after atl_embedded_no_vm: app ends, without a failure of its own. */
void atl_embedded_no_start(struct atl_app *app);

/* Temporary (:=general-todo::DINE-18=:): every app's stored permission answers go at ATL's next read of them, in the
 * prefix at prefix. 0, else -1 with errno. Any thread; no VM. */
int atl_embedded_reset_permissions(const char *prefix);

/* test_hooks builds only: the cli host's -c "dump" for app (test_hooks.h atl_test_dump), from any
 * thread but app's Android main one; NULL once printed, else the problem. */
const char *atl_embedded_test_dump(struct atl_app *app);

#ifdef __cplusplus
}
#endif

#endif

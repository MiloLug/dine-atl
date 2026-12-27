/* SPDX-License-Identifier: MIT */
#ifndef ATL_EMBEDDED_H
#define ATL_EMBEDDED_H

#include <jni.h>

#include "nav.h"

#ifdef __cplusplus
extern "C" {
#endif

/* ATL inside an app that owns the VM. The embedder creates the one VM with its boot class path,
 * its own flags and atl_embedded_vm_options, then atl_embedded_vm_init. Per app it makes the app's
 * handle with atl_embedded_app_new (nav.h takes it, also before the start) and calls
 * atl_embedded_main on a thread attached to the VM, which becomes that app's Android main thread.
 * The prefix (registry, apps, data) is DINE_PREFIX. */

/* listener: copied; NULL: none. */
struct atl_app *atl_embedded_app_new(const struct atl_embedded_listener *listener);

struct atl_embedded_config {
	const char *api_impl_jar;
	const char *framework_res_apk;
	const char *apk;
	const char *activity; // NULL: the manifest's main activity
	int window_width;     // px; 0: ATL's default size
	int window_height;
	int density_dpi;      // 0: 160
	int night;            // Configuration.UI_MODE_NIGHT_YES or _NO; 0: unknown
	void *surface;        // the platform view the app's views go in (ui=uikit: a UIView, which
	                      // may adopt ATLSurface from surface.h); NULL: none
	struct atl_app *app; // from atl_embedded_app_new
};

/* The VM's options from config's jars; NULL on error, after printing it to stderr. */
JavaVMOption *atl_embedded_vm_options(const struct atl_embedded_config *config, int *count);
void atl_embedded_vm_options_free(JavaVMOption *options, int count);
/* Once, on the new VM: the screen from config's window. -1 on error. */
int atl_embedded_vm_init(JNIEnv *env, const struct atl_embedded_config *config);
/* First on the app's own thread, before that attaches to the VM or creates it: a start that doesn't
 * finish is watched from here on. */
void atl_embedded_app_starts(struct atl_app *app);
/* Runs config's app until it ends; also returns when it can't start, or has ended before its start.
 * The status it ended with, which the listener hears too: ended comes before this returns or after it. */
int atl_embedded_main(JNIEnv *env, const struct atl_embedded_config *config);
/* In place of atl_embedded_main, when app gets no thread that is attached to the VM: its start failed.
 * why: one line. Any thread. */
void atl_embedded_start_failed(struct atl_app *app, const char *why);
/* The VM couldn't be made or set up, and won't be: ends of apps need none from here on. Call it before
 * atl_embedded_start_failed. */
void atl_embedded_no_vm(void);

/* Temporary (:=general-todo::DINE-18=:): every app's stored permission answers go at ATL's next read of them, in the
 * prefix at prefix (DINE_PREFIX's). 0, else -1 with errno. Any thread; no VM. */
int atl_embedded_reset_permissions(const char *prefix);

/* test_hooks builds only: the cli host's -c "dump" for app (test_hooks.h atl_test_dump), from any
 * thread but app's Android main one; NULL once printed, else the problem. */
const char *atl_embedded_test_dump(struct atl_app *app);

#ifdef __cplusplus
}
#endif

#endif

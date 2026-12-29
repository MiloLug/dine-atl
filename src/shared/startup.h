/* SPDX-License-Identifier: MIT */
#ifndef SHARED_STARTUP_H
#define SHARED_STARTUP_H

#include <jni.h>
#include <stdbool.h>

#include "upcall.h"

/* Start phases that every host runs, in this order, with host-specific steps between them. */

struct atl_app;
struct ui_window;

// the VM's: every app shares them
struct atl_paths {
	// the class path, in its order
	char *runtime_jar;         // api-impl.jar
	char *framework_apk;       // framework-res.apk
	char *instrumentation_jar; // test_runner.jar, NULL unless instrumenting
	char *library_dir;         // our native libraries, NULL in the embedded host
};

#define ATL_WINDOW_WIDTH_DEFAULT  960
#define ATL_WINDOW_HEIGHT_DEFAULT 540
#define ATL_DENSITY_DPI_DEFAULT   160

/* The screen (atl_screen_get): an embedder's from its opening, else set by atl_vm_init. */
extern struct atl_window_config atl_screen;

/* Opens the prefix ($DINE_PREFIX, else ~/.dine). -1 on error, after printing it. */
int atl_open_prefix(void);
/* atl_open_prefix plus the jars of a Linux install or build dir. Exits on error. */
void atl_prepare(struct atl_paths *paths, bool instrument);
/* ATL's options for JNI_CreateJavaVM, without debug and speed ones such as -Xcheck:jni;
 * NULL on error. Free with atl_vm_options_free once the VM exists. */
JavaVMOption *atl_vm_options(const struct atl_paths *paths, int *count);
void atl_vm_options_free(JavaVMOption *options, int count);
/* Creates the VM, then atl_vm_init. Exits on error. */
JNIEnv *atl_vm_start(const struct atl_paths *paths, char *const *extra_jvm_options, const struct atl_window_config *window);
/* On a VM created with atl_vm_options: loads translation_layer_main. -1 on error. */
int atl_vm_init(JNIEnv *env, const struct atl_window_config *window);
/* After atl_vm_init: a run by path (apks, the base first; installed unless the registry holds
 * them) or of an installed package; binds app to the package's record and makes its data and lib
 * dirs. While the package's last run is still ending it waits (atl_app_await_over). -1 when that failed
 * (atl_app_start_failed), also for a package that runs in this VM, and when app has ended meanwhile: its start
 * goes no further, atl_app_main_over comes next. */
int atl_app_prepare(JNIEnv *env, struct atl_app *app, char *const *apks, int napks, const char *package);
/* On the thread that runs the app, which joins its thread group: main looper, then the record's
 * start (Application, content providers, Application.onCreate). NULL once app has ended: as above. */
jobject atl_app_create(JNIEnv *env, struct atl_app *app, struct ui_window *window);
/* NULL once app has ended. */
jobject atl_activity_create_main(JNIEnv *env, struct atl_app *app, const char *activity_class, const char *uri);
/* In place of a main activity: the runner class_name. False once app has ended. */
bool atl_instrumentation_create(JNIEnv *env, struct atl_app *app, const char *class_name);
/* The hosts' --install (the apks are one package, the base first) and --uninstall, on a VM started
 * without an app; they print the result and return the process's exit status. */
int atl_install(JNIEnv *env, char *const *apks, int napks, bool allow_fake_signature);
int atl_uninstall(JNIEnv *env, const char *package);
/* Ends the process, with the VM's shutdown hooks; with several apps in it an app's ran at its own end. */
void atl_exit(JNIEnv *env, int status);

#endif

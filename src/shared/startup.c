/* SPDX-License-Identifier: MIT */
#define _GNU_SOURCE // dladdr, vasprintf
#include <dlfcn.h>
#include <errno.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "src/slots/host.h"

#include "app.h"
#include "app_end.h"
#include "startup.h"
#include "test_ends.h"
#include "watchdog.h"

struct atl_window_config atl_screen;

static char *prefix;

static char *format(const char *fmt, ...) __attribute__((format(printf, 1, 2)));
static char *format(const char *fmt, ...)
{
	va_list args;
	char *string;
	va_start(args, fmt);
	if (vasprintf(&string, fmt, args) < 0)
		abort();
	va_end(args);
	return string;
}

// prints a failure
static int make_dirs(const char *path)
{
	char *dir = format("%s", path);
	for (char *at = dir + 1;; at++) {
		if (*at != '/' && *at)
			continue;
		char separator = *at;
		*at = '\0';
		if (mkdir(dir, 0700) && errno != EEXIST) {
			fprintf(stderr, "error: can't make %s: %s\n", dir, strerror(errno));
			free(dir);
			return -1;
		}
		if (!separator)
			break;
		*at = separator;
	}
	free(dir);
	return 0;
}

static int make_dir_in(const char *parent, const char *name)
{
	char *dir = format("%s/%s", parent, name);
	int result = make_dirs(dir);
	free(dir);
	return result;
}

static char *working_dir(void)
{
	char *dir = getcwd(NULL, 0);
	if (!dir) {
		perror("error: no working directory");
		exit(1);
	}
	return dir;
}

int atl_open_prefix(void)
{
	const char *set = getenv("DINE_PREFIX"), *home = getenv("HOME");
	char *path;
	if (set && *set == '/') {
		path = format("%s", set);
	} else if (set && *set) {
		char *here = working_dir();
		path = format("%s/%s", here, set);
		free(here);
	} else if (home && *home) {
		path = format("%s/.dine", home);
	} else {
		fprintf(stderr, "error: neither DINE_PREFIX nor HOME is set\n");
		return -1;
	}
	if (make_dirs(path) || make_dir_in(path, "apps") || make_dir_in(path, "data")) {
		free(path);
		return -1;
	}
	free(prefix);
	prefix = path;
	return 0;
}

char *get_prefix_dir(void)
{
	return prefix;
}

JavaVMOption *atl_vm_options(const struct atl_paths *paths, int *count)
{
	JavaVMOption *options = calloc(3, sizeof(*options));
	if (!options)
		return NULL;
	*count = 0;
	options[(*count)++].optionString = format("-Djava.class.path=%s:%s%s%s", paths->runtime_jar, paths->framework_apk,
	                                          paths->instrumentation_jar ? ":" : "", paths->instrumentation_jar ?: "");
	if (paths->library_dir)
		options[(*count)++].optionString = format("-Djava.library.path=%s", paths->library_dir);
	if (ATL_ONE_PROCESS)
		options[(*count)++].optionString = strdup("-Xone-process");
	return options;
}

void atl_vm_options_free(JavaVMOption *options, int count)
{
	for (int i = 0; i < count; i++)
		free((char *)options[i].optionString); // const in AOSP's jni.h
	free(options);
}

// an exception of ATL's own: printed, not left pending
static bool failed(JNIEnv *env)
{
	if (!(*env)->ExceptionCheck(env))
		return false;
	(*env)->ExceptionDescribe(env);
	(*env)->ExceptionClear(env);
	return true;
}

/* Their initializers may call code an app has put into shared state (the default TimeZone, the security
 * providers). Between several apps they run before the first one, so that no app's code runs in them. */
static const char *const initialized_early[] = {
	"android.media.ExifInterface",
	"android.security.keystore.AndroidKeyStoreKeyGeneratorSpi",
};

/* The order counts. DisplayMetrics reads the density once, at its initialization. Context and Uri are
 * initialized before a second thread runs Java: Uri's initializer needs a subclass, whose own needs
 * Uri, so two threads that begin at either end would wait for each other. */
int atl_vm_init(JNIEnv *env, const struct atl_window_config *window)
{
	if (window != &atl_screen) // an embedder's, which other threads read by now
		atl_screen = *window;
	jc_set_Display_window_width(env, window->width);
	jc_set_Display_window_height(env, window->height);
	jc_set_Display_density_dpi(env, window->density_dpi);

	jc_CloseGuard_setEnabled(env, false); // as on Android; an open guard's stack would hold the app that opened it

	jobject loader = jc_JavaClass_getClassLoader(env, jc_class(env, JC_CLASS_ATLLoadedApp));
	jobject runtime = jc_Runtime_getRuntime(env);
	jstring library = _JSTRING("translation_layer_main");
	if (library)
		jc_Runtime_loadLibrary(env, runtime, library, loader);
	(*env)->DeleteLocalRef(env, library);
	(*env)->DeleteLocalRef(env, runtime);
	if (failed(env))
		return -1;

	if ((*env)->GetJavaVM(env, &jvm) != JNI_OK)
		return -1;

	(*env)->DeleteLocalRef(env, jc_get_Context_sys_config(env));
	if (failed(env))
		return -1;
	(*env)->DeleteLocalRef(env, jc_get_Uri_EMPTY(env));
	if (failed(env))
		return -1;
#if ATL_ONE_PROCESS
	jcrt_find_classes(env); // a lookup of a stopping thread would fail
#endif
	if (atl_ends_init(env) < 0 || atl_watch_vm_init() < 0)
		return -1;
	for (size_t i = 0; ATL_ONE_PROCESS && i < sizeof(initialized_early) / sizeof(*initialized_early); i++) {
		jstring name = utf8_to_jstring(env, initialized_early[i]);
		if (name)
			(*env)->DeleteLocalRef(env, jc_JavaClass_forName(env, name, JNI_TRUE, loader));
		(*env)->DeleteLocalRef(env, name);
		if (failed(env))
			return -1;
	}
	(*env)->DeleteLocalRef(env, loader);
	return 0;
}

#ifndef __APPLE__
static void need_file(const char *path)
{
	if (access(path, R_OK)) {
		fprintf(stderr, "error: can't read %s: %s\n", path, strerror(errno));
		exit(1);
	}
}

void atl_prepare(struct atl_paths *paths, bool instrument)
{
	if (atl_open_prefix() < 0)
		exit(1);
	*paths = (struct atl_paths){0};
	if (getenv("RUN_FROM_BUILDDIR")) {
		paths->library_dir = working_dir();
		paths->framework_apk = format("%s/res/framework-res/framework-res.apk", paths->library_dir);
		paths->runtime_jar = format("%s/api-impl.jar", paths->library_dir);
		paths->instrumentation_jar = instrument ? format("%s/test_runner.jar", paths->library_dir) : NULL;
	} else {
		Dl_info art;
		if (!dladdr(JNI_CreateJavaVM, &art)) {
			fprintf(stderr, "error: can't find the ART library\n");
			exit(1);
		}
		char *art_library = realpath(art.dli_fname, NULL);
		if (!art_library) {
			fprintf(stderr, "error: can't find %s: %s\n", art.dli_fname, strerror(errno));
			exit(1);
		}
		*strrchr(art_library, '/') = '\0';
		char *dex_dir = format("%s/../java/dex/android_translation_layer", art_library);
		paths->library_dir = format("%s/natives", dex_dir);
		paths->framework_apk = format("%s/framework-res.apk", dex_dir);
		paths->runtime_jar = format("%s/api-impl.jar", dex_dir);
		paths->instrumentation_jar = instrument ? format("%s/test_runner.jar", dex_dir) : NULL;
		free(dex_dir);
		free(art_library);
	}
	need_file(paths->library_dir);
	need_file(paths->framework_apk);
	need_file(paths->runtime_jar);
	if (paths->instrumentation_jar)
		need_file(paths->instrumentation_jar);
}

JNIEnv *atl_vm_start(const struct atl_paths *paths, char *const *extra_jvm_options, const struct atl_window_config *window)
{
	int n_own, n_extra = 0;
	JavaVMOption *own = atl_vm_options(paths, &n_own);
	while (extra_jvm_options && extra_jvm_options[n_extra])
		n_extra++;
	JavaVMOption *options = own ? calloc(n_own + n_extra + 3, sizeof(*options)) : NULL;
	if (!options)
		abort();
	memcpy(options, own, n_own * sizeof(*options));
	int count = n_own;
	options[count++].optionString = "-Xcheck:jni";
	const char *jdwp_port = getenv("JDWP_LISTEN");
	char *jdwp = jdwp_port ? format("-XjdwpOptions:transport=dt_socket,server=y,suspend=y,address=%s", jdwp_port) : NULL;
	if (jdwp) {
		options[count++].optionString = "-XjdwpProvider:internal";
		options[count++].optionString = jdwp;
	}
	for (int i = 0; i < n_extra; i++)
		options[count++].optionString = extra_jvm_options[i];

	JavaVMInitArgs args = {.version = JNI_VERSION_1_6, .nOptions = count, .options = options, .ignoreUnrecognized = JNI_FALSE};
	JavaVM *vm;
	JNIEnv *env;
	jint result = JNI_CreateJavaVM(&vm, (void **)&env, &args);
	free(jdwp);
	free(options);
	atl_vm_options_free(own, n_own);
	if (result != JNI_OK) {
		fprintf(stderr, "error: can't create the Java VM (%d)\n", result);
		exit(1);
	}
	if (atl_vm_init(env, window) < 0)
		exit(1);
	return env;
}
#endif

static jobjectArray string_array(JNIEnv *env, char *const *strings, int n)
{
	jobjectArray array = (*env)->NewObjectArray(env, n, jc_class(env, JC_CLASS_String), NULL);
	for (int i = 0; array && i < n && !(*env)->ExceptionCheck(env); i++) {
		jstring string = utf8_to_jstring(env, strings[i]);
		if (string)
			(*env)->SetObjectArrayElement(env, array, i, string);
		(*env)->DeleteLocalRef(env, string);
	}
	return array;
}

static void set_host_name(struct atl_app *app, const char *package, const char *apk)
{
	const char *slash = apk ? strrchr(apk, '/') : NULL;
	char *name = strdup(package ?: slash ? slash + 1 : apk);
	pthread_mutex_lock(&app->insets_lock);
	app->host_name = name;
	pthread_mutex_unlock(&app->insets_lock);
}

// with an exception pending: that one, printed
static int start_failed(JNIEnv *env, struct atl_app *app, const char *summary)
{
	bool threw = (*env)->ExceptionCheck(env);
	if (threw && !atl_app_has_ended(app))
		(*env)->ExceptionDescribe(env);
	atl_app_start_failed(env, app, threw ? NULL : summary);
	return -1;
}

int atl_app_prepare(JNIEnv *env, struct atl_app *app, char *const *apks, int napks, const char *package)
{
	set_host_name(app, package, package ? NULL : apks[0]);
	atl_test_start_at(app, "prepare");
	for (int i = 0; !package && i < napks; i++) {
		if (access(apks[i], R_OK)) {
			char *problem = format("can't read %s: %s", apks[i], strerror(errno));
			fprintf(stderr, "error: %s\n", problem);
			atl_app_start_failed(env, app, problem);
			free(problem);
			return -1;
		}
	}
	atl_app_set_preparing(app, true);
	(*env)->PushLocalFrame(env, 16);
	jobjectArray paths = package ? NULL : string_array(env, apks, napks);
	jstring name = !(*env)->ExceptionCheck(env) ? utf8_to_jstring(env, package) : NULL;
	jobject record = !(*env)->ExceptionCheck(env) ? jc_ATLInstaller_prepareApp(env, paths, name, _INTPTR(app)) : NULL;
	atl_app_set_preparing(app, false);
	int result = 0;
	if ((*env)->ExceptionCheck(env) || !record || atl_app_bind(env, app, record))
		result = start_failed(env, app, "no memory for the app");
	else if (make_dirs(app->data_dir) || make_dir_in(app->data_dir, "lib"))
		result = start_failed(env, app, "can't make the app's data directory");
	(*env)->PopLocalFrame(env, NULL);
	atl_test_start_at(app, "bound");
	return atl_app_has_ended(app) ? -1 : result;
}

jobject atl_app_create(JNIEnv *env, struct atl_app *app, struct ui_window *window)
{
	pthread_mutex_lock(&app->insets_lock);
	app->window = window;
	pthread_mutex_unlock(&app->insets_lock);
	atl_test_start_at(app, "join");
	if (atl_app_join(env, app) < 0) {
		start_failed(env, app, NULL);
		return NULL;
	}
	struct loop_main *loop = prepare_main_looper(env);
	atl_test_start_at(app, "looper");

	pthread_mutex_lock(&app->insets_lock);
	app->loop = loop;
	if (!app->host_width) {
		app->host_width = atl_screen.width;
		app->host_height = atl_screen.height;
	}
	app->window_width = app->host_width;
	app->window_height = app->host_height;
	app->insets = app->host_insets;
	if (!app->night) // the host set none
		app->night = atl_screen.night;
	app->running = !app->loop_over; // from here on the host's calls post to the loop
	pthread_mutex_unlock(&app->insets_lock);
	if (atl_app_has_ended(app))
		return NULL;
	atl_task_apply(app);
	atl_night_apply(env, app);

	jobject application = jc_ATLLoadedApp_start(env, app->record, _INTPTR(window));
	exit_on_exception(env);
	atl_test_start_at(app, "application");
	return atl_app_has_ended(app) ? NULL : application;
}

jobject atl_activity_create_main(JNIEnv *env, struct atl_app *app, const char *activity_class, const char *uri)
{
	jstring class_name = utf8_to_jstring(env, activity_class);
	jstring uri_string = !(*env)->ExceptionCheck(env) ? utf8_to_jstring(env, uri) : NULL;
	jobject activity = NULL;
	if (!(*env)->ExceptionCheck(env))
		activity = jc_Activity_createMainActivity(env, app->record, class_name, _INTPTR(app->window), uri_string);
	exit_on_exception(env);
	atl_test_start_at(app, "activity");
	(*env)->DeleteLocalRef(env, class_name);
	(*env)->DeleteLocalRef(env, uri_string);
	return atl_app_has_ended(app) ? NULL : activity;
}

bool atl_instrumentation_create(JNIEnv *env, struct atl_app *app, const char *class_name)
{
	jstring name = utf8_to_jstring(env, class_name);
	if (name)
		jc_Instrumentation_create(env, app->record, name, NULL);
	(*env)->DeleteLocalRef(env, name);
	if ((*env)->ExceptionCheck(env)) // an Error: no runner thread would ever end the app
		start_failed(env, app, NULL);
	return !atl_app_has_ended(app);
}

int atl_install(JNIEnv *env, char *const *apks, int napks, bool allow_fake_signature)
{
	jobjectArray paths = string_array(env, apks, napks);
	int status = !(*env)->ExceptionCheck(env) ? jc_ATLInstaller_cliInstall(env, paths, allow_fake_signature) : 1;
	(*env)->DeleteLocalRef(env, paths);
	return failed(env) ? 1 : status;
}

int atl_uninstall(JNIEnv *env, const char *package)
{
	jstring name = utf8_to_jstring(env, package);
	int status = !(*env)->ExceptionCheck(env) ? jc_ATLInstaller_cliUninstall(env, name) : 1;
	(*env)->DeleteLocalRef(env, name);
	return failed(env) ? 1 : status;
}

void atl_exit(JNIEnv *env, int status)
{
	jobject runtime = jc_Runtime_getRuntime(env); // System.exit ends an app
	if (runtime)
		jc_Runtime_exitVm(env, runtime, status);
	failed(env); // a shutdown hook's
	exit(status);
}

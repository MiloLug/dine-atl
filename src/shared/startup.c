// for dladdr and asprintf
#define _GNU_SOURCE

#include <dlfcn.h>
#include <errno.h>
#include <libgen.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "app.h"
#include "startup.h"

#ifndef DEFFILEMODE
	#define DEFFILEMODE (S_IRUSR | S_IWUSR | S_IRGRP | S_IWGRP | S_IROTH | S_IWOTH) /* 0666*/
#endif
#define DIR_MODE                          (DEFFILEMODE | S_IXUSR | S_IXGRP | S_IXOTH)

#define REL_DEX_INSTALL_PATH              "../java/dex"

#define REL_API_IMPL_JAR_INSTALL_PATH     "android_translation_layer/api-impl.jar"
#define REL_API_IMPL_NATIVES_INSTALL_PATH "android_translation_layer/natives"
#define REL_FRAMEWORK_RES_INSTALL_PATH    "android_translation_layer/framework-res.apk"
#define REL_TEST_RUNNER_JAR_INSTALL_PATH  "android_translation_layer/test_runner.jar"

#define API_IMPL_JAR_PATH_LOCAL           "./api-impl.jar"
#define FRAMEWORK_RES_PATH_LOCAL          "./res/framework-res/framework-res.apk"
#define TEST_RUNNER_JAR_PATH_LOCAL        "./test_runner.jar"

#define JDWP_ARG                          "-XjdwpOptions:transport=dt_socket,server=y,suspend=y,address="

static char *prefix_dir;

struct atl_window_config atl_screen;

char *get_prefix_dir(void)
{
	return prefix_dir;
}

static char *construct_classpath(char *prefix, char *const *cp_array, size_t len)
{
	size_t result_len = strlen(prefix) + 1;
	for (int i = 0; i < len; i++) {
		if (cp_array[i])
			result_len += strlen(cp_array[i]) + 1; // the 1 is for the :
	}

	char *result = malloc(result_len);
	strcpy(result, prefix);
	bool first = true;
	for (int i = 0; i < len; i++) {
		if (cp_array[i]) {
			if (!first)
				strcat(result, ":");
			strcat(result, cp_array[i]);
			first = false;
		}
	}

	return result;
}

static char *find_jar_or_die(char *builddir_path, char *installed_path, char *install_prefix)
{
	char *path;

	if (getenv("RUN_FROM_BUILDDIR")) {
		path = strdup(builddir_path); // for running out of builddir; using strdup so we can always safely call free on this
	} else if (asprintf(&path, "%s/%s", install_prefix, installed_path) < 0) {
		exit(1);
	}

	if (access(path, F_OK) < 0) {
		fprintf(stderr, "error: can't stat %s (%s)\n",
		        path, strerror(errno));
		exit(1);
	}

	return path;
}

static int make_dir(const char *path)
{
	if (mkdir(path, DIR_MODE) && errno != EEXIST) {
		fprintf(stderr, "error: can't create %s (%s)\n", path, strerror(errno));
		return -1;
	}
	return 0;
}

// $DINE_PREFIX, else ~/.dine, with its apps/ and data/; NULL on error
static char *open_prefix(void)
{
	char *prefix = getenv("DINE_PREFIX");
	if (prefix && *prefix) {
		prefix = strdup(prefix);
	} else {
		const char *home = getenv("HOME");
		if (!home) {
			fprintf(stderr, "error: neither DINE_PREFIX nor HOME is set\n");
			return NULL;
		}
		if (asprintf(&prefix, "%s/.dine", home) < 0)
			return NULL;
	}
	char *apps, *data;
	if (asprintf(&apps, "%s/apps", prefix) < 0)
		return NULL;
	if (asprintf(&data, "%s/data", prefix) < 0)
		return NULL;
	int ret = make_dir(prefix) | make_dir(apps) | make_dir(data);
	free(apps);
	free(data);
	return ret ? NULL : prefix;
}

int atl_open_prefix(void)
{
	prefix_dir = open_prefix();
	return prefix_dir ? 0 : -1;
}

int atl_app_prepare(JNIEnv *env, struct atl_app *app, char *const *apks, int napks, const char *package)
{
	for (int i = 0; i < napks; i++) {
		if (access(apks[i], F_OK) < 0) {
			fprintf(stderr, "error: the specified file path (%s) doesn't seem to exist (%s)\n", apks[i], strerror(errno));
			return -1;
		}
	}
	jobjectArray apk_array = NULL;
	if (napks) {
		apk_array = (*env)->NewObjectArray(env, napks, jc_class(env, JC_CLASS_String), NULL);
		for (int i = 0; i < napks; i++)
			(*env)->SetObjectArrayElement(env, apk_array, i, _JSTRING(apks[i]));
	}
	jobject record = jc_ATLInstaller_prepareApp(env, apk_array, package ? _JSTRING(package) : NULL, _INTPTR(app));
	if ((*env)->ExceptionCheck(env)) {
		(*env)->ExceptionDescribe(env);
		(*env)->ExceptionClear(env); // ART's ExceptionDescribe leaves it pending
		return -1;
	}
	atl_app_bind(env, app, record);
	(*env)->DeleteLocalRef(env, record);
	// the data dir and its lib/, which app code expects to exist
	char *lib_dir;
	if (make_dir(app->data_dir) < 0 || asprintf(&lib_dir, "%s/lib", app->data_dir) < 0)
		return -1;
	make_dir(lib_dir);
	free(lib_dir);
	return 0;
}

void atl_prepare(struct atl_paths *paths, bool instrument)
{
	if (atl_open_prefix() < 0)
		exit(1);

	Dl_info libart_so_dl_info;
	// JNI_CreateJavaVM chosen arbitrarily, what matters is that it's a symbol exported by by libart.so
	// TODO: we shouldn't necessarily count on art being installed in the same prefix as we are
	dladdr((void *)JNI_CreateJavaVM, &libart_so_dl_info);
	if (!libart_so_dl_info.dli_fname) {
		fprintf(stderr, "error: couldn't find art install path\n");
		exit(1);
	}
	char *libart_dir = strdup(libart_so_dl_info.dli_fname);
	char *dex_install_dir;
	if (asprintf(&dex_install_dir, "%s/%s", dirname(libart_dir), REL_DEX_INSTALL_PATH) < 0)
		exit(1);
	free(libart_dir);

	// check for jars and apks  in './' (if running from builddir), or in system install path
	paths->api_impl_jar = find_jar_or_die(API_IMPL_JAR_PATH_LOCAL, REL_API_IMPL_JAR_INSTALL_PATH, dex_install_dir);
	paths->framework_res_apk = find_jar_or_die(FRAMEWORK_RES_PATH_LOCAL, REL_FRAMEWORK_RES_INSTALL_PATH, dex_install_dir);
	paths->test_runner_jar = instrument ? find_jar_or_die(TEST_RUNNER_JAR_PATH_LOCAL, REL_TEST_RUNNER_JAR_INSTALL_PATH, dex_install_dir) : NULL;
	if (asprintf(&paths->natives_dir, "%s/%s", dex_install_dir, REL_API_IMPL_NATIVES_INSTALL_PATH) < 0)
		exit(1);
	free(dex_install_dir);
}

JavaVMOption *atl_vm_options(const struct atl_paths *paths, int *count)
{
	JavaVMOption *options = calloc(4, sizeof(*options));
	int n = 0;

	// the app's own lib dir is its class loader's (ATLLoadedApp.load), set once the app is known
	char *natives = getenv("RUN_FROM_BUILDDIR") ? "./" : paths->natives_dir;
	options[n++].optionString = construct_classpath("-Djava.library.path=", (char *[]){natives}, 1);
	// ATLPaths relies on the first element in java.class.path being api-impl.jar
	options[n++].optionString = construct_classpath("-Djava.class.path=", (char *[]){paths->api_impl_jar, paths->framework_res_apk, paths->test_runner_jar}, 3);

	*count = n;
	return options;
}

void atl_vm_options_free(JavaVMOption *options, int count)
{
	for (int i = 0; i < count; i++)
		free((void *)options[i].optionString); // const in ART's jni.h
	free(options);
}

// the VM-wide options of the Linux hosts plus ATL's own
static JNIEnv *create_vm(const struct atl_paths *paths, char *const *extra_jvm_options)
{
	int n_atl;
	JavaVMOption *atl_options = atl_vm_options(paths, &n_atl);
	if (!atl_options)
		exit(1);

	const char *jdwp_port = getenv("JDWP_LISTEN");
	int n_extra = 0;
	for (char *const *option = extra_jvm_options; option && *option; option++)
		n_extra++;
	JavaVMOption *options = calloc(n_atl + 3 + n_extra, sizeof(*options));
	int n = 0;

	for (int i = 0; i < n_atl; i++)
		options[n++] = atl_options[i];
	options[n++].optionString = "-Xcheck:jni";
	char *jdwp_option = NULL;
	if (jdwp_port) {
		if (asprintf(&jdwp_option, JDWP_ARG "%s", jdwp_port) < 0)
			exit(1);
		options[n++].optionString = "-XjdwpProvider:internal";
		options[n++].optionString = jdwp_option;
	}
	for (char *const *option = extra_jvm_options; option && *option; option++)
		options[n++].optionString = *option;

	JavaVMInitArgs args = {
		.version = JNI_VERSION_1_6,
		.nOptions = n,
		.options = options,
		.ignoreUnrecognized = JNI_FALSE,
	};
	JavaVM *vm;
	JNIEnv *env;
	// void *: the JDK declares void **, ART JNIEnv **
	if (JNI_CreateJavaVM(&vm, (void *)&env, &args) < 0) {
		fprintf(stderr, "Unable to Launch JVM\n");
		exit(1);
	}
	fprintf(stderr, "JVM launched successfully\n");

	free(jdwp_option);
	free(options);
	atl_vm_options_free(atl_options, n_atl);
	return env;
}

JNIEnv *atl_vm_start(const struct atl_paths *paths, char *const *extra_jvm_options, const struct atl_window_config *window)
{
	JNIEnv *env = create_vm(paths, extra_jvm_options);
	if (atl_vm_init(env, window) < 0)
		exit(1);
	return env;
}

int atl_vm_init(JNIEnv *env, const struct atl_window_config *window)
{
	atl_screen = *window;

	// DisplayMetrics reads density_dpi once, in <clinit>: set before any other access initializes classes
	jc_set_Display_window_width(env, window->width);
	jc_set_Display_window_height(env, window->height);
	jc_set_Display_density_dpi(env, window->density_dpi);

	/* -- register our JNI library under the appropriate classloader -- */

	/* 'android/view/View' is part of the "hax.dex" package, any other function from that package would serve just as well */
	jobject class_loader = jc_JavaClass_getClassLoader(env, jc_class(env, JC_CLASS_View));
	jc_Runtime_loadLibrary(env, jc_Runtime_getRuntime(env), _JSTRING("translation_layer_main"), class_loader);
	if ((*env)->ExceptionCheck(env)) {
		(*env)->ExceptionDescribe(env);
		return -1;
	}

	(*env)->GetJavaVM(env, &jvm);
	// initialized before any app thread runs: Context's <clinit> installs the keystore provider; Uri's
	// makes a subclass of Uri, so two threads starting one each would wait on each other forever
	(*env)->DeleteLocalRef(env, jc_get_Context_sys_config(env));
	(*env)->DeleteLocalRef(env, jc_get_Uri_EMPTY(env));
	return 0;
}

jobject atl_app_create(JNIEnv *env, struct atl_app *app, struct ui_window *window)
{
	if (atl_app_join(env, app) < 0)
		exit(1);
	app->window = window;
	app->loop = prepare_main_looper(env);
	pthread_mutex_lock(&app->insets_lock); // a host that set none: the screen's
	if (!app->host_width) {
		app->host_width = atl_screen.width;
		app->host_height = atl_screen.height;
	}
	app->insets = app->host_insets;
	app->window_width = app->host_width;
	app->window_height = app->host_height;
	if (!app->night)
		app->night = atl_screen.night;
	// first, and under the lock: a host's set lands before the take-over above or posts, so none is lost
	app->running = true;
	pthread_mutex_unlock(&app->insets_lock);
	atl_task_apply(app);
	atl_night_apply(env, app);

	jobject application = jc_ATLLoadedApp_start(env, app->record, _INTPTR(window));
	exit_on_exception(env);
	return application;
}

jobject atl_activity_create_main(JNIEnv *env, struct atl_app *app, const char *activity_class, const char *uri)
{
	jobject activity = jc_Activity_createMainActivity(env, app->record, _JSTRING(activity_class), _INTPTR(app->window),
	                                                  uri ? _JSTRING(uri) : NULL);
	exit_on_exception(env);
	return activity;
}

void atl_exit(JNIEnv *env, int status)
{
	jc_System_exit(env, status);
}

// the status an ATLInstaller call returned, 1 for one that threw
static int installer_status(JNIEnv *env, int status)
{
	if ((*env)->ExceptionCheck(env)) {
		(*env)->ExceptionDescribe(env);
		(*env)->ExceptionClear(env);
		return 1;
	}
	return status;
}

int atl_install(JNIEnv *env, char *const *apks, int napks, bool allow_fake_signature)
{
	jobjectArray array = (*env)->NewObjectArray(env, napks, jc_class(env, JC_CLASS_String), NULL);
	for (int i = 0; i < napks; i++)
		(*env)->SetObjectArrayElement(env, array, i, _JSTRING(apks[i]));
	return installer_status(env, jc_ATLInstaller_cliInstall(env, array, allow_fake_signature));
}

int atl_uninstall(JNIEnv *env, const char *package)
{
	return installer_status(env, jc_ATLInstaller_cliUninstall(env, _JSTRING(package)));
}

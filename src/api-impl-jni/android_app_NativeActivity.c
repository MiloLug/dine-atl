/*
 * Portions Copyright (C) 2010 The Android Open Source Project, from
 * core/jni/android_app_NativeActivity.cpp at android-17.0.0_r2,
 * Apache License 2.0; see licensing/AOSP.md.
 */
#include <dlfcn.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>

#include <android/asset_manager_jni.h>

#include "jni_calls.h"
#include "native_activity.h"
#include "src/libandroid/native_activity_commands.h"
#include "src/shared/app.h"
#include "src/slots/loop.h"
#include "util.h"

#include "generated_headers/android_app_NativeActivity.h"

// src/libandroid/native_window.h needs GL and X11 headers
ANativeWindow *ANativeWindow_fromSurface(JNIEnv *env, jobject surface);
void ANativeWindow_release(ANativeWindow *window);

// bionic_translation's loader, for libraries built for Android
void *bionic_dlopen(const char *path, int flags);
void *bionic_dlsym(void *handle, const char *symbol);
const char *bionic_dlerror(void);

// ART's libnativebridge, for libraries of another processor
__attribute__((weak)) bool NativeBridgeAvailable(void);
__attribute__((weak)) bool NativeBridgeIsSupported(const char *path);
__attribute__((weak)) void *NativeBridgeLoadLibrary(const char *path, int flags);
__attribute__((weak)) void *NativeBridgeGetTrampoline(void *handle, const char *name, const char *shorty, uint32_t len);
__attribute__((weak)) const char *NativeBridgeGetError(void);

struct native_code {
	ANativeActivity activity; // first: what the app's pointer means
	ANativeActivityCallbacks callbacks;
	char *internal_data_path, *external_data_path, *obb_path;
	jobject asset_manager; // the app's AAssetManager lives as long as this one
	ANativeWindow *window;
	int window_width, window_height;
	struct loop_main *loop;
	unsigned long id;
	struct native_code *next;
};

// the living ones, on the main thread only: work posted for one that is gone finds nothing
static struct native_code *activities;

static _Thread_local char *load_error;

static void set_load_error(const char *error)
{
	free(load_error);
	load_error = strdup(error ?: "unknown error");
}

/* What the app asks for on any thread, done on the main one. */

struct work {
	unsigned long activity;
	enum native_activity_command command;
	int32_t arg1, arg2;
};

static void do_work(void *data)
{
	struct work work = *(struct work *)data;
	free(data);
	struct native_code *code = activities;
	while (code && code->id != work.activity)
		code = code->next;
	if (!code)
		return;
	JNIEnv *env = get_jni_env();
	jobject activity = code->activity.clazz;
	switch (work.command) {
		case FINISH:
			jc_NativeActivity_finish(env, activity);
			break;
		case SET_WINDOW_FORMAT:
			jc_NativeActivity_setWindowFormat(env, activity, work.arg1);
			break;
		case SET_WINDOW_FLAGS:
			jc_NativeActivity_setWindowFlags(env, activity, work.arg1, work.arg2);
			break;
		case SHOW_SOFT_INPUT:
			jc_NativeActivity_showIme(env, activity, work.arg1);
			break;
		case HIDE_SOFT_INPUT:
			jc_NativeActivity_hideIme(env, activity, work.arg1);
			break;
	}
	exit_on_exception(env);
}

void native_activity_post(ANativeActivity *activity, enum native_activity_command command, int32_t arg1, int32_t arg2)
{
	struct native_code *code = (struct native_code *)activity;
	struct work *work = malloc(sizeof(*work));
	*work = (struct work){code->id, command, arg1, arg2};
	if (!loop_main_post(code->loop, do_work, work))
		free(work);
}

static ANativeActivity_createFunc *load(const char *path, const char *function)
{
	void *create;
	if (NativeBridgeAvailable && NativeBridgeAvailable() && NativeBridgeIsSupported(path)) {
		void *handle = NativeBridgeLoadLibrary(path, RTLD_NOW);
		create = handle ? NativeBridgeGetTrampoline(handle, function, NULL, 0) : NULL;
		if (!create)
			set_load_error(NativeBridgeGetError());
	} else {
		void *handle = bionic_dlopen(path, RTLD_NOW);
		create = handle ? bionic_dlsym(handle, function) : NULL;
		if (!create)
			set_load_error(bionic_dlerror());
	}
	return (ANativeActivity_createFunc *)create;
}

// as Android, "" for a directory that there is none of
static char *path_of(JNIEnv *env, jstring path)
{
	char *utf8 = jstring_to_utf8(env, path);
	if (!utf8 && (*env)->ExceptionCheck(env))
		return NULL;
	return utf8 ?: strdup("");
}

JNIEXPORT jlong JNICALL Java_android_app_NativeActivity_loadNativeCode(JNIEnv *env, jobject this, jstring path, jstring function, jstring internal_data_path, jstring obb_path, jstring external_data_path, jint sdk_version, jobject asset_manager, jbyteArray saved_state)
{
	static unsigned long last_id;
	char *path_utf8 = jstring_to_utf8(env, path);
	char *function_utf8 = jstring_to_utf8(env, function);
	if ((*env)->ExceptionCheck(env)) {
		free(path_utf8);
		free(function_utf8);
		return 0;
	}
	ANativeActivity_createFunc *create = load(path_utf8, function_utf8);
	free(path_utf8);
	free(function_utf8);
	if (!create)
		return 0;

	jbyte *state = saved_state ? (*env)->GetByteArrayElements(env, saved_state, NULL) : NULL;
	if (saved_state && !state)
		return 0;
	char *internal = path_of(env, internal_data_path);
	char *external = path_of(env, external_data_path);
	char *obb = path_of(env, obb_path);
	if ((*env)->ExceptionCheck(env)) {
		if (state)
			(*env)->ReleaseByteArrayElements(env, saved_state, state, JNI_ABORT);
		free(internal);
		free(external);
		free(obb);
		return 0;
	}
	struct native_code *code = calloc(1, sizeof(*code));
	code->internal_data_path = internal;
	code->external_data_path = external;
	code->obb_path = obb;
	code->asset_manager = _REF(asset_manager);
	code->loop = atl_app_current()->loop;
	code->id = ++last_id;
	code->next = activities;
	activities = code;
	code->activity = (ANativeActivity){
		.callbacks = &code->callbacks,
		.vm = jvm,
		.env = env,
		.clazz = _REF(this),
		.internalDataPath = code->internal_data_path,
		.externalDataPath = code->external_data_path,
		.sdkVersion = sdk_version,
		.assetManager = AAssetManager_fromJava(env, asset_manager),
		.obbPath = code->obb_path,
	};

	create(&code->activity, state, saved_state ? (*env)->GetArrayLength(env, saved_state) : 0);
	if (state)
		(*env)->ReleaseByteArrayElements(env, saved_state, state, 0);
	return _INTPTR(code);
}

JNIEXPORT jstring JNICALL Java_android_app_NativeActivity_getDlError(JNIEnv *env, jobject this)
{
	return utf8_to_jstring(env, load_error);
}

static void window_destroyed(struct native_code *code)
{
	if (!code->window)
		return;
	if (code->callbacks.onNativeWindowDestroyed)
		code->callbacks.onNativeWindowDestroyed(&code->activity, code->window);
	ANativeWindow_release(code->window);
	code->window = NULL;
}

// the library stays loaded, as on Android
JNIEXPORT void JNICALL Java_android_app_NativeActivity_unloadNativeCode(JNIEnv *env, jobject this, jlong handle)
{
	struct native_code *code = _PTR(handle);
	if (!code)
		return;
	if (code->callbacks.onDestroy)
		code->callbacks.onDestroy(&code->activity);
	struct native_code **link = &activities;
	while (*link != code)
		link = &(*link)->next;
	*link = code->next;
	if (code->window)
		ANativeWindow_release(code->window);
	_UNREF(code->activity.clazz);
	_UNREF(code->asset_manager);
	free(code->internal_data_path);
	free(code->external_data_path);
	free(code->obb_path);
	free(code);
}

// a handle is 0 when onCreate failed; then, or without the callback, the app hears nothing
#define CALL(handle, callback, ...) do { \
		struct native_code *code = _PTR(handle); \
		if (code && code->callbacks.callback) \
			code->callbacks.callback(&code->activity __VA_OPT__(,) __VA_ARGS__); \
	} while (0)

JNIEXPORT void JNICALL Java_android_app_NativeActivity_onStartNative(JNIEnv *env, jobject this, jlong handle)
{
	CALL(handle, onStart);
}

JNIEXPORT void JNICALL Java_android_app_NativeActivity_onResumeNative(JNIEnv *env, jobject this, jlong handle)
{
	CALL(handle, onResume);
}

JNIEXPORT jbyteArray JNICALL Java_android_app_NativeActivity_onSaveInstanceStateNative(JNIEnv *env, jobject this, jlong handle)
{
	struct native_code *code = _PTR(handle);
	if (!code || !code->callbacks.onSaveInstanceState)
		return NULL;
	size_t size = 0;
	void *state = code->callbacks.onSaveInstanceState(&code->activity, &size);
	jbyteArray array = size ? (*env)->NewByteArray(env, size) : NULL;
	if (array)
		(*env)->SetByteArrayRegion(env, array, 0, size, state);
	free(state);
	return array;
}

JNIEXPORT void JNICALL Java_android_app_NativeActivity_onPauseNative(JNIEnv *env, jobject this, jlong handle)
{
	CALL(handle, onPause);
}

JNIEXPORT void JNICALL Java_android_app_NativeActivity_onStopNative(JNIEnv *env, jobject this, jlong handle)
{
	CALL(handle, onStop);
}

JNIEXPORT void JNICALL Java_android_app_NativeActivity_onConfigurationChangedNative(JNIEnv *env, jobject this, jlong handle)
{
	CALL(handle, onConfigurationChanged);
}

JNIEXPORT void JNICALL Java_android_app_NativeActivity_onLowMemoryNative(JNIEnv *env, jobject this, jlong handle)
{
	CALL(handle, onLowMemory);
}

JNIEXPORT void JNICALL Java_android_app_NativeActivity_onWindowFocusChangedNative(JNIEnv *env, jobject this, jlong handle, jboolean focused)
{
	CALL(handle, onWindowFocusChanged, focused);
}

JNIEXPORT void JNICALL Java_android_app_NativeActivity_onSurfaceCreatedNative(JNIEnv *env, jobject this, jlong handle, jobject surface)
{
	struct native_code *code = _PTR(handle);
	if (!code)
		return;
	code->window = ANativeWindow_fromSurface(env, surface);
	code->window_width = code->window_height = 0;
	if (code->window)
		CALL(handle, onNativeWindowCreated, code->window);
}

/* The first size is the one the window was made with. A new surface always comes with
 * onSurfaceDestroyedNative, so what changes here is the size. */
JNIEXPORT void JNICALL Java_android_app_NativeActivity_onSurfaceChangedNative(JNIEnv *env, jobject this, jlong handle, jobject surface, jint format, jint width, jint height)
{
	struct native_code *code = _PTR(handle);
	if (!code || !code->window)
		return;
	bool resized = code->window_width && (code->window_width != width || code->window_height != height);
	code->window_width = width;
	code->window_height = height;
	if (resized)
		CALL(handle, onNativeWindowResized, code->window);
}

JNIEXPORT void JNICALL Java_android_app_NativeActivity_onSurfaceRedrawNeededNative(JNIEnv *env, jobject this, jlong handle, jobject surface)
{
	struct native_code *code = _PTR(handle);
	if (code && code->window)
		CALL(handle, onNativeWindowRedrawNeeded, code->window);
}

JNIEXPORT void JNICALL Java_android_app_NativeActivity_onSurfaceDestroyedNative(JNIEnv *env, jobject this, jlong handle)
{
	if (handle)
		window_destroyed(_PTR(handle));
}

JNIEXPORT void JNICALL Java_android_app_NativeActivity_onInputQueueCreatedNative(JNIEnv *env, jobject this, jlong handle, jlong queue)
{
	CALL(handle, onInputQueueCreated, _PTR(queue));
}

JNIEXPORT void JNICALL Java_android_app_NativeActivity_onInputQueueDestroyedNative(JNIEnv *env, jobject this, jlong handle, jlong queue)
{
	CALL(handle, onInputQueueDestroyed, _PTR(queue));
}

JNIEXPORT void JNICALL Java_android_app_NativeActivity_onContentRectChangedNative(JNIEnv *env, jobject this, jlong handle, jint x, jint y, jint width, jint height)
{
	CALL(handle, onContentRectChanged, &(ARect){x, y, x + width, y + height});
}

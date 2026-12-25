/*
 * Portions Copyright (C) 2012 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0 (licensing/LICENSE-APACHE-2.0.txt).
 *
 * The natives of EGL14, from core/jni/android_opengl_EGL14.cpp at android-17.0.0_r2.
 */
#include <stdbool.h>
#include <stdlib.h>

#include "../../libandroid/egl.h"
#include "../../libandroid/native_window.h"
#include "../defines.h"
#include "../gl_data.h"
#include "../util.h"
#include "jni_calls.h"

#include "../generated_headers/android_opengl_EGL14.h"

// false, an exception pending, for a null object
static bool get_handle(JNIEnv *env, jobject object, void *handle)
{
	if (!object) {
		gl_throw_illegal_argument(env, "Object is set to null.");
		return false;
	}
	*(void **)handle = _PTR(jc_EGLObjectHandle_getNativeHandle(env, object));
	return true;
}

// A failed call gives the very objects apps compare with.

static jobject new_display(JNIEnv *env, EGLDisplay display)
{
	return display ? jc_EGLDisplay_new(env, _INTPTR(display)) : jc_get_EGL14_EGL_NO_DISPLAY(env);
}

static jobject new_context(JNIEnv *env, EGLContext context)
{
	return context ? jc_EGLContext_new(env, _INTPTR(context)) : jc_get_EGL14_EGL_NO_CONTEXT(env);
}

static jobject new_surface(JNIEnv *env, EGLSurface surface)
{
	return surface ? jc_EGLSurface_new(env, _INTPTR(surface)) : jc_get_EGL14_EGL_NO_SURFACE(env);
}

// for free(); an empty list for NULL, and NULL with an exception pending
static EGLint *copy_attrib_list(JNIEnv *env, jintArray attrib_list, jint offset)
{
	if (!attrib_list) {
		EGLint *empty = malloc(sizeof(*empty));
		*empty = EGL_NONE;
		return empty;
	}
	if (!gl_check_array(env, attrib_list, offset, 0, "attrib_list"))
		return NULL;
	jsize length = (*env)->GetArrayLength(env, attrib_list) - offset;
	EGLint *copy = malloc((length + 1) * sizeof(*copy));
	(*env)->GetIntArrayRegion(env, attrib_list, offset, length, copy);
	for (jsize i = 0; i < length; i++)
		if (copy[i] == EGL_NONE)
			return copy;
	free(copy);
	gl_throw_illegal_argument(env, "attrib_list must contain EGL_NONE!");
	return NULL;
}

static bool check_configs(JNIEnv *env, jobjectArray configs, jint configs_offset, jint config_size, jintArray num_config, jint num_config_offset)
{
	if (configs && config_size < 0) {
		gl_throw_illegal_argument(env, "config_size < 0");
		return false;
	}
	return (!configs || gl_check_array(env, configs, configs_offset, config_size, "configs")) &&
	       gl_check_array(env, num_config, num_config_offset, 1, "num_config");
}

static void put_configs(JNIEnv *env, jobjectArray configs, jint offset, const EGLConfig *natives, EGLint count)
{
	for (EGLint i = 0; i < count; i++) {
		jobject config = jc_EGLConfig_new(env, _INTPTR(natives[i]));
		if (!config)
			return;
		(*env)->SetObjectArrayElement(env, configs, offset + i, config);
		(*env)->DeleteLocalRef(env, config);
	}
}

/* Copyright (C) 2012 The Android Open Source Project */

JNIEXPORT jint JNICALL Java_android_opengl_EGL14_eglGetError(JNIEnv *env, jclass class)
{
	return bionic_eglGetError();
}

JNIEXPORT jobject JNICALL Java_android_opengl_EGL14_eglGetDisplay__J(JNIEnv *env, jclass class, jlong display_id)
{
	return new_display(env, bionic_eglGetDisplay((EGLNativeDisplayType)_PTR(display_id)));
}

JNIEXPORT jobject JNICALL Java_android_opengl_EGL14_eglGetDisplay__I(JNIEnv *env, jclass class, jint display_id)
{
	if (display_id != 0) {
		gl_unsupported(env, "eglGetDisplay");
		return NULL;
	}
	return new_display(env, bionic_eglGetDisplay(EGL_DEFAULT_DISPLAY));
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglInitialize(JNIEnv *env, jclass class, jobject dpy, jintArray major_ref, jint majorOffset, jintArray minor_ref, jint minorOffset)
{
	EGLDisplay display;
	if (!get_handle(env, dpy, &display))
		return JNI_FALSE;
	if ((major_ref && !gl_check_array(env, major_ref, majorOffset, 1, "major")) || (minor_ref && !gl_check_array(env, minor_ref, minorOffset, 1, "minor")))
		return JNI_FALSE;
	EGLint major, minor;
	if (!eglInitialize(display, &major, &minor))
		return JNI_FALSE;
	if (major_ref)
		(*env)->SetIntArrayRegion(env, major_ref, majorOffset, 1, &major);
	if (minor_ref)
		(*env)->SetIntArrayRegion(env, minor_ref, minorOffset, 1, &minor);
	return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglTerminate(JNIEnv *env, jclass class, jobject dpy)
{
	EGLDisplay display;
	return get_handle(env, dpy, &display) && bionic_eglTerminate(display);
}

JNIEXPORT jstring JNICALL Java_android_opengl_EGL14_eglQueryString(JNIEnv *env, jclass class, jobject dpy, jint name)
{
	EGLDisplay display;
	return get_handle(env, dpy, &display) ? utf8_to_jstring(env, eglQueryString(display, name)) : NULL;
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglGetConfigs(JNIEnv *env, jclass class, jobject dpy, jobjectArray configs_ref, jint configsOffset, jint config_size, jintArray num_config_ref, jint num_configOffset)
{
	EGLDisplay display;
	if (!get_handle(env, dpy, &display) || !check_configs(env, configs_ref, configsOffset, config_size, num_config_ref, num_configOffset))
		return JNI_FALSE;
	EGLConfig *natives = configs_ref ? calloc(config_size + 1, sizeof(*natives)) : NULL;
	EGLint count = 0;
	EGLBoolean result = eglGetConfigs(display, natives, configs_ref ? config_size : 0, &count);
	(*env)->SetIntArrayRegion(env, num_config_ref, num_configOffset, 1, &count);
	if (result && configs_ref)
		put_configs(env, configs_ref, configsOffset, natives, count);
	free(natives);
	return result;
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglChooseConfig(JNIEnv *env, jclass class, jobject dpy, jintArray attrib_list_ref, jint attrib_listOffset, jobjectArray configs_ref, jint configsOffset, jint config_size, jintArray num_config_ref, jint num_configOffset)
{
	EGLDisplay display;
	if (!get_handle(env, dpy, &display) || !check_configs(env, configs_ref, configsOffset, config_size, num_config_ref, num_configOffset))
		return JNI_FALSE;
	EGLint *attribs = copy_attrib_list(env, attrib_list_ref, attrib_listOffset);
	if (!attribs)
		return JNI_FALSE;
	EGLConfig *natives = configs_ref ? calloc(config_size + 1, sizeof(*natives)) : NULL;
	EGLint count = 0;
	EGLBoolean result = bionic_eglChooseConfig(display, attribs, natives, configs_ref ? config_size : 0, &count);
	free(attribs);
	(*env)->SetIntArrayRegion(env, num_config_ref, num_configOffset, 1, &count);
	if (result && configs_ref)
		put_configs(env, configs_ref, configsOffset, natives, count);
	free(natives);
	return result;
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglGetConfigAttrib(JNIEnv *env, jclass class, jobject dpy, jobject config, jint attribute, jintArray value_ref, jint offset)
{
	EGLDisplay display;
	EGLConfig native_config;
	if (!get_handle(env, dpy, &display) || !get_handle(env, config, &native_config) || !gl_check_array(env, value_ref, offset, 1, "value"))
		return JNI_FALSE;
	EGLint value;
	if (!eglGetConfigAttrib(display, native_config, attribute, &value))
		return JNI_FALSE;
	(*env)->SetIntArrayRegion(env, value_ref, offset, 1, &value);
	return JNI_TRUE;
}

JNIEXPORT jobject JNICALL Java_android_opengl_EGL14__1eglCreateWindowSurface(JNIEnv *env, jclass class, jobject dpy, jobject config, jobject win, jintArray attrib_list_ref, jint offset)
{
	EGLDisplay display;
	EGLConfig native_config;
	if (!get_handle(env, dpy, &display) || !get_handle(env, config, &native_config))
		return NULL;
	EGLint *attribs = copy_attrib_list(env, attrib_list_ref, offset);
	if (!attribs)
		return NULL;
	struct ANativeWindow *window = ANativeWindow_fromSurface(env, win);
	if (!window) {
		free(attribs);
		if (!(*env)->ExceptionCheck(env))
			gl_throw_illegal_argument(env, "Make sure the SurfaceView or associated SurfaceHolder has a valid Surface");
		return NULL;
	}
	EGLSurface surface = bionic_eglCreateWindowSurface(display, native_config, window, attribs);
	free(attribs);
	ANativeWindow_release(window);
	return new_surface(env, surface);
}

JNIEXPORT jobject JNICALL Java_android_opengl_EGL14__1eglCreateWindowSurfaceTexture(JNIEnv *env, jclass class, jobject dpy, jobject config, jobject win, jintArray attrib_list_ref, jint offset)
{
	gl_unsupported(env, "eglCreateWindowSurface with a SurfaceTexture"); // ATL-305
	return NULL;
}

JNIEXPORT jobject JNICALL Java_android_opengl_EGL14_eglCreatePbufferSurface(JNIEnv *env, jclass class, jobject dpy, jobject config, jintArray attrib_list_ref, jint offset)
{
	EGLDisplay display;
	EGLConfig native_config;
	if (!get_handle(env, dpy, &display) || !get_handle(env, config, &native_config))
		return NULL;
	EGLint *attribs = copy_attrib_list(env, attrib_list_ref, offset);
	if (!attribs)
		return NULL;
	EGLSurface surface = bionic_eglCreatePbufferSurface(display, native_config, attribs);
	free(attribs);
	return new_surface(env, surface);
}

JNIEXPORT jobject JNICALL Java_android_opengl_EGL14_eglCreatePixmapSurface(JNIEnv *env, jclass class, jobject dpy, jobject config, jint pixmap, jintArray attrib_list_ref, jint offset)
{
	gl_unsupported(env, "eglCreatePixmapSurface");
	return NULL;
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglDestroySurface(JNIEnv *env, jclass class, jobject dpy, jobject surface)
{
	EGLDisplay display;
	EGLSurface native_surface;
	return get_handle(env, dpy, &display) && get_handle(env, surface, &native_surface) && bionic_eglDestroySurface(display, native_surface);
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglQuerySurface(JNIEnv *env, jclass class, jobject dpy, jobject surface, jint attribute, jintArray value_ref, jint offset)
{
	EGLDisplay display;
	EGLSurface native_surface;
	if (!get_handle(env, dpy, &display) || !get_handle(env, surface, &native_surface) || !gl_check_array(env, value_ref, offset, 1, "value"))
		return JNI_FALSE;
	EGLint value;
	if (!eglQuerySurface(display, native_surface, attribute, &value))
		return JNI_FALSE;
	(*env)->SetIntArrayRegion(env, value_ref, offset, 1, &value);
	return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglBindAPI(JNIEnv *env, jclass class, jint api)
{
	return eglBindAPI(api);
}

JNIEXPORT jint JNICALL Java_android_opengl_EGL14_eglQueryAPI(JNIEnv *env, jclass class)
{
	return eglQueryAPI();
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglWaitClient(JNIEnv *env, jclass class)
{
	return eglWaitClient();
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglReleaseThread(JNIEnv *env, jclass class)
{
	return bionic_eglReleaseThread();
}

JNIEXPORT jobject JNICALL Java_android_opengl_EGL14_eglCreatePbufferFromClientBuffer__Landroid_opengl_EGLDisplay_2IILandroid_opengl_EGLConfig_2_3II(JNIEnv *env, jclass class, jobject dpy, jint buftype, jint buffer, jobject config, jintArray attrib_list_ref, jint offset)
{
	gl_unsupported(env, "eglCreatePbufferFromClientBuffer"); // an int can't hold the pointer
	return NULL;
}

JNIEXPORT jobject JNICALL Java_android_opengl_EGL14_eglCreatePbufferFromClientBuffer__Landroid_opengl_EGLDisplay_2IJLandroid_opengl_EGLConfig_2_3II(JNIEnv *env, jclass class, jobject dpy, jint buftype, jlong buffer, jobject config, jintArray attrib_list_ref, jint offset)
{
	EGLDisplay display;
	EGLConfig native_config;
	if (!get_handle(env, dpy, &display) || !get_handle(env, config, &native_config))
		return NULL;
	EGLint *attribs = copy_attrib_list(env, attrib_list_ref, offset);
	if (!attribs)
		return NULL;
	EGLSurface surface = eglCreatePbufferFromClientBuffer(display, buftype, _PTR(buffer), native_config, attribs);
	free(attribs);
	return new_surface(env, surface);
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglSurfaceAttrib(JNIEnv *env, jclass class, jobject dpy, jobject surface, jint attribute, jint value)
{
	EGLDisplay display;
	EGLSurface native_surface;
	return get_handle(env, dpy, &display) && get_handle(env, surface, &native_surface) && eglSurfaceAttrib(display, native_surface, attribute, value);
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglBindTexImage(JNIEnv *env, jclass class, jobject dpy, jobject surface, jint buffer)
{
	EGLDisplay display;
	EGLSurface native_surface;
	return get_handle(env, dpy, &display) && get_handle(env, surface, &native_surface) && eglBindTexImage(display, native_surface, buffer);
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglReleaseTexImage(JNIEnv *env, jclass class, jobject dpy, jobject surface, jint buffer)
{
	EGLDisplay display;
	EGLSurface native_surface;
	return get_handle(env, dpy, &display) && get_handle(env, surface, &native_surface) && eglReleaseTexImage(display, native_surface, buffer);
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglSwapInterval(JNIEnv *env, jclass class, jobject dpy, jint interval)
{
	EGLDisplay display;
	return get_handle(env, dpy, &display) && bionic_eglSwapInterval(display, interval);
}

JNIEXPORT jobject JNICALL Java_android_opengl_EGL14_eglCreateContext(JNIEnv *env, jclass class, jobject dpy, jobject config, jobject share_context, jintArray attrib_list_ref, jint offset)
{
	EGLDisplay display;
	EGLConfig native_config;
	EGLContext native_share_context;
	if (!get_handle(env, dpy, &display) || !get_handle(env, config, &native_config) || !get_handle(env, share_context, &native_share_context))
		return NULL;
	EGLint *attribs = copy_attrib_list(env, attrib_list_ref, offset);
	if (!attribs)
		return NULL;
	EGLContext context = bionic_eglCreateContext(display, native_config, native_share_context, attribs);
	free(attribs);
	return new_context(env, context);
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglDestroyContext(JNIEnv *env, jclass class, jobject dpy, jobject ctx)
{
	EGLDisplay display;
	EGLContext context;
	return get_handle(env, dpy, &display) && get_handle(env, ctx, &context) && eglDestroyContext(display, context);
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglMakeCurrent(JNIEnv *env, jclass class, jobject dpy, jobject draw, jobject read, jobject ctx)
{
	EGLDisplay display;
	EGLSurface native_draw, native_read;
	EGLContext context;
	return get_handle(env, dpy, &display) && get_handle(env, draw, &native_draw) && get_handle(env, read, &native_read) && get_handle(env, ctx, &context) &&
	       bionic_eglMakeCurrent(display, native_draw, native_read, context);
}

JNIEXPORT jobject JNICALL Java_android_opengl_EGL14_eglGetCurrentContext(JNIEnv *env, jclass class)
{
	return new_context(env, eglGetCurrentContext());
}

JNIEXPORT jobject JNICALL Java_android_opengl_EGL14_eglGetCurrentSurface(JNIEnv *env, jclass class, jint readdraw)
{
	return new_surface(env, eglGetCurrentSurface(readdraw));
}

JNIEXPORT jobject JNICALL Java_android_opengl_EGL14_eglGetCurrentDisplay(JNIEnv *env, jclass class)
{
	return new_display(env, eglGetCurrentDisplay());
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglQueryContext(JNIEnv *env, jclass class, jobject dpy, jobject ctx, jint attribute, jintArray value_ref, jint offset)
{
	EGLDisplay display;
	EGLContext context;
	if (!get_handle(env, dpy, &display) || !get_handle(env, ctx, &context) || !gl_check_array(env, value_ref, offset, 1, "value"))
		return JNI_FALSE;
	EGLint value;
	if (!eglQueryContext(display, context, attribute, &value))
		return JNI_FALSE;
	(*env)->SetIntArrayRegion(env, value_ref, offset, 1, &value);
	return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglWaitGL(JNIEnv *env, jclass class)
{
	return eglWaitGL();
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglWaitNative(JNIEnv *env, jclass class, jint engine)
{
	return eglWaitNative(engine);
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglSwapBuffers(JNIEnv *env, jclass class, jobject dpy, jobject surface)
{
	EGLDisplay display;
	EGLSurface native_surface;
	return get_handle(env, dpy, &display) && get_handle(env, surface, &native_surface) && bionic_eglSwapBuffers(display, native_surface);
}

JNIEXPORT jboolean JNICALL Java_android_opengl_EGL14_eglCopyBuffers(JNIEnv *env, jclass class, jobject dpy, jobject surface, jint target)
{
	gl_unsupported(env, "eglCopyBuffers");
	return JNI_FALSE;
}

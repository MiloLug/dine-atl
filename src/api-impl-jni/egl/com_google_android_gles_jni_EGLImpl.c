/*
 * Portions Copyright (C) 2006 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0 (licensing/LICENSE-APACHE-2.0.txt).
 *
 * The natives of EGLImpl, from core/jni/com_google_android_gles_jni_EGLImpl.cpp at android-17.0.0_r2.
 */
#include <stdbool.h>
#include <stdlib.h>

#include "../../libandroid/egl.h"
#include "../../libandroid/native_window.h"
#include "../defines.h"
#include "../gl_data.h"
#include "../util.h"
#include "jni_calls.h"

#include "../generated_headers/com_google_android_gles_jni_EGLImpl.h"

static EGLDisplay get_display(JNIEnv *env, jobject display)
{
	return _PTR(jc_get_EGLDisplayImpl_mEGLDisplay(env, display));
}

static EGLSurface get_surface(JNIEnv *env, jobject surface)
{
	return _PTR(jc_get_EGLSurfaceImpl_mEGLSurface(env, surface));
}

static EGLContext get_context(JNIEnv *env, jobject context)
{
	return _PTR(jc_get_EGLContextImpl_mEGLContext(env, context));
}

static EGLConfig get_config(JNIEnv *env, jobject config)
{
	return _PTR(jc_get_EGLConfigImpl_mEGLConfig(env, config));
}

static bool check(JNIEnv *env, bool valid)
{
	if (!valid)
		gl_throw_illegal_argument(env, NULL);
	return valid;
}

static bool has_room(JNIEnv *env, jarray array, jsize count)
{
	return array && (*env)->GetArrayLength(env, array) >= count;
}

static bool valid_attrib_list(JNIEnv *env, jintArray attrib_list)
{
	if (!attrib_list)
		return true;
	jsize length = (*env)->GetArrayLength(env, attrib_list);
	jint last = 0;
	if (length > 0)
		(*env)->GetIntArrayRegion(env, attrib_list, length - 1, 1, &last);
	return last == EGL_NONE;
}

// for free(); an empty list for NULL
static EGLint *copy_attrib_list(JNIEnv *env, jintArray attrib_list)
{
	jsize length = attrib_list ? (*env)->GetArrayLength(env, attrib_list) : 0;
	EGLint *copy = malloc((length + 1) * sizeof(*copy));
	if (length)
		(*env)->GetIntArrayRegion(env, attrib_list, 0, length, copy);
	copy[length] = EGL_NONE;
	return copy;
}

static bool valid_configs(JNIEnv *env, jobjectArray configs, jint config_size, jintArray num_config)
{
	return (!configs || (config_size >= 0 && has_room(env, configs, config_size))) && (!num_config || has_room(env, num_config, 1));
}

static void put_configs(JNIEnv *env, jobjectArray configs, const EGLConfig *natives, EGLint count)
{
	for (EGLint i = 0; i < count; i++) {
		jobject config = jc_EGLConfigImpl_new(env, _INTPTR(natives[i]));
		if (!config)
			return;
		(*env)->SetObjectArrayElement(env, configs, i, config);
		(*env)->DeleteLocalRef(env, config);
	}
}

/* Copyright (C) 2006 The Android Open Source Project */

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_EGLImpl_eglInitialize(JNIEnv *env, jobject this, jobject display, jintArray major_minor)
{
	if (!check(env, display && (!major_minor || has_room(env, major_minor, 2))))
		return JNI_FALSE;
	if (!eglInitialize(get_display(env, display), NULL, NULL))
		return JNI_FALSE;
	if (major_minor)
		(*env)->SetIntArrayRegion(env, major_minor, 0, 2, (jint[]){1, 0}); // EGL10 offers no more
	return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_EGLImpl_eglQueryContext(JNIEnv *env, jobject this, jobject display, jobject context, jint attribute, jintArray value)
{
	if (!check(env, display && context && has_room(env, value, 1)))
		return JNI_FALSE;
	EGLint result;
	if (!eglQueryContext(get_display(env, display), get_context(env, context), attribute, &result))
		return JNI_FALSE;
	(*env)->SetIntArrayRegion(env, value, 0, 1, &result);
	return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_EGLImpl_eglQuerySurface(JNIEnv *env, jobject this, jobject display, jobject surface, jint attribute, jintArray value)
{
	if (!check(env, display && surface && has_room(env, value, 1)))
		return JNI_FALSE;
	EGLint result;
	if (!eglQuerySurface(get_display(env, display), get_surface(env, surface), attribute, &result))
		return JNI_FALSE;
	(*env)->SetIntArrayRegion(env, value, 0, 1, &result);
	return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_EGLImpl_eglReleaseThread(JNIEnv *env, jobject this)
{
	return bionic_eglReleaseThread();
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_EGLImpl_eglChooseConfig(JNIEnv *env, jobject this, jobject display, jintArray attrib_list, jobjectArray configs, jint config_size, jintArray num_config)
{
	if (!check(env, display && valid_attrib_list(env, attrib_list) && valid_configs(env, configs, config_size, num_config)))
		return JNI_FALSE;
	EGLConfig *natives = configs ? calloc(config_size + 1, sizeof(*natives)) : NULL;
	EGLint *attribs = copy_attrib_list(env, attrib_list);
	EGLint count = 0;
	EGLBoolean result = bionic_eglChooseConfig(get_display(env, display), attribs, natives, configs ? config_size : 0, &count);
	free(attribs);
	if (num_config)
		(*env)->SetIntArrayRegion(env, num_config, 0, 1, &count);
	if (result && configs)
		put_configs(env, configs, natives, count);
	free(natives);
	return result;
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_EGLImpl_eglGetConfigs(JNIEnv *env, jobject this, jobject display, jobjectArray configs, jint config_size, jintArray num_config)
{
	if (!check(env, display && valid_configs(env, configs, config_size, num_config)))
		return JNI_FALSE;
	EGLConfig *natives = configs ? calloc(config_size + 1, sizeof(*natives)) : NULL;
	EGLint count = 0;
	EGLBoolean result = eglGetConfigs(get_display(env, display), natives, configs ? config_size : 0, &count);
	if (num_config)
		(*env)->SetIntArrayRegion(env, num_config, 0, 1, &count);
	if (result && configs)
		put_configs(env, configs, natives, count);
	free(natives);
	return result;
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_EGLImpl_eglGetConfigAttrib(JNIEnv *env, jobject this, jobject display, jobject config, jint attribute, jintArray value)
{
	if (!check(env, display && config && has_room(env, value, 1)))
		return JNI_FALSE;
	EGLint result;
	if (!eglGetConfigAttrib(get_display(env, display), get_config(env, config), attribute, &result))
		return JNI_FALSE;
	(*env)->SetIntArrayRegion(env, value, 0, 1, &result);
	return JNI_TRUE;
}

JNIEXPORT jlong JNICALL Java_com_google_android_gles_1jni_EGLImpl__1eglCreateContext(JNIEnv *env, jobject this, jobject display, jobject config, jobject share_context, jintArray attrib_list)
{
	if (!check(env, display && config && share_context && valid_attrib_list(env, attrib_list)))
		return 0;
	EGLint *attribs = copy_attrib_list(env, attrib_list);
	EGLContext context = bionic_eglCreateContext(get_display(env, display), get_config(env, config), get_context(env, share_context), attribs);
	free(attribs);
	return _INTPTR(context);
}

JNIEXPORT jlong JNICALL Java_com_google_android_gles_1jni_EGLImpl__1eglCreatePbufferSurface(JNIEnv *env, jobject this, jobject display, jobject config, jintArray attrib_list)
{
	if (!check(env, display && config && valid_attrib_list(env, attrib_list)))
		return 0;
	EGLint *attribs = copy_attrib_list(env, attrib_list);
	EGLSurface surface = bionic_eglCreatePbufferSurface(get_display(env, display), get_config(env, config), attribs);
	free(attribs);
	return _INTPTR(surface);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_EGLImpl__1eglCreatePixmapSurface(JNIEnv *env, jobject this, jobject surface, jobject display, jobject config, jobject native_pixmap, jintArray attrib_list)
{
	gl_unsupported(env, "eglCreatePixmapSurface");
}

JNIEXPORT jlong JNICALL Java_com_google_android_gles_1jni_EGLImpl__1eglCreateWindowSurface(JNIEnv *env, jobject this, jobject display, jobject config, jobject native_window, jintArray attrib_list)
{
	if (!check(env, display && config && valid_attrib_list(env, attrib_list)))
		return 0;
	struct ANativeWindow *window = ANativeWindow_fromSurface(env, native_window);
	if (!window) {
		if (!(*env)->ExceptionCheck(env))
			gl_throw_illegal_argument(env, "Make sure the SurfaceView or associated SurfaceHolder has a valid Surface");
		return 0;
	}
	EGLint *attribs = copy_attrib_list(env, attrib_list);
	EGLSurface surface = bionic_eglCreateWindowSurface(get_display(env, display), get_config(env, config), window, attribs);
	free(attribs);
	ANativeWindow_release(window);
	return _INTPTR(surface);
}

JNIEXPORT jlong JNICALL Java_com_google_android_gles_1jni_EGLImpl__1eglCreateWindowSurfaceTexture(JNIEnv *env, jobject this, jobject display, jobject config, jobject native_window, jintArray attrib_list)
{
	gl_unsupported(env, "eglCreateWindowSurface with a SurfaceTexture"); // ATL-305
	return 0;
}

JNIEXPORT jint JNICALL Java_com_google_android_gles_1jni_EGLImpl_eglGetError(JNIEnv *env, jobject this)
{
	return bionic_eglGetError();
}

JNIEXPORT jlong JNICALL Java_com_google_android_gles_1jni_EGLImpl__1eglGetDisplay(JNIEnv *env, jobject this, jobject native_display)
{
	return _INTPTR(bionic_eglGetDisplay(EGL_DEFAULT_DISPLAY));
}

JNIEXPORT jlong JNICALL Java_com_google_android_gles_1jni_EGLImpl__1eglGetCurrentContext(JNIEnv *env, jobject this)
{
	return _INTPTR(eglGetCurrentContext());
}

JNIEXPORT jlong JNICALL Java_com_google_android_gles_1jni_EGLImpl__1eglGetCurrentDisplay(JNIEnv *env, jobject this)
{
	return _INTPTR(eglGetCurrentDisplay());
}

JNIEXPORT jlong JNICALL Java_com_google_android_gles_1jni_EGLImpl__1eglGetCurrentSurface(JNIEnv *env, jobject this, jint readdraw)
{
	if (!check(env, readdraw == EGL_READ || readdraw == EGL_DRAW))
		return 0;
	return _INTPTR(eglGetCurrentSurface(readdraw));
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_EGLImpl_eglDestroyContext(JNIEnv *env, jobject this, jobject display, jobject context)
{
	if (!check(env, display && context))
		return JNI_FALSE;
	return eglDestroyContext(get_display(env, display), get_context(env, context));
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_EGLImpl_eglDestroySurface(JNIEnv *env, jobject this, jobject display, jobject surface)
{
	if (!check(env, display && surface))
		return JNI_FALSE;
	return bionic_eglDestroySurface(get_display(env, display), get_surface(env, surface));
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_EGLImpl_eglMakeCurrent(JNIEnv *env, jobject this, jobject display, jobject draw, jobject read, jobject context)
{
	if (!check(env, display && draw && read && context))
		return JNI_FALSE;
	return bionic_eglMakeCurrent(get_display(env, display), get_surface(env, draw), get_surface(env, read), get_context(env, context));
}

JNIEXPORT jstring JNICALL Java_com_google_android_gles_1jni_EGLImpl_eglQueryString(JNIEnv *env, jobject this, jobject display, jint name)
{
	if (!check(env, display))
		return NULL;
	return utf8_to_jstring(env, eglQueryString(get_display(env, display), name));
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_EGLImpl_eglSwapBuffers(JNIEnv *env, jobject this, jobject display, jobject surface)
{
	if (!check(env, display && surface))
		return JNI_FALSE;
	return bionic_eglSwapBuffers(get_display(env, display), get_surface(env, surface));
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_EGLImpl_eglTerminate(JNIEnv *env, jobject this, jobject display)
{
	if (!check(env, display))
		return JNI_FALSE;
	return bionic_eglTerminate(get_display(env, display));
}

// AOSP's answers no as well
JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_EGLImpl_eglCopyBuffers(JNIEnv *env, jobject this, jobject display, jobject surface, jobject native_pixmap)
{
	check(env, display && surface && native_pixmap);
	return JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_EGLImpl_eglWaitGL(JNIEnv *env, jobject this)
{
	return eglWaitGL();
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_EGLImpl_eglWaitNative(JNIEnv *env, jobject this, jint engine, jobject bind_target)
{
	return eglWaitNative(engine);
}

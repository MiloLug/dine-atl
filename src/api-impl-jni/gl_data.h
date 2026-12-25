/*
 * Portions Copyright (C) 2009 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0 (licensing/LICENSE-APACHE-2.0.txt).
 *
 * The argument checks of core/jni/android_opengl_GLES20.cpp and
 * core/jni/com_google_android_gles_jni_GLImpl.cpp at android-17.0.0_r2.
 */
#ifndef GL_DATA_H
#define GL_DATA_H

#include <jni.h>
#include <stdbool.h>
#include <stddef.h>

/* A Java array or java.nio.Buffer that one GL call reads or writes. An array is held as by
 * GetPrimitiveArrayCritical: no JNI call between a gl_open_* and gl_close. */
struct gl_data {
	void *data;
	jarray array;
	jbyte *base;
	bool from_buffer;
};

/* Each checks for `needed` elements of `size` bytes and else returns false with an
 * IllegalArgumentException pending. */
bool gl_check_array(JNIEnv *env, jarray array, jint offset, jlong needed, const char *name);
bool gl_check_buffer(JNIEnv *env, jobject buffer, jlong needed, size_t size, const char *name);
bool gl_open_array(JNIEnv *env, struct gl_data *data, jarray array, jint offset, jlong needed, size_t size, const char *name);
bool gl_open_buffer(JNIEnv *env, struct gl_data *data, jobject buffer, jlong needed, size_t size, const char *name);
void gl_close(JNIEnv *env, struct gl_data *data);

/* For a pointer that GL keeps: only a direct buffer has an address that stays. NULL gives NULL. */
bool gl_open_direct(JNIEnv *env, struct gl_data *data, jobject buffer);

void gl_put_ints(JNIEnv *env, jobject int_buffer, const jint *values, jint count, const char *name);

void gl_throw_illegal_argument(JNIEnv *env, const char *message);
void gl_unsupported(JNIEnv *env, const char *function);

// how many values a pname has
int gl_get_count(int pname);
int gl_fog_count(int pname);
int gl_light_count(int pname);
int gl_light_model_count(int pname);
int gl_material_count(int pname);
int gl_tex_env_count(int pname);

#endif

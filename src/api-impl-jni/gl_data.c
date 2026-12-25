/*
 * Portions Copyright (C) 2009 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0 (licensing/LICENSE-APACHE-2.0.txt).
 *
 * The argument checks of core/jni/android_opengl_GLES20.cpp and
 * core/jni/com_google_android_gles_jni_GLImpl.cpp at android-17.0.0_r2.
 */
#include <GL/gl.h>
#include <GL/glext.h>
#include <stdio.h>
#include <string.h>

#include "defines.h"
#include "gl_data.h"
#include "jni_calls.h"
#include "util.h"

void gl_throw_illegal_argument(JNIEnv *env, const char *message)
{
	(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IllegalArgumentException), message);
}

void gl_unsupported(JNIEnv *env, const char *function)
{
	(*env)->ThrowNew(env, jc_class(env, JC_CLASS_UnsupportedOperationException), function);
}

static bool fail(JNIEnv *env, const char *name, const char *problem)
{
	char message[128];
	snprintf(message, sizeof(message), "%s%s", name, problem);
	gl_throw_illegal_argument(env, message);
	return false;
}

/* Copyright (C) 2009 The Android Open Source Project */

bool gl_check_array(JNIEnv *env, jarray array, jint offset, jlong needed, const char *name)
{
	if (!array)
		return fail(env, name, " == null");
	if (offset < 0)
		return fail(env, name, ": offset < 0");
	jlong remaining = (jlong)(*env)->GetArrayLength(env, array) - offset;
	if (remaining < 0 || remaining < needed)
		return fail(env, name, ": length - offset < needed");
	return true;
}

bool gl_check_buffer(JNIEnv *env, jobject buffer, jlong needed, size_t size, const char *name)
{
	if (!buffer)
		return fail(env, name, " == null");
	jlong remaining = (jlong)get_nio_buffer_size(env, buffer) << jc_get_Buffer__elementSizeShift(env, buffer);
	if (remaining < needed * (jlong)size)
		return fail(env, name, ": remaining() < needed");
	return true;
}

bool gl_open_array(JNIEnv *env, struct gl_data *data, jarray array, jint offset, jlong needed, size_t size, const char *name)
{
	if (!gl_check_array(env, array, offset, needed, name))
		return false;
	jbyte *base = (*env)->GetPrimitiveArrayCritical(env, array, NULL);
	if (!base)
		return false;
	*data = (struct gl_data){.data = base + offset * size, .array = array, .base = base};
	return true;
}

bool gl_open_buffer(JNIEnv *env, struct gl_data *data, jobject buffer, jlong needed, size_t size, const char *name)
{
	if (!gl_check_buffer(env, buffer, needed, size, name))
		return false;
	*data = (struct gl_data){.from_buffer = true};
	data->data = get_nio_buffer(env, buffer, &data->array, &data->base);
	// without an array the buffer is direct, or get_nio_buffer threw
	return data->array || !(*env)->ExceptionCheck(env);
}

void gl_close(JNIEnv *env, struct gl_data *data)
{
	if (data->from_buffer)
		release_nio_buffer(env, data->array, data->base);
	else if (data->array)
		(*env)->ReleasePrimitiveArrayCritical(env, data->array, data->base, 0);
}

bool gl_open_direct(JNIEnv *env, struct gl_data *data, jobject buffer)
{
	*data = (struct gl_data){0};
	if (!buffer)
		return true;
	jlong address = jc_get_Buffer_address(env, buffer);
	if (!address) {
		gl_throw_illegal_argument(env, "Must use a native order direct Buffer");
		return false;
	}
	data->data = _PTR(address + ((jlong)jc_get_Buffer_position(env, buffer) << jc_get_Buffer__elementSizeShift(env, buffer)));
	return true;
}

void gl_put_ints(JNIEnv *env, jobject int_buffer, const jint *values, jint count, const char *name)
{
	struct gl_data data;
	if (!gl_open_buffer(env, &data, int_buffer, count, sizeof(*values), name))
		return;
	memcpy(data.data, values, count * sizeof(*values));
	gl_close(env, &data);
}

static int get_integer(GLenum pname)
{
	GLint value = 0;
	glGetIntegerv(pname, &value);
	return value;
}

int gl_get_count(int pname)
{
	switch (pname) {
		case GL_ALIASED_LINE_WIDTH_RANGE:
		case GL_ALIASED_POINT_SIZE_RANGE:
		case GL_DEPTH_RANGE:
		case GL_MAX_VIEWPORT_DIMS:
		case GL_SMOOTH_LINE_WIDTH_RANGE:
		case GL_SMOOTH_POINT_SIZE_RANGE:
			return 2;
		case GL_CURRENT_NORMAL:
		case GL_POINT_DISTANCE_ATTENUATION:
			return 3;
		case GL_BLEND_COLOR:
		case GL_COLOR_CLEAR_VALUE:
		case GL_COLOR_WRITEMASK:
		case GL_CURRENT_COLOR:
		case GL_CURRENT_TEXTURE_COORDS:
		case GL_FOG_COLOR:
		case GL_LIGHT_MODEL_AMBIENT:
		case GL_SCISSOR_BOX:
		case GL_VIEWPORT:
			return 4;
		case GL_MODELVIEW_MATRIX:
		case GL_PROJECTION_MATRIX:
		case GL_TEXTURE_MATRIX:
		case 0x898D: // GL_MODELVIEW_MATRIX_FLOAT_AS_INT_BITS_OES
		case 0x898E: // GL_PROJECTION_MATRIX_FLOAT_AS_INT_BITS_OES
		case 0x898F: // GL_TEXTURE_MATRIX_FLOAT_AS_INT_BITS_OES
			return 16;
		case GL_COMPRESSED_TEXTURE_FORMATS:
			return get_integer(GL_NUM_COMPRESSED_TEXTURE_FORMATS);
		case GL_SHADER_BINARY_FORMATS:
			return get_integer(GL_NUM_SHADER_BINARY_FORMATS);
		default:
			return 1;
	}
}

int gl_fog_count(int pname)
{
	return pname == GL_FOG_COLOR ? 4 : 1;
}

int gl_light_count(int pname)
{
	switch (pname) {
		case GL_SPOT_DIRECTION:
			return 3;
		case GL_AMBIENT:
		case GL_DIFFUSE:
		case GL_SPECULAR:
		case GL_EMISSION:
		case GL_POSITION:
			return 4;
		default:
			return 1;
	}
}

int gl_light_model_count(int pname)
{
	return pname == GL_LIGHT_MODEL_AMBIENT ? 4 : 1;
}

int gl_material_count(int pname)
{
	switch (pname) {
		case GL_AMBIENT:
		case GL_DIFFUSE:
		case GL_SPECULAR:
		case GL_EMISSION:
		case GL_AMBIENT_AND_DIFFUSE:
			return 4;
		default:
			return 1;
	}
}

int gl_tex_env_count(int pname)
{
	return pname == GL_TEXTURE_ENV_COLOR ? 4 : 1;
}

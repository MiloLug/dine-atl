/*
 * Portions Copyright (C) 2009 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0 (licensing/LICENSE-APACHE-2.0.txt).
 *
 * The natives of GLES10, from core/jni/android_opengl_GLES10.cpp at android-17.0.0_r2.
 */
#include "defines.h"
#include "gl_data.h"
#include "gles1.h"
#include "util.h"

#include "generated_headers/android_opengl_GLES10.h"

/* Copyright (C) 2009 The Android Open Source Project */

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glActiveTexture(JNIEnv *env, jclass class, jint texture)
{
	glActiveTexture(texture);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glAlphaFunc(JNIEnv *env, jclass class, jint func, jfloat ref)
{
	glAlphaFunc(func, ref);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glAlphaFuncx(JNIEnv *env, jclass class, jint func, jint ref)
{
	glAlphaFuncx(func, ref);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glBindTexture(JNIEnv *env, jclass class, jint target, jint texture)
{
	glBindTexture(target, texture);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glBlendFunc(JNIEnv *env, jclass class, jint sfactor, jint dfactor)
{
	glBlendFunc(sfactor, dfactor);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glClear(JNIEnv *env, jclass class, jint mask)
{
	glClear(mask);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glClearColor(JNIEnv *env, jclass class, jfloat red, jfloat green, jfloat blue, jfloat alpha)
{
	glClearColor(red, green, blue, alpha);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glClearColorx(JNIEnv *env, jclass class, jint red, jint green, jint blue, jint alpha)
{
	glClearColorx(red, green, blue, alpha);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glClearDepthf(JNIEnv *env, jclass class, jfloat depth)
{
	glClearDepthf(depth);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glClearDepthx(JNIEnv *env, jclass class, jint depth)
{
	glClearDepthx(depth);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glClearStencil(JNIEnv *env, jclass class, jint s)
{
	glClearStencil(s);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glClientActiveTexture(JNIEnv *env, jclass class, jint texture)
{
	glClientActiveTexture(texture);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glColor4f(JNIEnv *env, jclass class, jfloat red, jfloat green, jfloat blue, jfloat alpha)
{
	glColor4f(red, green, blue, alpha);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glColor4x(JNIEnv *env, jclass class, jint red, jint green, jint blue, jint alpha)
{
	glColor4x(red, green, blue, alpha);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glColorMask(JNIEnv *env, jclass class, jboolean red, jboolean green, jboolean blue, jboolean alpha)
{
	glColorMask(red, green, blue, alpha);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glColorPointerBounds(JNIEnv *env, jclass class, jint size, jint type, jint stride, jobject pointer_buf, jint remaining)
{
	struct gl_data data;
	if (!gl_open_direct(env, &data, pointer_buf))
		return;
	glColorPointer(size, type, stride, data.data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glCompressedTexImage2D(JNIEnv *env, jclass class, jint target, jint level, jint internalformat, jint width, jint height, jint border, jint imageSize, jobject data_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, data_buf, 0, 1, "data"))
		return;
	glCompressedTexImage2D(target, level, internalformat, width, height, border, imageSize, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glCompressedTexSubImage2D(JNIEnv *env, jclass class, jint target, jint level, jint xoffset, jint yoffset, jint width, jint height, jint format, jint imageSize, jobject data_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, data_buf, 0, 1, "data"))
		return;
	glCompressedTexSubImage2D(target, level, xoffset, yoffset, width, height, format, imageSize, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glCopyTexImage2D(JNIEnv *env, jclass class, jint target, jint level, jint internalformat, jint x, jint y, jint width, jint height, jint border)
{
	glCopyTexImage2D(target, level, internalformat, x, y, width, height, border);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glCopyTexSubImage2D(JNIEnv *env, jclass class, jint target, jint level, jint xoffset, jint yoffset, jint x, jint y, jint width, jint height)
{
	glCopyTexSubImage2D(target, level, xoffset, yoffset, x, y, width, height);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glCullFace(JNIEnv *env, jclass class, jint mode)
{
	glCullFace(mode);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glDeleteTextures__I_3II(JNIEnv *env, jclass class, jint n, jintArray textures_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, textures_ref, offset, n, sizeof(GLuint), "textures"))
		return;
	glDeleteTextures(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glDeleteTextures__ILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint n, jobject textures_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, textures_buf, n, sizeof(GLuint), "textures"))
		return;
	glDeleteTextures(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glDepthFunc(JNIEnv *env, jclass class, jint func)
{
	glDepthFunc(func);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glDepthMask(JNIEnv *env, jclass class, jboolean flag)
{
	glDepthMask(flag);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glDepthRangef(JNIEnv *env, jclass class, jfloat zNear, jfloat zFar)
{
	glDepthRangef(zNear, zFar);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glDepthRangex(JNIEnv *env, jclass class, jint zNear, jint zFar)
{
	glDepthRangex(zNear, zFar);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glDisable(JNIEnv *env, jclass class, jint cap)
{
	glDisable(cap);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glDisableClientState(JNIEnv *env, jclass class, jint array)
{
	glDisableClientState(array);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glDrawArrays(JNIEnv *env, jclass class, jint mode, jint first, jint count)
{
	glDrawArrays(mode, first, count);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glDrawElements(JNIEnv *env, jclass class, jint mode, jint count, jint type, jobject indices_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, indices_buf, count, 1, "indices"))
		return;
	glDrawElements(mode, count, type, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glEnable(JNIEnv *env, jclass class, jint cap)
{
	glEnable(cap);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glEnableClientState(JNIEnv *env, jclass class, jint array)
{
	glEnableClientState(array);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glFinish(JNIEnv *env, jclass class)
{
	glFinish();
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glFlush(JNIEnv *env, jclass class)
{
	glFlush();
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glFogf(JNIEnv *env, jclass class, jint pname, jfloat param)
{
	glFogf(pname, param);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glFogfv__I_3FI(JNIEnv *env, jclass class, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_fog_count(pname), sizeof(GLfloat), "params"))
		return;
	glFogfv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glFogfv__ILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_fog_count(pname), sizeof(GLfloat), "params"))
		return;
	glFogfv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glFogx(JNIEnv *env, jclass class, jint pname, jint param)
{
	glFogx(pname, param);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glFogxv__I_3II(JNIEnv *env, jclass class, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_fog_count(pname), sizeof(GLfixed), "params"))
		return;
	glFogxv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glFogxv__ILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_fog_count(pname), sizeof(GLfixed), "params"))
		return;
	glFogxv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glFrontFace(JNIEnv *env, jclass class, jint mode)
{
	glFrontFace(mode);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glFrustumf(JNIEnv *env, jclass class, jfloat left, jfloat right, jfloat bottom, jfloat top, jfloat zNear, jfloat zFar)
{
	glFrustumf(left, right, bottom, top, zNear, zFar);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glFrustumx(JNIEnv *env, jclass class, jint left, jint right, jint bottom, jint top, jint zNear, jint zFar)
{
	glFrustumx(left, right, bottom, top, zNear, zFar);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glGenTextures__I_3II(JNIEnv *env, jclass class, jint n, jintArray textures_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, textures_ref, offset, n, sizeof(GLuint), "textures"))
		return;
	glGenTextures(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glGenTextures__ILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint n, jobject textures_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, textures_buf, n, sizeof(GLuint), "textures"))
		return;
	glGenTextures(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT jint JNICALL Java_android_opengl_GLES10_glGetError(JNIEnv *env, jclass class)
{
	return glGetError();
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glGetIntegerv__I_3II(JNIEnv *env, jclass class, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_get_count(pname), sizeof(GLint), "params"))
		return;
	glGetIntegerv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glGetIntegerv__ILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_get_count(pname), sizeof(GLint), "params"))
		return;
	glGetIntegerv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT jstring JNICALL Java_android_opengl_GLES10_glGetString(JNIEnv *env, jclass class, jint name)
{
	return utf8_to_jstring(env, (const char *)glGetString(name));
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glHint(JNIEnv *env, jclass class, jint target, jint mode)
{
	glHint(target, mode);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLightModelf(JNIEnv *env, jclass class, jint pname, jfloat param)
{
	glLightModelf(pname, param);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLightModelfv__I_3FI(JNIEnv *env, jclass class, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_light_model_count(pname), sizeof(GLfloat), "params"))
		return;
	glLightModelfv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLightModelfv__ILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_light_model_count(pname), sizeof(GLfloat), "params"))
		return;
	glLightModelfv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLightModelx(JNIEnv *env, jclass class, jint pname, jint param)
{
	glLightModelx(pname, param);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLightModelxv__I_3II(JNIEnv *env, jclass class, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_light_model_count(pname), sizeof(GLfixed), "params"))
		return;
	glLightModelxv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLightModelxv__ILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_light_model_count(pname), sizeof(GLfixed), "params"))
		return;
	glLightModelxv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLightf(JNIEnv *env, jclass class, jint light, jint pname, jfloat param)
{
	glLightf(light, pname, param);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLightfv__II_3FI(JNIEnv *env, jclass class, jint light, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_light_count(pname), sizeof(GLfloat), "params"))
		return;
	glLightfv(light, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLightfv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint light, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_light_count(pname), sizeof(GLfloat), "params"))
		return;
	glLightfv(light, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLightx(JNIEnv *env, jclass class, jint light, jint pname, jint param)
{
	glLightx(light, pname, param);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLightxv__II_3II(JNIEnv *env, jclass class, jint light, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_light_count(pname), sizeof(GLfixed), "params"))
		return;
	glLightxv(light, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLightxv__IILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint light, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_light_count(pname), sizeof(GLfixed), "params"))
		return;
	glLightxv(light, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLineWidth(JNIEnv *env, jclass class, jfloat width)
{
	glLineWidth(width);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLineWidthx(JNIEnv *env, jclass class, jint width)
{
	glLineWidthx(width);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLoadIdentity(JNIEnv *env, jclass class)
{
	glLoadIdentity();
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLoadMatrixf___3FI(JNIEnv *env, jclass class, jfloatArray m_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, m_ref, offset, 16, sizeof(GLfloat), "m"))
		return;
	glLoadMatrixf(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLoadMatrixf__Ljava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jobject m_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, m_buf, 16, sizeof(GLfloat), "m"))
		return;
	glLoadMatrixf(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLoadMatrixx___3II(JNIEnv *env, jclass class, jintArray m_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, m_ref, offset, 16, sizeof(GLfixed), "m"))
		return;
	glLoadMatrixx(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLoadMatrixx__Ljava_nio_IntBuffer_2(JNIEnv *env, jclass class, jobject m_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, m_buf, 16, sizeof(GLfixed), "m"))
		return;
	glLoadMatrixx(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glLogicOp(JNIEnv *env, jclass class, jint opcode)
{
	glLogicOp(opcode);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glMaterialf(JNIEnv *env, jclass class, jint face, jint pname, jfloat param)
{
	glMaterialf(face, pname, param);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glMaterialfv__II_3FI(JNIEnv *env, jclass class, jint face, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_material_count(pname), sizeof(GLfloat), "params"))
		return;
	glMaterialfv(face, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glMaterialfv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint face, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_material_count(pname), sizeof(GLfloat), "params"))
		return;
	glMaterialfv(face, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glMaterialx(JNIEnv *env, jclass class, jint face, jint pname, jint param)
{
	glMaterialx(face, pname, param);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glMaterialxv__II_3II(JNIEnv *env, jclass class, jint face, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_material_count(pname), sizeof(GLfixed), "params"))
		return;
	glMaterialxv(face, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glMaterialxv__IILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint face, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_material_count(pname), sizeof(GLfixed), "params"))
		return;
	glMaterialxv(face, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glMatrixMode(JNIEnv *env, jclass class, jint mode)
{
	glMatrixMode(mode);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glMultMatrixf___3FI(JNIEnv *env, jclass class, jfloatArray m_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, m_ref, offset, 16, sizeof(GLfloat), "m"))
		return;
	glMultMatrixf(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glMultMatrixf__Ljava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jobject m_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, m_buf, 16, sizeof(GLfloat), "m"))
		return;
	glMultMatrixf(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glMultMatrixx___3II(JNIEnv *env, jclass class, jintArray m_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, m_ref, offset, 16, sizeof(GLfixed), "m"))
		return;
	glMultMatrixx(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glMultMatrixx__Ljava_nio_IntBuffer_2(JNIEnv *env, jclass class, jobject m_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, m_buf, 16, sizeof(GLfixed), "m"))
		return;
	glMultMatrixx(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glMultiTexCoord4f(JNIEnv *env, jclass class, jint target, jfloat s, jfloat t, jfloat r, jfloat q)
{
	glMultiTexCoord4f(target, s, t, r, q);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glMultiTexCoord4x(JNIEnv *env, jclass class, jint target, jint s, jint t, jint r, jint q)
{
	glMultiTexCoord4x(target, s, t, r, q);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glNormal3f(JNIEnv *env, jclass class, jfloat nx, jfloat ny, jfloat nz)
{
	glNormal3f(nx, ny, nz);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glNormal3x(JNIEnv *env, jclass class, jint nx, jint ny, jint nz)
{
	glNormal3x(nx, ny, nz);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glNormalPointerBounds(JNIEnv *env, jclass class, jint type, jint stride, jobject pointer_buf, jint remaining)
{
	struct gl_data data;
	if (!gl_open_direct(env, &data, pointer_buf))
		return;
	glNormalPointer(type, stride, data.data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glOrthof(JNIEnv *env, jclass class, jfloat left, jfloat right, jfloat bottom, jfloat top, jfloat zNear, jfloat zFar)
{
	glOrthof(left, right, bottom, top, zNear, zFar);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glOrthox(JNIEnv *env, jclass class, jint left, jint right, jint bottom, jint top, jint zNear, jint zFar)
{
	glOrthox(left, right, bottom, top, zNear, zFar);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glPixelStorei(JNIEnv *env, jclass class, jint pname, jint param)
{
	glPixelStorei(pname, param);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glPointSize(JNIEnv *env, jclass class, jfloat size)
{
	glPointSize(size);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glPointSizex(JNIEnv *env, jclass class, jint size)
{
	glPointSizex(size);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glPolygonOffset(JNIEnv *env, jclass class, jfloat factor, jfloat units)
{
	glPolygonOffset(factor, units);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glPolygonOffsetx(JNIEnv *env, jclass class, jint factor, jint units)
{
	glPolygonOffsetx(factor, units);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glPopMatrix(JNIEnv *env, jclass class)
{
	glPopMatrix();
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glPushMatrix(JNIEnv *env, jclass class)
{
	glPushMatrix();
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glReadPixels(JNIEnv *env, jclass class, jint x, jint y, jint width, jint height, jint format, jint type, jobject pixels_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, pixels_buf, 0, 1, "pixels"))
		return;
	glReadPixels(x, y, width, height, format, type, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glRotatef(JNIEnv *env, jclass class, jfloat angle, jfloat x, jfloat y, jfloat z)
{
	glRotatef(angle, x, y, z);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glRotatex(JNIEnv *env, jclass class, jint angle, jint x, jint y, jint z)
{
	glRotatex(angle, x, y, z);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glSampleCoverage(JNIEnv *env, jclass class, jfloat value, jboolean invert)
{
	glSampleCoverage(value, invert);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glSampleCoveragex(JNIEnv *env, jclass class, jint value, jboolean invert)
{
	glSampleCoveragex(value, invert);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glScalef(JNIEnv *env, jclass class, jfloat x, jfloat y, jfloat z)
{
	glScalef(x, y, z);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glScalex(JNIEnv *env, jclass class, jint x, jint y, jint z)
{
	glScalex(x, y, z);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glScissor(JNIEnv *env, jclass class, jint x, jint y, jint width, jint height)
{
	glScissor(x, y, width, height);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glShadeModel(JNIEnv *env, jclass class, jint mode)
{
	glShadeModel(mode);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glStencilFunc(JNIEnv *env, jclass class, jint func, jint ref, jint mask)
{
	glStencilFunc(func, ref, mask);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glStencilMask(JNIEnv *env, jclass class, jint mask)
{
	glStencilMask(mask);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glStencilOp(JNIEnv *env, jclass class, jint fail, jint zfail, jint zpass)
{
	glStencilOp(fail, zfail, zpass);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glTexCoordPointerBounds(JNIEnv *env, jclass class, jint size, jint type, jint stride, jobject pointer_buf, jint remaining)
{
	struct gl_data data;
	if (!gl_open_direct(env, &data, pointer_buf))
		return;
	glTexCoordPointer(size, type, stride, data.data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glTexEnvf(JNIEnv *env, jclass class, jint target, jint pname, jfloat param)
{
	glTexEnvf(target, pname, param);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glTexEnvfv__II_3FI(JNIEnv *env, jclass class, jint target, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_tex_env_count(pname), sizeof(GLfloat), "params"))
		return;
	glTexEnvfv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glTexEnvfv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_tex_env_count(pname), sizeof(GLfloat), "params"))
		return;
	glTexEnvfv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glTexEnvx(JNIEnv *env, jclass class, jint target, jint pname, jint param)
{
	glTexEnvx(target, pname, param);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glTexEnvxv__II_3II(JNIEnv *env, jclass class, jint target, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_tex_env_count(pname), sizeof(GLfixed), "params"))
		return;
	glTexEnvxv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glTexEnvxv__IILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_tex_env_count(pname), sizeof(GLfixed), "params"))
		return;
	glTexEnvxv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glTexImage2D(JNIEnv *env, jclass class, jint target, jint level, jint internalformat, jint width, jint height, jint border, jint format, jint type, jobject pixels_buf)
{
	struct gl_data data = {0};
	if (pixels_buf && !gl_open_buffer(env, &data, pixels_buf, 0, 1, "pixels"))
		return;
	glTexImage2D(target, level, internalformat, width, height, border, format, type, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glTexParameterf(JNIEnv *env, jclass class, jint target, jint pname, jfloat param)
{
	glTexParameterf(target, pname, param);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glTexParameterx(JNIEnv *env, jclass class, jint target, jint pname, jint param)
{
	glTexParameterx(target, pname, param);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glTexSubImage2D(JNIEnv *env, jclass class, jint target, jint level, jint xoffset, jint yoffset, jint width, jint height, jint format, jint type, jobject pixels_buf)
{
	struct gl_data data = {0};
	if (pixels_buf && !gl_open_buffer(env, &data, pixels_buf, 0, 1, "pixels"))
		return;
	glTexSubImage2D(target, level, xoffset, yoffset, width, height, format, type, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glTranslatef(JNIEnv *env, jclass class, jfloat x, jfloat y, jfloat z)
{
	glTranslatef(x, y, z);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glTranslatex(JNIEnv *env, jclass class, jint x, jint y, jint z)
{
	glTranslatex(x, y, z);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glVertexPointerBounds(JNIEnv *env, jclass class, jint size, jint type, jint stride, jobject pointer_buf, jint remaining)
{
	struct gl_data data;
	if (!gl_open_direct(env, &data, pointer_buf))
		return;
	glVertexPointer(size, type, stride, data.data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES10_glViewport(JNIEnv *env, jclass class, jint x, jint y, jint width, jint height)
{
	glViewport(x, y, width, height);
}

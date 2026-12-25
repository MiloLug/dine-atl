/*
 * Portions Copyright (C) 2009 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0 (licensing/LICENSE-APACHE-2.0.txt).
 *
 * The natives of GLImpl, from core/jni/com_google_android_gles_jni_GLImpl.cpp at android-17.0.0_r2.
 */
#include <string.h>

#include "defines.h"
#include "gl_data.h"
#include "gles1.h"
#include "util.h"

#include "generated_headers/com_google_android_gles_jni_GLImpl.h"

static bool is_es1(void)
{
	const char *version = (const char *)glGetString(GL_VERSION);
	return version && !strncmp(version, "OpenGL ES-C", 11);
}

/* Without the extension it throws; Android does so only for the four below and calls the driver for the
 * rest. The desktop context that stands in for ES 1 has the four without listing them. */
static bool gl_has_extension(JNIEnv *env, const char *name, const char *function)
{
	static const char *const desktop[] = {
		"GL_OES_blend_equation_separate",
		"GL_OES_blend_subtract",
		"GL_OES_framebuffer_object",
		"GL_OES_texture_cube_map",
	};
	const char *extensions = (const char *)glGetString(GL_EXTENSIONS);
	size_t length = strlen(name);
	for (const char *p = extensions; p && (p = strstr(p, name)); p += length)
		if ((p == extensions || p[-1] == ' ') && (p[length] == ' ' || !p[length]))
			return true;
	for (size_t i = 0; i < ARRAY_SIZE(desktop); i++)
		if (!strcmp(name, desktop[i]) && !is_es1())
			return true;
	gl_unsupported(env, function);
	return false;
}

// ES sets the three coordinates as one, GL_TEXTURE_GEN_STR_OES, and desktop GL each by itself.

static void tex_genfv(jint coord, jint pname, const GLfloat *params)
{
	if (is_es1()) {
		glTexGenfvOES(coord, pname, params);
		return;
	}
	for (GLenum i = GL_S; i <= GL_R; i++)
		glTexGenfv(i, pname, params);
}

// also for the fixed-point forms: the one value there is, a mode, isn't scaled
static void tex_geniv(jint coord, jint pname, const GLint *params)
{
	if (is_es1()) {
		glTexGenivOES(coord, pname, params);
		return;
	}
	for (GLenum i = GL_S; i <= GL_R; i++)
		glTexGeniv(i, pname, params);
}

static void get_tex_genfv(jint coord, jint pname, GLfloat *params)
{
	if (is_es1())
		glGetTexGenfvOES(coord, pname, params);
	else
		glGetTexGenfv(GL_S, pname, params);
}

static void get_tex_geniv(jint coord, jint pname, GLint *params)
{
	if (is_es1())
		glGetTexGenivOES(coord, pname, params);
	else
		glGetTexGeniv(GL_S, pname, params);
}

static void get_clip_planef(jint plane, GLfloat *equation)
{
	if (is_es1()) {
		glGetClipPlanef(plane, equation);
		return;
	}
	GLdouble values[4] = {0};
	glGetClipPlane(plane, values);
	for (int i = 0; i < 4; i++)
		equation[i] = values[i];
}

static void get_clip_planex(jint plane, GLfixed *equation)
{
	if (is_es1()) {
		glGetClipPlanex(plane, equation);
		return;
	}
	GLdouble values[4] = {0};
	glGetClipPlane(plane, values);
	for (int i = 0; i < 4; i++)
		equation[i] = values[i] * 65536;
}

/* Copyright (C) 2009 The Android Open Source Project */

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glActiveTexture(JNIEnv *env, jobject this, jint texture)
{
	glActiveTexture(texture);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glAlphaFunc(JNIEnv *env, jobject this, jint func, jfloat ref)
{
	glAlphaFunc(func, ref);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glAlphaFuncx(JNIEnv *env, jobject this, jint func, jint ref)
{
	glAlphaFuncx(func, ref);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glBindTexture(JNIEnv *env, jobject this, jint target, jint texture)
{
	glBindTexture(target, texture);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glBlendFunc(JNIEnv *env, jobject this, jint sfactor, jint dfactor)
{
	glBlendFunc(sfactor, dfactor);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glClear(JNIEnv *env, jobject this, jint mask)
{
	glClear(mask);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glClearColor(JNIEnv *env, jobject this, jfloat red, jfloat green, jfloat blue, jfloat alpha)
{
	glClearColor(red, green, blue, alpha);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glClearColorx(JNIEnv *env, jobject this, jint red, jint green, jint blue, jint alpha)
{
	glClearColorx(red, green, blue, alpha);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glClearDepthf(JNIEnv *env, jobject this, jfloat depth)
{
	glClearDepthf(depth);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glClearDepthx(JNIEnv *env, jobject this, jint depth)
{
	glClearDepthx(depth);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glClearStencil(JNIEnv *env, jobject this, jint s)
{
	glClearStencil(s);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glClientActiveTexture(JNIEnv *env, jobject this, jint texture)
{
	glClientActiveTexture(texture);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glColor4f(JNIEnv *env, jobject this, jfloat red, jfloat green, jfloat blue, jfloat alpha)
{
	glColor4f(red, green, blue, alpha);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glColor4x(JNIEnv *env, jobject this, jint red, jint green, jint blue, jint alpha)
{
	glColor4x(red, green, blue, alpha);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glColorMask(JNIEnv *env, jobject this, jboolean red, jboolean green, jboolean blue, jboolean alpha)
{
	glColorMask(red, green, blue, alpha);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glColorPointerBounds(JNIEnv *env, jobject this, jint size, jint type, jint stride, jobject pointer_buf, jint remaining)
{
	struct gl_data data;
	if (!gl_open_direct(env, &data, pointer_buf))
		return;
	glColorPointer(size, type, stride, data.data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glCompressedTexImage2D(JNIEnv *env, jobject this, jint target, jint level, jint internalformat, jint width, jint height, jint border, jint imageSize, jobject data_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, data_buf, 0, 1, "data"))
		return;
	glCompressedTexImage2D(target, level, internalformat, width, height, border, imageSize, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glCompressedTexSubImage2D(JNIEnv *env, jobject this, jint target, jint level, jint xoffset, jint yoffset, jint width, jint height, jint format, jint imageSize, jobject data_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, data_buf, 0, 1, "data"))
		return;
	glCompressedTexSubImage2D(target, level, xoffset, yoffset, width, height, format, imageSize, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glCopyTexImage2D(JNIEnv *env, jobject this, jint target, jint level, jint internalformat, jint x, jint y, jint width, jint height, jint border)
{
	glCopyTexImage2D(target, level, internalformat, x, y, width, height, border);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glCopyTexSubImage2D(JNIEnv *env, jobject this, jint target, jint level, jint xoffset, jint yoffset, jint x, jint y, jint width, jint height)
{
	glCopyTexSubImage2D(target, level, xoffset, yoffset, x, y, width, height);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glCullFace(JNIEnv *env, jobject this, jint mode)
{
	glCullFace(mode);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDeleteTextures__I_3II(JNIEnv *env, jobject this, jint n, jintArray textures_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, textures_ref, offset, n, sizeof(GLuint), "textures"))
		return;
	glDeleteTextures(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDeleteTextures__ILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint n, jobject textures_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, textures_buf, n, sizeof(GLuint), "textures"))
		return;
	glDeleteTextures(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDepthFunc(JNIEnv *env, jobject this, jint func)
{
	glDepthFunc(func);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDepthMask(JNIEnv *env, jobject this, jboolean flag)
{
	glDepthMask(flag);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDepthRangef(JNIEnv *env, jobject this, jfloat zNear, jfloat zFar)
{
	glDepthRangef(zNear, zFar);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDepthRangex(JNIEnv *env, jobject this, jint zNear, jint zFar)
{
	glDepthRangex(zNear, zFar);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDisable(JNIEnv *env, jobject this, jint cap)
{
	glDisable(cap);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDisableClientState(JNIEnv *env, jobject this, jint array)
{
	glDisableClientState(array);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDrawArrays(JNIEnv *env, jobject this, jint mode, jint first, jint count)
{
	glDrawArrays(mode, first, count);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDrawElements__IIILjava_nio_Buffer_2(JNIEnv *env, jobject this, jint mode, jint count, jint type, jobject indices_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, indices_buf, count, 1, "indices"))
		return;
	glDrawElements(mode, count, type, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glEnable(JNIEnv *env, jobject this, jint cap)
{
	glEnable(cap);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glEnableClientState(JNIEnv *env, jobject this, jint array)
{
	glEnableClientState(array);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glFinish(JNIEnv *env, jobject this)
{
	glFinish();
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glFlush(JNIEnv *env, jobject this)
{
	glFlush();
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glFogf(JNIEnv *env, jobject this, jint pname, jfloat param)
{
	glFogf(pname, param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glFogfv__I_3FI(JNIEnv *env, jobject this, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_fog_count(pname), sizeof(GLfloat), "params"))
		return;
	glFogfv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glFogfv__ILjava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_fog_count(pname), sizeof(GLfloat), "params"))
		return;
	glFogfv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glFogx(JNIEnv *env, jobject this, jint pname, jint param)
{
	glFogx(pname, param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glFogxv__I_3II(JNIEnv *env, jobject this, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_fog_count(pname), sizeof(GLfixed), "params"))
		return;
	glFogxv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glFogxv__ILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_fog_count(pname), sizeof(GLfixed), "params"))
		return;
	glFogxv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glFrontFace(JNIEnv *env, jobject this, jint mode)
{
	glFrontFace(mode);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glFrustumf(JNIEnv *env, jobject this, jfloat left, jfloat right, jfloat bottom, jfloat top, jfloat zNear, jfloat zFar)
{
	glFrustumf(left, right, bottom, top, zNear, zFar);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glFrustumx(JNIEnv *env, jobject this, jint left, jint right, jint bottom, jint top, jint zNear, jint zFar)
{
	glFrustumx(left, right, bottom, top, zNear, zFar);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGenTextures__I_3II(JNIEnv *env, jobject this, jint n, jintArray textures_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, textures_ref, offset, n, sizeof(GLuint), "textures"))
		return;
	glGenTextures(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGenTextures__ILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint n, jobject textures_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, textures_buf, n, sizeof(GLuint), "textures"))
		return;
	glGenTextures(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT jint JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetError(JNIEnv *env, jobject this)
{
	return glGetError();
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetIntegerv__I_3II(JNIEnv *env, jobject this, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_get_count(pname), sizeof(GLint), "params"))
		return;
	glGetIntegerv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetIntegerv__ILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_get_count(pname), sizeof(GLint), "params"))
		return;
	glGetIntegerv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT jstring JNICALL Java_com_google_android_gles_1jni_GLImpl__1glGetString(JNIEnv *env, jobject this, jint name)
{
	return utf8_to_jstring(env, (const char *)glGetString(name));
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glHint(JNIEnv *env, jobject this, jint target, jint mode)
{
	glHint(target, mode);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLightModelf(JNIEnv *env, jobject this, jint pname, jfloat param)
{
	glLightModelf(pname, param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLightModelfv__I_3FI(JNIEnv *env, jobject this, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_light_model_count(pname), sizeof(GLfloat), "params"))
		return;
	glLightModelfv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLightModelfv__ILjava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_light_model_count(pname), sizeof(GLfloat), "params"))
		return;
	glLightModelfv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLightModelx(JNIEnv *env, jobject this, jint pname, jint param)
{
	glLightModelx(pname, param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLightModelxv__I_3II(JNIEnv *env, jobject this, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_light_model_count(pname), sizeof(GLfixed), "params"))
		return;
	glLightModelxv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLightModelxv__ILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_light_model_count(pname), sizeof(GLfixed), "params"))
		return;
	glLightModelxv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLightf(JNIEnv *env, jobject this, jint light, jint pname, jfloat param)
{
	glLightf(light, pname, param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLightfv__II_3FI(JNIEnv *env, jobject this, jint light, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_light_count(pname), sizeof(GLfloat), "params"))
		return;
	glLightfv(light, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLightfv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jint light, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_light_count(pname), sizeof(GLfloat), "params"))
		return;
	glLightfv(light, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLightx(JNIEnv *env, jobject this, jint light, jint pname, jint param)
{
	glLightx(light, pname, param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLightxv__II_3II(JNIEnv *env, jobject this, jint light, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_light_count(pname), sizeof(GLfixed), "params"))
		return;
	glLightxv(light, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLightxv__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint light, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_light_count(pname), sizeof(GLfixed), "params"))
		return;
	glLightxv(light, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLineWidth(JNIEnv *env, jobject this, jfloat width)
{
	glLineWidth(width);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLineWidthx(JNIEnv *env, jobject this, jint width)
{
	glLineWidthx(width);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLoadIdentity(JNIEnv *env, jobject this)
{
	glLoadIdentity();
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLoadMatrixf___3FI(JNIEnv *env, jobject this, jfloatArray m_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, m_ref, offset, 16, sizeof(GLfloat), "m"))
		return;
	glLoadMatrixf(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLoadMatrixf__Ljava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jobject m_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, m_buf, 16, sizeof(GLfloat), "m"))
		return;
	glLoadMatrixf(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLoadMatrixx___3II(JNIEnv *env, jobject this, jintArray m_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, m_ref, offset, 16, sizeof(GLfixed), "m"))
		return;
	glLoadMatrixx(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLoadMatrixx__Ljava_nio_IntBuffer_2(JNIEnv *env, jobject this, jobject m_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, m_buf, 16, sizeof(GLfixed), "m"))
		return;
	glLoadMatrixx(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLogicOp(JNIEnv *env, jobject this, jint opcode)
{
	glLogicOp(opcode);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glMaterialf(JNIEnv *env, jobject this, jint face, jint pname, jfloat param)
{
	glMaterialf(face, pname, param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glMaterialfv__II_3FI(JNIEnv *env, jobject this, jint face, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_material_count(pname), sizeof(GLfloat), "params"))
		return;
	glMaterialfv(face, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glMaterialfv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jint face, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_material_count(pname), sizeof(GLfloat), "params"))
		return;
	glMaterialfv(face, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glMaterialx(JNIEnv *env, jobject this, jint face, jint pname, jint param)
{
	glMaterialx(face, pname, param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glMaterialxv__II_3II(JNIEnv *env, jobject this, jint face, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_material_count(pname), sizeof(GLfixed), "params"))
		return;
	glMaterialxv(face, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glMaterialxv__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint face, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_material_count(pname), sizeof(GLfixed), "params"))
		return;
	glMaterialxv(face, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glMatrixMode(JNIEnv *env, jobject this, jint mode)
{
	glMatrixMode(mode);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glMultMatrixf___3FI(JNIEnv *env, jobject this, jfloatArray m_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, m_ref, offset, 16, sizeof(GLfloat), "m"))
		return;
	glMultMatrixf(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glMultMatrixf__Ljava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jobject m_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, m_buf, 16, sizeof(GLfloat), "m"))
		return;
	glMultMatrixf(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glMultMatrixx___3II(JNIEnv *env, jobject this, jintArray m_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, m_ref, offset, 16, sizeof(GLfixed), "m"))
		return;
	glMultMatrixx(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glMultMatrixx__Ljava_nio_IntBuffer_2(JNIEnv *env, jobject this, jobject m_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, m_buf, 16, sizeof(GLfixed), "m"))
		return;
	glMultMatrixx(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glMultiTexCoord4f(JNIEnv *env, jobject this, jint target, jfloat s, jfloat t, jfloat r, jfloat q)
{
	glMultiTexCoord4f(target, s, t, r, q);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glMultiTexCoord4x(JNIEnv *env, jobject this, jint target, jint s, jint t, jint r, jint q)
{
	glMultiTexCoord4x(target, s, t, r, q);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glNormal3f(JNIEnv *env, jobject this, jfloat nx, jfloat ny, jfloat nz)
{
	glNormal3f(nx, ny, nz);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glNormal3x(JNIEnv *env, jobject this, jint nx, jint ny, jint nz)
{
	glNormal3x(nx, ny, nz);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glNormalPointerBounds(JNIEnv *env, jobject this, jint type, jint stride, jobject pointer_buf, jint remaining)
{
	struct gl_data data;
	if (!gl_open_direct(env, &data, pointer_buf))
		return;
	glNormalPointer(type, stride, data.data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glOrthof(JNIEnv *env, jobject this, jfloat left, jfloat right, jfloat bottom, jfloat top, jfloat zNear, jfloat zFar)
{
	glOrthof(left, right, bottom, top, zNear, zFar);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glOrthox(JNIEnv *env, jobject this, jint left, jint right, jint bottom, jint top, jint zNear, jint zFar)
{
	glOrthox(left, right, bottom, top, zNear, zFar);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glPixelStorei(JNIEnv *env, jobject this, jint pname, jint param)
{
	glPixelStorei(pname, param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glPointSize(JNIEnv *env, jobject this, jfloat size)
{
	glPointSize(size);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glPointSizex(JNIEnv *env, jobject this, jint size)
{
	glPointSizex(size);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glPolygonOffset(JNIEnv *env, jobject this, jfloat factor, jfloat units)
{
	glPolygonOffset(factor, units);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glPolygonOffsetx(JNIEnv *env, jobject this, jint factor, jint units)
{
	glPolygonOffsetx(factor, units);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glPopMatrix(JNIEnv *env, jobject this)
{
	glPopMatrix();
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glPushMatrix(JNIEnv *env, jobject this)
{
	glPushMatrix();
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glReadPixels(JNIEnv *env, jobject this, jint x, jint y, jint width, jint height, jint format, jint type, jobject pixels_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, pixels_buf, 0, 1, "pixels"))
		return;
	glReadPixels(x, y, width, height, format, type, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glRotatef(JNIEnv *env, jobject this, jfloat angle, jfloat x, jfloat y, jfloat z)
{
	glRotatef(angle, x, y, z);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glRotatex(JNIEnv *env, jobject this, jint angle, jint x, jint y, jint z)
{
	glRotatex(angle, x, y, z);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glSampleCoverage(JNIEnv *env, jobject this, jfloat value, jboolean invert)
{
	glSampleCoverage(value, invert);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glSampleCoveragex(JNIEnv *env, jobject this, jint value, jboolean invert)
{
	glSampleCoveragex(value, invert);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glScalef(JNIEnv *env, jobject this, jfloat x, jfloat y, jfloat z)
{
	glScalef(x, y, z);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glScalex(JNIEnv *env, jobject this, jint x, jint y, jint z)
{
	glScalex(x, y, z);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glScissor(JNIEnv *env, jobject this, jint x, jint y, jint width, jint height)
{
	glScissor(x, y, width, height);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glShadeModel(JNIEnv *env, jobject this, jint mode)
{
	glShadeModel(mode);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glStencilFunc(JNIEnv *env, jobject this, jint func, jint ref, jint mask)
{
	glStencilFunc(func, ref, mask);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glStencilMask(JNIEnv *env, jobject this, jint mask)
{
	glStencilMask(mask);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glStencilOp(JNIEnv *env, jobject this, jint fail, jint zfail, jint zpass)
{
	glStencilOp(fail, zfail, zpass);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexCoordPointerBounds(JNIEnv *env, jobject this, jint size, jint type, jint stride, jobject pointer_buf, jint remaining)
{
	struct gl_data data;
	if (!gl_open_direct(env, &data, pointer_buf))
		return;
	glTexCoordPointer(size, type, stride, data.data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexEnvf(JNIEnv *env, jobject this, jint target, jint pname, jfloat param)
{
	glTexEnvf(target, pname, param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexEnvfv__II_3FI(JNIEnv *env, jobject this, jint target, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_tex_env_count(pname), sizeof(GLfloat), "params"))
		return;
	glTexEnvfv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexEnvfv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_tex_env_count(pname), sizeof(GLfloat), "params"))
		return;
	glTexEnvfv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexEnvx(JNIEnv *env, jobject this, jint target, jint pname, jint param)
{
	glTexEnvx(target, pname, param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexEnvxv__II_3II(JNIEnv *env, jobject this, jint target, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_tex_env_count(pname), sizeof(GLfixed), "params"))
		return;
	glTexEnvxv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexEnvxv__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_tex_env_count(pname), sizeof(GLfixed), "params"))
		return;
	glTexEnvxv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexImage2D(JNIEnv *env, jobject this, jint target, jint level, jint internalformat, jint width, jint height, jint border, jint format, jint type, jobject pixels_buf)
{
	struct gl_data data = {0};
	if (pixels_buf && !gl_open_buffer(env, &data, pixels_buf, 0, 1, "pixels"))
		return;
	glTexImage2D(target, level, internalformat, width, height, border, format, type, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexParameterf(JNIEnv *env, jobject this, jint target, jint pname, jfloat param)
{
	glTexParameterf(target, pname, param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexParameterx(JNIEnv *env, jobject this, jint target, jint pname, jint param)
{
	glTexParameterx(target, pname, param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexSubImage2D(JNIEnv *env, jobject this, jint target, jint level, jint xoffset, jint yoffset, jint width, jint height, jint format, jint type, jobject pixels_buf)
{
	struct gl_data data = {0};
	if (pixels_buf && !gl_open_buffer(env, &data, pixels_buf, 0, 1, "pixels"))
		return;
	glTexSubImage2D(target, level, xoffset, yoffset, width, height, format, type, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTranslatef(JNIEnv *env, jobject this, jfloat x, jfloat y, jfloat z)
{
	glTranslatef(x, y, z);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTranslatex(JNIEnv *env, jobject this, jint x, jint y, jint z)
{
	glTranslatex(x, y, z);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glVertexPointerBounds(JNIEnv *env, jobject this, jint size, jint type, jint stride, jobject pointer_buf, jint remaining)
{
	struct gl_data data;
	if (!gl_open_direct(env, &data, pointer_buf))
		return;
	glVertexPointer(size, type, stride, data.data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glViewport(JNIEnv *env, jobject this, jint x, jint y, jint width, jint height)
{
	glViewport(x, y, width, height);
}

JNIEXPORT jint JNICALL Java_com_google_android_gles_1jni_GLImpl_glQueryMatrixxOES___3II_3II(JNIEnv *env, jobject this, jintArray mantissa_ref, jint mantissaOffset, jintArray exponent_ref, jint exponentOffset)
{
	if (!gl_has_extension(env, "GL_OES_query_matrix", "glQueryMatrixxOES"))
		return 0;
	if (!gl_check_array(env, mantissa_ref, mantissaOffset, 16, "mantissa") || !gl_check_array(env, exponent_ref, exponentOffset, 16, "exponent"))
		return 0;
	GLfixed mantissa[16] = {0};
	GLint exponent[16] = {0};
	jint status = glQueryMatrixxOES(mantissa, exponent);
	(*env)->SetIntArrayRegion(env, mantissa_ref, mantissaOffset, 16, mantissa);
	(*env)->SetIntArrayRegion(env, exponent_ref, exponentOffset, 16, exponent);
	return status;
}

JNIEXPORT jint JNICALL Java_com_google_android_gles_1jni_GLImpl_glQueryMatrixxOES__Ljava_nio_IntBuffer_2Ljava_nio_IntBuffer_2(JNIEnv *env, jobject this, jobject mantissa_buf, jobject exponent_buf)
{
	if (!gl_has_extension(env, "GL_OES_query_matrix", "glQueryMatrixxOES"))
		return 0;
	if (!gl_check_buffer(env, mantissa_buf, 16, sizeof(GLfixed), "mantissa") || !gl_check_buffer(env, exponent_buf, 16, sizeof(GLint), "exponent"))
		return 0;
	GLfixed mantissa[16] = {0};
	GLint exponent[16] = {0};
	jint status = glQueryMatrixxOES(mantissa, exponent);
	gl_put_ints(env, mantissa_buf, mantissa, 16, "mantissa");
	if (!(*env)->ExceptionCheck(env))
		gl_put_ints(env, exponent_buf, exponent, 16, "exponent");
	return status;
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glBindBuffer(JNIEnv *env, jobject this, jint target, jint buffer)
{
	glBindBuffer(target, buffer);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glBufferData(JNIEnv *env, jobject this, jint target, jint size, jobject data_buf, jint usage)
{
	struct gl_data data = {0};
	if (data_buf && !gl_open_buffer(env, &data, data_buf, size, 1, "data"))
		return;
	glBufferData(target, size, data.data, usage);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glBufferSubData(JNIEnv *env, jobject this, jint target, jint offset, jint size, jobject data_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, data_buf, size, 1, "data"))
		return;
	glBufferSubData(target, offset, size, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glClipPlanef__I_3FI(JNIEnv *env, jobject this, jint plane, jfloatArray equation_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, equation_ref, offset, 4, sizeof(GLfloat), "equation"))
		return;
	glClipPlanef(plane, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glClipPlanef__ILjava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jint plane, jobject equation_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, equation_buf, 4, sizeof(GLfloat), "equation"))
		return;
	glClipPlanef(plane, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glClipPlanex__I_3II(JNIEnv *env, jobject this, jint plane, jintArray equation_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, equation_ref, offset, 4, sizeof(GLfixed), "equation"))
		return;
	glClipPlanex(plane, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glClipPlanex__ILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint plane, jobject equation_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, equation_buf, 4, sizeof(GLfixed), "equation"))
		return;
	glClipPlanex(plane, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glColor4ub(JNIEnv *env, jobject this, jbyte red, jbyte green, jbyte blue, jbyte alpha)
{
	glColor4ub(red, green, blue, alpha);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glColorPointer(JNIEnv *env, jobject this, jint size, jint type, jint stride, jint offset)
{
	glColorPointer(size, type, stride, _PTR(offset));
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDeleteBuffers__I_3II(JNIEnv *env, jobject this, jint n, jintArray buffers_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, buffers_ref, offset, n, sizeof(GLuint), "buffers"))
		return;
	glDeleteBuffers(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDeleteBuffers__ILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint n, jobject buffers_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, buffers_buf, n, sizeof(GLuint), "buffers"))
		return;
	glDeleteBuffers(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDrawElements__IIII(JNIEnv *env, jobject this, jint mode, jint count, jint type, jint offset)
{
	glDrawElements(mode, count, type, _PTR(offset));
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGenBuffers__I_3II(JNIEnv *env, jobject this, jint n, jintArray buffers_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, buffers_ref, offset, n, sizeof(GLuint), "buffers"))
		return;
	glGenBuffers(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGenBuffers__ILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint n, jobject buffers_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, buffers_buf, n, sizeof(GLuint), "buffers"))
		return;
	glGenBuffers(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetBooleanv__I_3ZI(JNIEnv *env, jobject this, jint pname, jbooleanArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_get_count(pname), sizeof(GLboolean), "params"))
		return;
	glGetBooleanv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetBooleanv__ILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_get_count(pname), sizeof(GLboolean), "params"))
		return;
	glGetBooleanv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetBufferParameteriv__II_3II(JNIEnv *env, jobject this, jint target, jint pname, jintArray params_ref, jint offset)
{
	gl_unsupported(env, "glGetBufferParameteriv");
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetBufferParameteriv__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint target, jint pname, jobject params_buf)
{
	gl_unsupported(env, "glGetBufferParameteriv");
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetClipPlanef__I_3FI(JNIEnv *env, jobject this, jint pname, jfloatArray eqn_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, eqn_ref, offset, 4, sizeof(GLfloat), "eqn"))
		return;
	get_clip_planef(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetClipPlanef__ILjava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jint pname, jobject eqn_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, eqn_buf, 4, sizeof(GLfloat), "eqn"))
		return;
	get_clip_planef(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetClipPlanex__I_3II(JNIEnv *env, jobject this, jint pname, jintArray eqn_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, eqn_ref, offset, 4, sizeof(GLfixed), "eqn"))
		return;
	get_clip_planex(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetClipPlanex__ILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint pname, jobject eqn_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, eqn_buf, 4, sizeof(GLfixed), "eqn"))
		return;
	get_clip_planex(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetFixedv__I_3II(JNIEnv *env, jobject this, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_get_count(pname), sizeof(GLfixed), "params"))
		return;
	glGetFixedv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetFixedv__ILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_get_count(pname), sizeof(GLfixed), "params"))
		return;
	glGetFixedv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetFloatv__I_3FI(JNIEnv *env, jobject this, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_get_count(pname), sizeof(GLfloat), "params"))
		return;
	glGetFloatv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetFloatv__ILjava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_get_count(pname), sizeof(GLfloat), "params"))
		return;
	glGetFloatv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetLightfv__II_3FI(JNIEnv *env, jobject this, jint light, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_light_count(pname), sizeof(GLfloat), "params"))
		return;
	glGetLightfv(light, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetLightfv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jint light, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_light_count(pname), sizeof(GLfloat), "params"))
		return;
	glGetLightfv(light, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetLightxv__II_3II(JNIEnv *env, jobject this, jint light, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_light_count(pname), sizeof(GLfixed), "params"))
		return;
	glGetLightxv(light, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetLightxv__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint light, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_light_count(pname), sizeof(GLfixed), "params"))
		return;
	glGetLightxv(light, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetMaterialfv__II_3FI(JNIEnv *env, jobject this, jint face, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_material_count(pname), sizeof(GLfloat), "params"))
		return;
	glGetMaterialfv(face, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetMaterialfv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jint face, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_material_count(pname), sizeof(GLfloat), "params"))
		return;
	glGetMaterialfv(face, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetMaterialxv__II_3II(JNIEnv *env, jobject this, jint face, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_material_count(pname), sizeof(GLfixed), "params"))
		return;
	glGetMaterialxv(face, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetMaterialxv__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint face, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_material_count(pname), sizeof(GLfixed), "params"))
		return;
	glGetMaterialxv(face, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetTexEnviv__II_3II(JNIEnv *env, jobject this, jint target, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_tex_env_count(pname), sizeof(GLint), "params"))
		return;
	glGetTexEnviv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetTexEnviv__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_tex_env_count(pname), sizeof(GLint), "params"))
		return;
	glGetTexEnviv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetTexEnvxv__II_3II(JNIEnv *env, jobject this, jint target, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_tex_env_count(pname), sizeof(GLfixed), "params"))
		return;
	glGetTexEnvxv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetTexEnvxv__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_tex_env_count(pname), sizeof(GLfixed), "params"))
		return;
	glGetTexEnvxv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetTexParameterfv__II_3FI(JNIEnv *env, jobject this, jint target, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLfloat), "params"))
		return;
	glGetTexParameterfv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetTexParameterfv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLfloat), "params"))
		return;
	glGetTexParameterfv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetTexParameteriv__II_3II(JNIEnv *env, jobject this, jint target, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLint), "params"))
		return;
	glGetTexParameteriv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetTexParameteriv__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLint), "params"))
		return;
	glGetTexParameteriv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetTexParameterxv__II_3II(JNIEnv *env, jobject this, jint target, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLfixed), "params"))
		return;
	glGetTexParameterxv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetTexParameterxv__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLfixed), "params"))
		return;
	glGetTexParameterxv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_GLImpl_glIsBuffer(JNIEnv *env, jobject this, jint buffer)
{
	return glIsBuffer(buffer);
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_GLImpl_glIsEnabled(JNIEnv *env, jobject this, jint cap)
{
	return glIsEnabled(cap);
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_GLImpl_glIsTexture(JNIEnv *env, jobject this, jint texture)
{
	return glIsTexture(texture);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glNormalPointer(JNIEnv *env, jobject this, jint type, jint stride, jint offset)
{
	glNormalPointer(type, stride, _PTR(offset));
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glPointParameterf(JNIEnv *env, jobject this, jint pname, jfloat param)
{
	glPointParameterf(pname, param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glPointParameterfv__I_3FI(JNIEnv *env, jobject this, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLfloat), "params"))
		return;
	glPointParameterfv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glPointParameterfv__ILjava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLfloat), "params"))
		return;
	glPointParameterfv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glPointParameterx(JNIEnv *env, jobject this, jint pname, jint param)
{
	glPointParameterx(pname, param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glPointParameterxv__I_3II(JNIEnv *env, jobject this, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLfixed), "params"))
		return;
	glPointParameterxv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glPointParameterxv__ILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLfixed), "params"))
		return;
	glPointParameterxv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glPointSizePointerOESBounds(JNIEnv *env, jobject this, jint type, jint stride, jobject pointer_buf, jint remaining)
{
	if (!gl_has_extension(env, "GL_OES_point_size_array", "glPointSizePointerOES"))
		return;
	struct gl_data data;
	if (!gl_open_direct(env, &data, pointer_buf))
		return;
	glPointSizePointerOES(type, stride, data.data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexCoordPointer(JNIEnv *env, jobject this, jint size, jint type, jint stride, jint offset)
{
	glTexCoordPointer(size, type, stride, _PTR(offset));
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexEnvi(JNIEnv *env, jobject this, jint target, jint pname, jint param)
{
	glTexEnvi(target, pname, param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexEnviv__II_3II(JNIEnv *env, jobject this, jint target, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_tex_env_count(pname), sizeof(GLint), "params"))
		return;
	glTexEnviv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexEnviv__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_tex_env_count(pname), sizeof(GLint), "params"))
		return;
	glTexEnviv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexParameterfv__II_3FI(JNIEnv *env, jobject this, jint target, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLfloat), "params"))
		return;
	glTexParameterfv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexParameterfv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLfloat), "params"))
		return;
	glTexParameterfv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexParameteri(JNIEnv *env, jobject this, jint target, jint pname, jint param)
{
	glTexParameteri(target, pname, param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexParameteriv__II_3II(JNIEnv *env, jobject this, jint target, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLint), "params"))
		return;
	glTexParameteriv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexParameteriv__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLint), "params"))
		return;
	glTexParameteriv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexParameterxv__II_3II(JNIEnv *env, jobject this, jint target, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLfixed), "params"))
		return;
	glTexParameterxv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexParameterxv__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLfixed), "params"))
		return;
	glTexParameterxv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glVertexPointer(JNIEnv *env, jobject this, jint size, jint type, jint stride, jint offset)
{
	glVertexPointer(size, type, stride, _PTR(offset));
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glCurrentPaletteMatrixOES(JNIEnv *env, jobject this, jint matrixpaletteindex)
{
	if (!gl_has_extension(env, "GL_OES_matrix_palette", "glCurrentPaletteMatrixOES"))
		return;
	glCurrentPaletteMatrixOES(matrixpaletteindex);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDrawTexfOES(JNIEnv *env, jobject this, jfloat x, jfloat y, jfloat z, jfloat width, jfloat height)
{
	if (!gl_has_extension(env, "GL_OES_draw_texture", "glDrawTexfOES"))
		return;
	glDrawTexfOES(x, y, z, width, height);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDrawTexfvOES___3FI(JNIEnv *env, jobject this, jfloatArray coords_ref, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_draw_texture", "glDrawTexfvOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, coords_ref, offset, 5, sizeof(GLfloat), "coords"))
		return;
	glDrawTexfvOES(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDrawTexfvOES__Ljava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jobject coords_buf)
{
	if (!gl_has_extension(env, "GL_OES_draw_texture", "glDrawTexfvOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, coords_buf, 5, sizeof(GLfloat), "coords"))
		return;
	glDrawTexfvOES(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDrawTexiOES(JNIEnv *env, jobject this, jint x, jint y, jint z, jint width, jint height)
{
	if (!gl_has_extension(env, "GL_OES_draw_texture", "glDrawTexiOES"))
		return;
	glDrawTexiOES(x, y, z, width, height);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDrawTexivOES___3II(JNIEnv *env, jobject this, jintArray coords_ref, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_draw_texture", "glDrawTexivOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, coords_ref, offset, 5, sizeof(GLint), "coords"))
		return;
	glDrawTexivOES(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDrawTexivOES__Ljava_nio_IntBuffer_2(JNIEnv *env, jobject this, jobject coords_buf)
{
	if (!gl_has_extension(env, "GL_OES_draw_texture", "glDrawTexivOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, coords_buf, 5, sizeof(GLint), "coords"))
		return;
	glDrawTexivOES(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDrawTexsOES(JNIEnv *env, jobject this, jshort x, jshort y, jshort z, jshort width, jshort height)
{
	if (!gl_has_extension(env, "GL_OES_draw_texture", "glDrawTexsOES"))
		return;
	glDrawTexsOES(x, y, z, width, height);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDrawTexsvOES___3SI(JNIEnv *env, jobject this, jshortArray coords_ref, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_draw_texture", "glDrawTexsvOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, coords_ref, offset, 5, sizeof(GLshort), "coords"))
		return;
	glDrawTexsvOES(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDrawTexsvOES__Ljava_nio_ShortBuffer_2(JNIEnv *env, jobject this, jobject coords_buf)
{
	if (!gl_has_extension(env, "GL_OES_draw_texture", "glDrawTexsvOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, coords_buf, 5, sizeof(GLshort), "coords"))
		return;
	glDrawTexsvOES(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDrawTexxOES(JNIEnv *env, jobject this, jint x, jint y, jint z, jint width, jint height)
{
	if (!gl_has_extension(env, "GL_OES_draw_texture", "glDrawTexxOES"))
		return;
	glDrawTexxOES(x, y, z, width, height);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDrawTexxvOES___3II(JNIEnv *env, jobject this, jintArray coords_ref, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_draw_texture", "glDrawTexxvOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, coords_ref, offset, 5, sizeof(GLfixed), "coords"))
		return;
	glDrawTexxvOES(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDrawTexxvOES__Ljava_nio_IntBuffer_2(JNIEnv *env, jobject this, jobject coords_buf)
{
	if (!gl_has_extension(env, "GL_OES_draw_texture", "glDrawTexxvOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, coords_buf, 5, sizeof(GLfixed), "coords"))
		return;
	glDrawTexxvOES(data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glLoadPaletteFromModelViewMatrixOES(JNIEnv *env, jobject this)
{
	if (!gl_has_extension(env, "GL_OES_matrix_palette", "glLoadPaletteFromModelViewMatrixOES"))
		return;
	glLoadPaletteFromModelViewMatrixOES();
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glMatrixIndexPointerOESBounds(JNIEnv *env, jobject this, jint size, jint type, jint stride, jobject pointer_buf, jint remaining)
{
	if (!gl_has_extension(env, "GL_OES_matrix_palette", "glMatrixIndexPointerOES"))
		return;
	struct gl_data data;
	if (!gl_open_direct(env, &data, pointer_buf))
		return;
	glMatrixIndexPointerOES(size, type, stride, data.data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glMatrixIndexPointerOES(JNIEnv *env, jobject this, jint size, jint type, jint stride, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_matrix_palette", "glMatrixIndexPointerOES"))
		return;
	glMatrixIndexPointerOES(size, type, stride, _PTR(offset));
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glWeightPointerOESBounds(JNIEnv *env, jobject this, jint size, jint type, jint stride, jobject pointer_buf, jint remaining)
{
	if (!gl_has_extension(env, "GL_OES_matrix_palette", "glWeightPointerOES"))
		return;
	struct gl_data data;
	if (!gl_open_direct(env, &data, pointer_buf))
		return;
	glWeightPointerOES(size, type, stride, data.data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glWeightPointerOES(JNIEnv *env, jobject this, jint size, jint type, jint stride, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_matrix_palette", "glWeightPointerOES"))
		return;
	glWeightPointerOES(size, type, stride, _PTR(offset));
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glBindFramebufferOES(JNIEnv *env, jobject this, jint target, jint framebuffer)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glBindFramebufferOES"))
		return;
	glBindFramebufferOES(target, framebuffer);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glBindRenderbufferOES(JNIEnv *env, jobject this, jint target, jint renderbuffer)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glBindRenderbufferOES"))
		return;
	glBindRenderbufferOES(target, renderbuffer);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glBlendEquation(JNIEnv *env, jobject this, jint mode)
{
	if (!gl_has_extension(env, "GL_OES_blend_subtract", "glBlendEquation"))
		return;
	glBlendEquationOES(mode);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glBlendEquationSeparate(JNIEnv *env, jobject this, jint modeRGB, jint modeAlpha)
{
	if (!gl_has_extension(env, "GL_OES_blend_equation_separate", "glBlendEquationSeparate"))
		return;
	glBlendEquationSeparateOES(modeRGB, modeAlpha);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glBlendFuncSeparate(JNIEnv *env, jobject this, jint srcRGB, jint dstRGB, jint srcAlpha, jint dstAlpha)
{
	if (!gl_has_extension(env, "GL_OES_blend_equation_separate", "glBlendFuncSeparate"))
		return;
	glBlendFuncSeparateOES(srcRGB, dstRGB, srcAlpha, dstAlpha);
}

JNIEXPORT jint JNICALL Java_com_google_android_gles_1jni_GLImpl_glCheckFramebufferStatusOES(JNIEnv *env, jobject this, jint target)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glCheckFramebufferStatusOES"))
		return 0;
	return glCheckFramebufferStatusOES(target);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDeleteFramebuffersOES__I_3II(JNIEnv *env, jobject this, jint n, jintArray framebuffers_ref, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glDeleteFramebuffersOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, framebuffers_ref, offset, n, sizeof(GLuint), "framebuffers"))
		return;
	glDeleteFramebuffersOES(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDeleteFramebuffersOES__ILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint n, jobject framebuffers_buf)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glDeleteFramebuffersOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, framebuffers_buf, n, sizeof(GLuint), "framebuffers"))
		return;
	glDeleteFramebuffersOES(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDeleteRenderbuffersOES__I_3II(JNIEnv *env, jobject this, jint n, jintArray renderbuffers_ref, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glDeleteRenderbuffersOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, renderbuffers_ref, offset, n, sizeof(GLuint), "renderbuffers"))
		return;
	glDeleteRenderbuffersOES(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glDeleteRenderbuffersOES__ILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint n, jobject renderbuffers_buf)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glDeleteRenderbuffersOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, renderbuffers_buf, n, sizeof(GLuint), "renderbuffers"))
		return;
	glDeleteRenderbuffersOES(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glFramebufferRenderbufferOES(JNIEnv *env, jobject this, jint target, jint attachment, jint renderbuffertarget, jint renderbuffer)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glFramebufferRenderbufferOES"))
		return;
	glFramebufferRenderbufferOES(target, attachment, renderbuffertarget, renderbuffer);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glFramebufferTexture2DOES(JNIEnv *env, jobject this, jint target, jint attachment, jint textarget, jint texture, jint level)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glFramebufferTexture2DOES"))
		return;
	glFramebufferTexture2DOES(target, attachment, textarget, texture, level);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGenerateMipmapOES(JNIEnv *env, jobject this, jint target)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glGenerateMipmapOES"))
		return;
	glGenerateMipmapOES(target);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGenFramebuffersOES__I_3II(JNIEnv *env, jobject this, jint n, jintArray framebuffers_ref, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glGenFramebuffersOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, framebuffers_ref, offset, n, sizeof(GLuint), "framebuffers"))
		return;
	glGenFramebuffersOES(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGenFramebuffersOES__ILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint n, jobject framebuffers_buf)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glGenFramebuffersOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, framebuffers_buf, n, sizeof(GLuint), "framebuffers"))
		return;
	glGenFramebuffersOES(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGenRenderbuffersOES__I_3II(JNIEnv *env, jobject this, jint n, jintArray renderbuffers_ref, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glGenRenderbuffersOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, renderbuffers_ref, offset, n, sizeof(GLuint), "renderbuffers"))
		return;
	glGenRenderbuffersOES(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGenRenderbuffersOES__ILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint n, jobject renderbuffers_buf)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glGenRenderbuffersOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, renderbuffers_buf, n, sizeof(GLuint), "renderbuffers"))
		return;
	glGenRenderbuffersOES(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetFramebufferAttachmentParameterivOES__III_3II(JNIEnv *env, jobject this, jint target, jint attachment, jint pname, jintArray params_ref, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glGetFramebufferAttachmentParameterivOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLint), "params"))
		return;
	glGetFramebufferAttachmentParameterivOES(target, attachment, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetFramebufferAttachmentParameterivOES__IIILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint target, jint attachment, jint pname, jobject params_buf)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glGetFramebufferAttachmentParameterivOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLint), "params"))
		return;
	glGetFramebufferAttachmentParameterivOES(target, attachment, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetRenderbufferParameterivOES__II_3II(JNIEnv *env, jobject this, jint target, jint pname, jintArray params_ref, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glGetRenderbufferParameterivOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLint), "params"))
		return;
	glGetRenderbufferParameterivOES(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetRenderbufferParameterivOES__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint target, jint pname, jobject params_buf)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glGetRenderbufferParameterivOES"))
		return;
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLint), "params"))
		return;
	glGetRenderbufferParameterivOES(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetTexGenfv__II_3FI(JNIEnv *env, jobject this, jint coord, jint pname, jfloatArray params_ref, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_texture_cube_map", "glGetTexGenfv"))
		return;
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLfloat), "params"))
		return;
	get_tex_genfv(coord, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetTexGenfv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jint coord, jint pname, jobject params_buf)
{
	if (!gl_has_extension(env, "GL_OES_texture_cube_map", "glGetTexGenfv"))
		return;
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLfloat), "params"))
		return;
	get_tex_genfv(coord, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetTexGeniv__II_3II(JNIEnv *env, jobject this, jint coord, jint pname, jintArray params_ref, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_texture_cube_map", "glGetTexGeniv"))
		return;
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLint), "params"))
		return;
	get_tex_geniv(coord, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetTexGeniv__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint coord, jint pname, jobject params_buf)
{
	if (!gl_has_extension(env, "GL_OES_texture_cube_map", "glGetTexGeniv"))
		return;
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLint), "params"))
		return;
	get_tex_geniv(coord, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetTexGenxv__II_3II(JNIEnv *env, jobject this, jint coord, jint pname, jintArray params_ref, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_texture_cube_map", "glGetTexGenxv"))
		return;
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLint), "params"))
		return;
	get_tex_geniv(coord, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glGetTexGenxv__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint coord, jint pname, jobject params_buf)
{
	if (!gl_has_extension(env, "GL_OES_texture_cube_map", "glGetTexGenxv"))
		return;
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLint), "params"))
		return;
	get_tex_geniv(coord, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_GLImpl_glIsFramebufferOES(JNIEnv *env, jobject this, jint framebuffer)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glIsFramebufferOES"))
		return 0;
	return glIsFramebufferOES(framebuffer);
}

JNIEXPORT jboolean JNICALL Java_com_google_android_gles_1jni_GLImpl_glIsRenderbufferOES(JNIEnv *env, jobject this, jint renderbuffer)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glIsRenderbufferOES"))
		return 0;
	return glIsRenderbufferOES(renderbuffer);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glRenderbufferStorageOES(JNIEnv *env, jobject this, jint target, jint internalformat, jint width, jint height)
{
	if (!gl_has_extension(env, "GL_OES_framebuffer_object", "glRenderbufferStorageOES"))
		return;
	glRenderbufferStorageOES(target, internalformat, width, height);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexGenf(JNIEnv *env, jobject this, jint coord, jint pname, jfloat param)
{
	if (!gl_has_extension(env, "GL_OES_texture_cube_map", "glTexGenf"))
		return;
	tex_genfv(coord, pname, &param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexGenfv__II_3FI(JNIEnv *env, jobject this, jint coord, jint pname, jfloatArray params_ref, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_texture_cube_map", "glTexGenfv"))
		return;
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLfloat), "params"))
		return;
	tex_genfv(coord, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexGenfv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jobject this, jint coord, jint pname, jobject params_buf)
{
	if (!gl_has_extension(env, "GL_OES_texture_cube_map", "glTexGenfv"))
		return;
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLfloat), "params"))
		return;
	tex_genfv(coord, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexGeni(JNIEnv *env, jobject this, jint coord, jint pname, jint param)
{
	if (!gl_has_extension(env, "GL_OES_texture_cube_map", "glTexGeni"))
		return;
	tex_geniv(coord, pname, &param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexGeniv__II_3II(JNIEnv *env, jobject this, jint coord, jint pname, jintArray params_ref, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_texture_cube_map", "glTexGeniv"))
		return;
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLint), "params"))
		return;
	tex_geniv(coord, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexGeniv__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint coord, jint pname, jobject params_buf)
{
	if (!gl_has_extension(env, "GL_OES_texture_cube_map", "glTexGeniv"))
		return;
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLint), "params"))
		return;
	tex_geniv(coord, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexGenx(JNIEnv *env, jobject this, jint coord, jint pname, jint param)
{
	if (!gl_has_extension(env, "GL_OES_texture_cube_map", "glTexGenx"))
		return;
	tex_geniv(coord, pname, &param);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexGenxv__II_3II(JNIEnv *env, jobject this, jint coord, jint pname, jintArray params_ref, jint offset)
{
	if (!gl_has_extension(env, "GL_OES_texture_cube_map", "glTexGenxv"))
		return;
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLint), "params"))
		return;
	tex_geniv(coord, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_com_google_android_gles_1jni_GLImpl_glTexGenxv__IILjava_nio_IntBuffer_2(JNIEnv *env, jobject this, jint coord, jint pname, jobject params_buf)
{
	if (!gl_has_extension(env, "GL_OES_texture_cube_map", "glTexGenxv"))
		return;
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLint), "params"))
		return;
	tex_geniv(coord, pname, data.data);
	gl_close(env, &data);
}

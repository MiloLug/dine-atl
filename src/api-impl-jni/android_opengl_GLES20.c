/*
 * Portions Copyright (C) 2009 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0 (licensing/LICENSE-APACHE-2.0.txt).
 *
 * The natives of GLES20, from core/jni/android_opengl_GLES20.cpp at android-17.0.0_r2.
 */
#include <GLES2/gl2.h>
#include <stdlib.h>
#include <string.h>

#include "defines.h"
#include "gl_data.h"
#include "util.h"

#include "generated_headers/android_opengl_GLES20.h"

void bionic_glBindFramebuffer(GLenum target, GLuint framebuffer); // libandroid/egl.c

typedef void (*get_active_fn)(GLuint program, GLuint index, GLsizei bufsize, GLsizei *length, GLint *size, GLenum *type, GLchar *name);
typedef void (*get_iv_fn)(GLuint object, GLenum pname, GLint *params);
typedef void (*get_text_fn)(GLuint object, GLsizei bufsize, GLsizei *length, GLchar *text);

static jstring get_text(JNIEnv *env, GLuint object, GLenum length_pname, get_iv_fn get_iv, get_text_fn get)
{
	GLint length = 0;
	get_iv(object, length_pname, &length);
	char *text = calloc(length > 0 ? length : 1, 1);
	if (length > 0 && text)
		get(object, length, NULL, text);
	jstring result = utf8_to_jstring(env, text);
	free(text);
	return result;
}

static void get_active(JNIEnv *env, get_active_fn get, jint program, jint index, jint bufsize, jintArray length_ref, jint length_offset,
                       jintArray size_ref, jint size_offset, jintArray type_ref, jint type_offset, jbyteArray name_ref, jint name_offset)
{
	if (length_ref && !gl_check_array(env, length_ref, length_offset, 1, "length"))
		return;
	if (!gl_check_array(env, size_ref, size_offset, 1, "size") || !gl_check_array(env, type_ref, type_offset, 1, "type"))
		return;
	struct gl_data name;
	if (!gl_open_array(env, &name, name_ref, name_offset, bufsize, 1, "name"))
		return;
	GLsizei length = 0;
	GLint size = 0;
	GLenum type = 0;
	get(program, index, bufsize, &length, &size, &type, name.data);
	gl_close(env, &name);
	if (!type) // a GL error
		return;
	if (length_ref)
		(*env)->SetIntArrayRegion(env, length_ref, length_offset, 1, &length);
	(*env)->SetIntArrayRegion(env, size_ref, size_offset, 1, &size);
	(*env)->SetIntArrayRegion(env, type_ref, type_offset, 1, (jint *)&type);
}

static jstring get_active_name(JNIEnv *env, get_active_fn get, GLenum length_pname, jint program, jint index, GLint *size, GLenum *type)
{
	GLint length = 0;
	glGetProgramiv(program, length_pname, &length);
	char *name = calloc(length > 0 ? length : 1, 1);
	if (length > 0 && name)
		get(program, index, length, NULL, size, type, name);
	jstring result = utf8_to_jstring(env, name);
	free(name);
	return result;
}

static jstring get_active_name_arrays(JNIEnv *env, get_active_fn get, GLenum length_pname, jint program, jint index,
                                      jintArray size_ref, jint size_offset, jintArray type_ref, jint type_offset)
{
	if (!gl_check_array(env, size_ref, size_offset, 1, "size") || !gl_check_array(env, type_ref, type_offset, 1, "type"))
		return NULL;
	GLint size = 0;
	GLenum type = 0;
	jstring name = get_active_name(env, get, length_pname, program, index, &size, &type);
	if (name && type) {
		(*env)->SetIntArrayRegion(env, size_ref, size_offset, 1, &size);
		(*env)->SetIntArrayRegion(env, type_ref, type_offset, 1, (jint *)&type);
	}
	return name;
}

static jstring get_active_name_buffers(JNIEnv *env, get_active_fn get, GLenum length_pname, jint program, jint index,
                                       jobject size_buf, jobject type_buf)
{
	if (!gl_check_buffer(env, size_buf, 1, sizeof(GLint), "size") || !gl_check_buffer(env, type_buf, 1, sizeof(GLenum), "type"))
		return NULL;
	GLint size = 0;
	GLenum type = 0;
	jstring name = get_active_name(env, get, length_pname, program, index, &size, &type);
	if (name && type) {
		gl_put_ints(env, size_buf, &size, 1, "size");
		if (!(*env)->ExceptionCheck(env))
			gl_put_ints(env, type_buf, (jint *)&type, 1, "type");
	}
	return name;
}

// for free()
static GLuint *get_attached_shaders(jint program, jint max_count, GLsizei *count)
{
	GLuint *shaders = calloc(max_count > 0 ? max_count : 1, sizeof(*shaders));
	if (shaders)
		glGetAttachedShaders(program, max_count, count, shaders);
	return shaders;
}

static void shader_binary(JNIEnv *env, jint n, const GLuint *shaders, jint format, jobject binary_buf, jint length)
{
	struct gl_data binary;
	if (!gl_open_buffer(env, &binary, binary_buf, length, 1, "binary"))
		return;
	glShaderBinary(n, shaders, format, binary.data, length);
	gl_close(env, &binary);
}

/* Copyright (C) 2009 The Android Open Source Project */

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glActiveTexture(JNIEnv *env, jclass class, jint texture)
{
	glActiveTexture(texture);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glAttachShader(JNIEnv *env, jclass class, jint program, jint shader)
{
	glAttachShader(program, shader);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glBindAttribLocation(JNIEnv *env, jclass class, jint program, jint index, jstring name)
{
	if (!name) {
		gl_throw_illegal_argument(env, "name == null");
		return;
	}
	const char *chars = _CSTRING(name);
	if (!chars)
		return;
	glBindAttribLocation(program, index, chars);
	(*env)->ReleaseStringUTFChars(env, name, chars);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glBindBuffer(JNIEnv *env, jclass class, jint target, jint buffer)
{
	glBindBuffer(target, buffer);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glBindFramebuffer(JNIEnv *env, jclass class, jint target, jint framebuffer)
{
	bionic_glBindFramebuffer(target, framebuffer);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glBindRenderbuffer(JNIEnv *env, jclass class, jint target, jint renderbuffer)
{
	glBindRenderbuffer(target, renderbuffer);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glBindTexture(JNIEnv *env, jclass class, jint target, jint texture)
{
	glBindTexture(target, texture);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glBlendColor(JNIEnv *env, jclass class, jfloat red, jfloat green, jfloat blue, jfloat alpha)
{
	glBlendColor(red, green, blue, alpha);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glBlendEquation(JNIEnv *env, jclass class, jint mode)
{
	glBlendEquation(mode);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glBlendEquationSeparate(JNIEnv *env, jclass class, jint modeRGB, jint modeAlpha)
{
	glBlendEquationSeparate(modeRGB, modeAlpha);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glBlendFunc(JNIEnv *env, jclass class, jint sfactor, jint dfactor)
{
	glBlendFunc(sfactor, dfactor);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glBlendFuncSeparate(JNIEnv *env, jclass class, jint srcRGB, jint dstRGB, jint srcAlpha, jint dstAlpha)
{
	glBlendFuncSeparate(srcRGB, dstRGB, srcAlpha, dstAlpha);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glBufferData(JNIEnv *env, jclass class, jint target, jint size, jobject data_buf, jint usage)
{
	struct gl_data data = {0};
	if (data_buf && !gl_open_buffer(env, &data, data_buf, size, 1, "data"))
		return;
	glBufferData(target, size, data.data, usage);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glBufferSubData(JNIEnv *env, jclass class, jint target, jint offset, jint size, jobject data_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, data_buf, size, 1, "data"))
		return;
	glBufferSubData(target, offset, size, data.data);
	gl_close(env, &data);
}

JNIEXPORT jint JNICALL Java_android_opengl_GLES20_glCheckFramebufferStatus(JNIEnv *env, jclass class, jint target)
{
	return glCheckFramebufferStatus(target);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glClear(JNIEnv *env, jclass class, jint mask)
{
	glClear(mask);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glClearColor(JNIEnv *env, jclass class, jfloat red, jfloat green, jfloat blue, jfloat alpha)
{
	glClearColor(red, green, blue, alpha);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glClearDepthf(JNIEnv *env, jclass class, jfloat depth)
{
	glClearDepthf(depth);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glClearStencil(JNIEnv *env, jclass class, jint s)
{
	glClearStencil(s);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glColorMask(JNIEnv *env, jclass class, jboolean red, jboolean green, jboolean blue, jboolean alpha)
{
	glColorMask(red, green, blue, alpha);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glCompileShader(JNIEnv *env, jclass class, jint shader)
{
	glCompileShader(shader);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glCompressedTexImage2D(JNIEnv *env, jclass class, jint target, jint level, jint internalformat, jint width, jint height, jint border, jint imageSize, jobject data_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, data_buf, 0, 1, "data"))
		return;
	glCompressedTexImage2D(target, level, internalformat, width, height, border, imageSize, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glCompressedTexSubImage2D(JNIEnv *env, jclass class, jint target, jint level, jint xoffset, jint yoffset, jint width, jint height, jint format, jint imageSize, jobject data_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, data_buf, 0, 1, "data"))
		return;
	glCompressedTexSubImage2D(target, level, xoffset, yoffset, width, height, format, imageSize, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glCopyTexImage2D(JNIEnv *env, jclass class, jint target, jint level, jint internalformat, jint x, jint y, jint width, jint height, jint border)
{
	glCopyTexImage2D(target, level, internalformat, x, y, width, height, border);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glCopyTexSubImage2D(JNIEnv *env, jclass class, jint target, jint level, jint xoffset, jint yoffset, jint x, jint y, jint width, jint height)
{
	glCopyTexSubImage2D(target, level, xoffset, yoffset, x, y, width, height);
}

JNIEXPORT jint JNICALL Java_android_opengl_GLES20_glCreateProgram(JNIEnv *env, jclass class)
{
	return glCreateProgram();
}

JNIEXPORT jint JNICALL Java_android_opengl_GLES20_glCreateShader(JNIEnv *env, jclass class, jint type)
{
	return glCreateShader(type);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glCullFace(JNIEnv *env, jclass class, jint mode)
{
	glCullFace(mode);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDeleteBuffers__I_3II(JNIEnv *env, jclass class, jint n, jintArray buffers_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, buffers_ref, offset, n, sizeof(GLuint), "buffers"))
		return;
	glDeleteBuffers(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDeleteBuffers__ILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint n, jobject buffers_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, buffers_buf, n, sizeof(GLuint), "buffers"))
		return;
	glDeleteBuffers(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDeleteFramebuffers__I_3II(JNIEnv *env, jclass class, jint n, jintArray framebuffers_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, framebuffers_ref, offset, n, sizeof(GLuint), "framebuffers"))
		return;
	glDeleteFramebuffers(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDeleteFramebuffers__ILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint n, jobject framebuffers_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, framebuffers_buf, n, sizeof(GLuint), "framebuffers"))
		return;
	glDeleteFramebuffers(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDeleteProgram(JNIEnv *env, jclass class, jint program)
{
	glDeleteProgram(program);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDeleteRenderbuffers__I_3II(JNIEnv *env, jclass class, jint n, jintArray renderbuffers_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, renderbuffers_ref, offset, n, sizeof(GLuint), "renderbuffers"))
		return;
	glDeleteRenderbuffers(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDeleteRenderbuffers__ILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint n, jobject renderbuffers_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, renderbuffers_buf, n, sizeof(GLuint), "renderbuffers"))
		return;
	glDeleteRenderbuffers(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDeleteShader(JNIEnv *env, jclass class, jint shader)
{
	glDeleteShader(shader);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDeleteTextures__I_3II(JNIEnv *env, jclass class, jint n, jintArray textures_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, textures_ref, offset, n, sizeof(GLuint), "textures"))
		return;
	glDeleteTextures(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDeleteTextures__ILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint n, jobject textures_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, textures_buf, n, sizeof(GLuint), "textures"))
		return;
	glDeleteTextures(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDepthFunc(JNIEnv *env, jclass class, jint func)
{
	glDepthFunc(func);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDepthMask(JNIEnv *env, jclass class, jboolean flag)
{
	glDepthMask(flag);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDepthRangef(JNIEnv *env, jclass class, jfloat zNear, jfloat zFar)
{
	glDepthRangef(zNear, zFar);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDetachShader(JNIEnv *env, jclass class, jint program, jint shader)
{
	glDetachShader(program, shader);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDisable(JNIEnv *env, jclass class, jint cap)
{
	glDisable(cap);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDisableVertexAttribArray(JNIEnv *env, jclass class, jint index)
{
	glDisableVertexAttribArray(index);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDrawArrays(JNIEnv *env, jclass class, jint mode, jint first, jint count)
{
	glDrawArrays(mode, first, count);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDrawElements__IIII(JNIEnv *env, jclass class, jint mode, jint count, jint type, jint offset)
{
	glDrawElements(mode, count, type, _PTR(offset));
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glDrawElements__IIILjava_nio_Buffer_2(JNIEnv *env, jclass class, jint mode, jint count, jint type, jobject indices_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, indices_buf, count, 1, "indices"))
		return;
	glDrawElements(mode, count, type, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glEnable(JNIEnv *env, jclass class, jint cap)
{
	glEnable(cap);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glEnableVertexAttribArray(JNIEnv *env, jclass class, jint index)
{
	glEnableVertexAttribArray(index);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glFinish(JNIEnv *env, jclass class)
{
	glFinish();
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glFlush(JNIEnv *env, jclass class)
{
	glFlush();
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glFramebufferRenderbuffer(JNIEnv *env, jclass class, jint target, jint attachment, jint renderbuffertarget, jint renderbuffer)
{
	glFramebufferRenderbuffer(target, attachment, renderbuffertarget, renderbuffer);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glFramebufferTexture2D(JNIEnv *env, jclass class, jint target, jint attachment, jint textarget, jint texture, jint level)
{
	glFramebufferTexture2D(target, attachment, textarget, texture, level);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glFrontFace(JNIEnv *env, jclass class, jint mode)
{
	glFrontFace(mode);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGenBuffers__I_3II(JNIEnv *env, jclass class, jint n, jintArray buffers_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, buffers_ref, offset, n, sizeof(GLuint), "buffers"))
		return;
	glGenBuffers(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGenBuffers__ILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint n, jobject buffers_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, buffers_buf, n, sizeof(GLuint), "buffers"))
		return;
	glGenBuffers(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGenerateMipmap(JNIEnv *env, jclass class, jint target)
{
	glGenerateMipmap(target);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGenFramebuffers__I_3II(JNIEnv *env, jclass class, jint n, jintArray framebuffers_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, framebuffers_ref, offset, n, sizeof(GLuint), "framebuffers"))
		return;
	glGenFramebuffers(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGenFramebuffers__ILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint n, jobject framebuffers_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, framebuffers_buf, n, sizeof(GLuint), "framebuffers"))
		return;
	glGenFramebuffers(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGenRenderbuffers__I_3II(JNIEnv *env, jclass class, jint n, jintArray renderbuffers_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, renderbuffers_ref, offset, n, sizeof(GLuint), "renderbuffers"))
		return;
	glGenRenderbuffers(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGenRenderbuffers__ILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint n, jobject renderbuffers_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, renderbuffers_buf, n, sizeof(GLuint), "renderbuffers"))
		return;
	glGenRenderbuffers(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGenTextures__I_3II(JNIEnv *env, jclass class, jint n, jintArray textures_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, textures_ref, offset, n, sizeof(GLuint), "textures"))
		return;
	glGenTextures(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGenTextures__ILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint n, jobject textures_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, textures_buf, n, sizeof(GLuint), "textures"))
		return;
	glGenTextures(n, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetActiveAttrib__III_3II_3II_3II_3BI(JNIEnv *env, jclass class, jint program, jint index, jint bufsize, jintArray length_ref, jint lengthOffset, jintArray size_ref, jint sizeOffset, jintArray type_ref, jint typeOffset, jbyteArray name_ref, jint nameOffset)
{
	get_active(env, glGetActiveAttrib, program, index, bufsize, length_ref, lengthOffset, size_ref, sizeOffset, type_ref, typeOffset, name_ref, nameOffset);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetActiveAttrib__IIILjava_nio_IntBuffer_2Ljava_nio_IntBuffer_2Ljava_nio_IntBuffer_2B(JNIEnv *env, jclass class, jint program, jint index, jint bufsize, jobject length_buf, jobject size_buf, jobject type_buf, jbyte name)
{
	gl_unsupported(env, "glGetActiveAttrib"); // a byte can't take a name
}

JNIEXPORT jstring JNICALL Java_android_opengl_GLES20_glGetActiveAttrib__II_3II_3II(JNIEnv *env, jclass class, jint program, jint index, jintArray size_ref, jint sizeOffset, jintArray type_ref, jint typeOffset)
{
	return get_active_name_arrays(env, glGetActiveAttrib, GL_ACTIVE_ATTRIBUTE_MAX_LENGTH, program, index, size_ref, sizeOffset, type_ref, typeOffset);
}

JNIEXPORT jstring JNICALL Java_android_opengl_GLES20_glGetActiveAttrib__IILjava_nio_IntBuffer_2Ljava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint program, jint index, jobject size_buf, jobject type_buf)
{
	return get_active_name_buffers(env, glGetActiveAttrib, GL_ACTIVE_ATTRIBUTE_MAX_LENGTH, program, index, size_buf, type_buf);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetActiveUniform__III_3II_3II_3II_3BI(JNIEnv *env, jclass class, jint program, jint index, jint bufsize, jintArray length_ref, jint lengthOffset, jintArray size_ref, jint sizeOffset, jintArray type_ref, jint typeOffset, jbyteArray name_ref, jint nameOffset)
{
	get_active(env, glGetActiveUniform, program, index, bufsize, length_ref, lengthOffset, size_ref, sizeOffset, type_ref, typeOffset, name_ref, nameOffset);
}

JNIEXPORT jstring JNICALL Java_android_opengl_GLES20_glGetActiveUniform__II_3II_3II(JNIEnv *env, jclass class, jint program, jint index, jintArray size_ref, jint sizeOffset, jintArray type_ref, jint typeOffset)
{
	return get_active_name_arrays(env, glGetActiveUniform, GL_ACTIVE_UNIFORM_MAX_LENGTH, program, index, size_ref, sizeOffset, type_ref, typeOffset);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetActiveUniform__IIILjava_nio_IntBuffer_2Ljava_nio_IntBuffer_2Ljava_nio_IntBuffer_2B(JNIEnv *env, jclass class, jint program, jint index, jint bufsize, jobject length_buf, jobject size_buf, jobject type_buf, jbyte name)
{
	gl_unsupported(env, "glGetActiveUniform"); // a byte can't take a name
}

JNIEXPORT jstring JNICALL Java_android_opengl_GLES20_glGetActiveUniform__IILjava_nio_IntBuffer_2Ljava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint program, jint index, jobject size_buf, jobject type_buf)
{
	return get_active_name_buffers(env, glGetActiveUniform, GL_ACTIVE_UNIFORM_MAX_LENGTH, program, index, size_buf, type_buf);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetAttachedShaders__II_3II_3II(JNIEnv *env, jclass class, jint program, jint maxcount, jintArray count_ref, jint countOffset, jintArray shaders_ref, jint shadersOffset)
{
	if (count_ref && !gl_check_array(env, count_ref, countOffset, 1, "count"))
		return;
	if (!gl_check_array(env, shaders_ref, shadersOffset, maxcount, "shaders"))
		return;
	GLsizei count = 0;
	GLuint *shaders = get_attached_shaders(program, maxcount, &count);
	if (!shaders)
		return;
	if (count_ref)
		(*env)->SetIntArrayRegion(env, count_ref, countOffset, 1, &count);
	(*env)->SetIntArrayRegion(env, shaders_ref, shadersOffset, count, (jint *)shaders);
	free(shaders);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetAttachedShaders__IILjava_nio_IntBuffer_2Ljava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint program, jint maxcount, jobject count_buf, jobject shaders_buf)
{
	if (count_buf && !gl_check_buffer(env, count_buf, 1, sizeof(GLsizei), "count"))
		return;
	if (!gl_check_buffer(env, shaders_buf, maxcount, sizeof(GLuint), "shaders"))
		return;
	GLsizei count = 0;
	GLuint *shaders = get_attached_shaders(program, maxcount, &count);
	if (!shaders)
		return;
	gl_put_ints(env, shaders_buf, (jint *)shaders, count, "shaders");
	if (count_buf && !(*env)->ExceptionCheck(env))
		gl_put_ints(env, count_buf, &count, 1, "count");
	free(shaders);
}

JNIEXPORT jint JNICALL Java_android_opengl_GLES20_glGetAttribLocation(JNIEnv *env, jclass class, jint program, jstring name)
{
	if (!name) {
		gl_throw_illegal_argument(env, "name == null");
		return -1;
	}
	const char *chars = _CSTRING(name);
	if (!chars)
		return -1;
	jint location = glGetAttribLocation(program, chars);
	(*env)->ReleaseStringUTFChars(env, name, chars);
	return location;
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetBooleanv__I_3ZI(JNIEnv *env, jclass class, jint pname, jbooleanArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_get_count(pname), sizeof(GLboolean), "params"))
		return;
	glGetBooleanv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetBooleanv__ILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_get_count(pname), sizeof(GLboolean), "params"))
		return;
	glGetBooleanv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetBufferParameteriv__II_3II(JNIEnv *env, jclass class, jint target, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLint), "params"))
		return;
	glGetBufferParameteriv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetBufferParameteriv__IILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLint), "params"))
		return;
	glGetBufferParameteriv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT jint JNICALL Java_android_opengl_GLES20_glGetError(JNIEnv *env, jclass class)
{
	return glGetError();
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetFloatv__I_3FI(JNIEnv *env, jclass class, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_get_count(pname), sizeof(GLfloat), "params"))
		return;
	glGetFloatv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetFloatv__ILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_get_count(pname), sizeof(GLfloat), "params"))
		return;
	glGetFloatv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetFramebufferAttachmentParameteriv__III_3II(JNIEnv *env, jclass class, jint target, jint attachment, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLint), "params"))
		return;
	glGetFramebufferAttachmentParameteriv(target, attachment, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetFramebufferAttachmentParameteriv__IIILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint target, jint attachment, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLint), "params"))
		return;
	glGetFramebufferAttachmentParameteriv(target, attachment, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetIntegerv__I_3II(JNIEnv *env, jclass class, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, gl_get_count(pname), sizeof(GLint), "params"))
		return;
	glGetIntegerv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetIntegerv__ILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, gl_get_count(pname), sizeof(GLint), "params"))
		return;
	glGetIntegerv(pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetProgramiv__II_3II(JNIEnv *env, jclass class, jint program, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLint), "params"))
		return;
	glGetProgramiv(program, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetProgramiv__IILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint program, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLint), "params"))
		return;
	glGetProgramiv(program, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT jstring JNICALL Java_android_opengl_GLES20_glGetProgramInfoLog(JNIEnv *env, jclass class, jint program)
{
	return get_text(env, program, GL_INFO_LOG_LENGTH, glGetProgramiv, glGetProgramInfoLog);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetRenderbufferParameteriv__II_3II(JNIEnv *env, jclass class, jint target, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLint), "params"))
		return;
	glGetRenderbufferParameteriv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetRenderbufferParameteriv__IILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLint), "params"))
		return;
	glGetRenderbufferParameteriv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetShaderiv__II_3II(JNIEnv *env, jclass class, jint shader, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLint), "params"))
		return;
	glGetShaderiv(shader, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetShaderiv__IILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint shader, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLint), "params"))
		return;
	glGetShaderiv(shader, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT jstring JNICALL Java_android_opengl_GLES20_glGetShaderInfoLog(JNIEnv *env, jclass class, jint shader)
{
	return get_text(env, shader, GL_INFO_LOG_LENGTH, glGetShaderiv, glGetShaderInfoLog);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetShaderPrecisionFormat__II_3II_3II(JNIEnv *env, jclass class, jint shadertype, jint precisiontype, jintArray range_ref, jint rangeOffset, jintArray precision_ref, jint precisionOffset)
{
	if (!gl_check_array(env, range_ref, rangeOffset, 2, "range") || !gl_check_array(env, precision_ref, precisionOffset, 1, "precision"))
		return;
	GLint range[2], precision = -1;
	glGetShaderPrecisionFormat(shadertype, precisiontype, range, &precision);
	if (precision < 0) // a GL error
		return;
	(*env)->SetIntArrayRegion(env, range_ref, rangeOffset, 2, range);
	(*env)->SetIntArrayRegion(env, precision_ref, precisionOffset, 1, &precision);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetShaderPrecisionFormat__IILjava_nio_IntBuffer_2Ljava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint shadertype, jint precisiontype, jobject range_buf, jobject precision_buf)
{
	if (!gl_check_buffer(env, range_buf, 2, sizeof(GLint), "range") || !gl_check_buffer(env, precision_buf, 1, sizeof(GLint), "precision"))
		return;
	GLint range[2], precision = -1;
	glGetShaderPrecisionFormat(shadertype, precisiontype, range, &precision);
	if (precision < 0) // a GL error
		return;
	gl_put_ints(env, range_buf, range, 2, "range");
	if (!(*env)->ExceptionCheck(env))
		gl_put_ints(env, precision_buf, &precision, 1, "precision");
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetShaderSource__II_3II_3BI(JNIEnv *env, jclass class, jint shader, jint bufsize, jintArray length_ref, jint lengthOffset, jbyteArray source_ref, jint sourceOffset)
{
	if (length_ref && !gl_check_array(env, length_ref, lengthOffset, 1, "length"))
		return;
	struct gl_data data;
	if (!gl_open_array(env, &data, source_ref, sourceOffset, bufsize, 1, "source"))
		return;
	GLsizei length = -1;
	glGetShaderSource(shader, bufsize, &length, data.data);
	gl_close(env, &data);
	if (length_ref && length >= 0)
		(*env)->SetIntArrayRegion(env, length_ref, lengthOffset, 1, &length);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetShaderSource__IILjava_nio_IntBuffer_2B(JNIEnv *env, jclass class, jint shader, jint bufsize, jobject length_buf, jbyte source)
{
	gl_unsupported(env, "glGetShaderSource"); // a byte can't take a text
}

JNIEXPORT jstring JNICALL Java_android_opengl_GLES20_glGetShaderSource__I(JNIEnv *env, jclass class, jint shader)
{
	return get_text(env, shader, GL_SHADER_SOURCE_LENGTH, glGetShaderiv, glGetShaderSource);
}

JNIEXPORT jstring JNICALL Java_android_opengl_GLES20_glGetString(JNIEnv *env, jclass class, jint name)
{
	return utf8_to_jstring(env, (const char *)glGetString(name));
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetTexParameterfv__II_3FI(JNIEnv *env, jclass class, jint target, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLfloat), "params"))
		return;
	glGetTexParameterfv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetTexParameterfv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLfloat), "params"))
		return;
	glGetTexParameterfv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetTexParameteriv__II_3II(JNIEnv *env, jclass class, jint target, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLint), "params"))
		return;
	glGetTexParameteriv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetTexParameteriv__IILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLint), "params"))
		return;
	glGetTexParameteriv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetUniformfv__II_3FI(JNIEnv *env, jclass class, jint program, jint location, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLfloat), "params"))
		return;
	glGetUniformfv(program, location, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetUniformfv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint program, jint location, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLfloat), "params"))
		return;
	glGetUniformfv(program, location, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetUniformiv__II_3II(JNIEnv *env, jclass class, jint program, jint location, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLint), "params"))
		return;
	glGetUniformiv(program, location, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetUniformiv__IILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint program, jint location, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLint), "params"))
		return;
	glGetUniformiv(program, location, data.data);
	gl_close(env, &data);
}

JNIEXPORT jint JNICALL Java_android_opengl_GLES20_glGetUniformLocation(JNIEnv *env, jclass class, jint program, jstring name)
{
	if (!name) {
		gl_throw_illegal_argument(env, "name == null");
		return -1;
	}
	const char *chars = _CSTRING(name);
	if (!chars)
		return -1;
	jint location = glGetUniformLocation(program, chars);
	(*env)->ReleaseStringUTFChars(env, name, chars);
	return location;
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetVertexAttribfv__II_3FI(JNIEnv *env, jclass class, jint index, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, pname == GL_CURRENT_VERTEX_ATTRIB ? 4 : 1, sizeof(GLfloat), "params"))
		return;
	glGetVertexAttribfv(index, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetVertexAttribfv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint index, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, pname == GL_CURRENT_VERTEX_ATTRIB ? 4 : 1, sizeof(GLfloat), "params"))
		return;
	glGetVertexAttribfv(index, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetVertexAttribiv__II_3II(JNIEnv *env, jclass class, jint index, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, pname == GL_CURRENT_VERTEX_ATTRIB ? 4 : 1, sizeof(GLint), "params"))
		return;
	glGetVertexAttribiv(index, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glGetVertexAttribiv__IILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint index, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, pname == GL_CURRENT_VERTEX_ATTRIB ? 4 : 1, sizeof(GLint), "params"))
		return;
	glGetVertexAttribiv(index, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glHint(JNIEnv *env, jclass class, jint target, jint mode)
{
	glHint(target, mode);
}

JNIEXPORT jboolean JNICALL Java_android_opengl_GLES20_glIsBuffer(JNIEnv *env, jclass class, jint buffer)
{
	return glIsBuffer(buffer);
}

JNIEXPORT jboolean JNICALL Java_android_opengl_GLES20_glIsEnabled(JNIEnv *env, jclass class, jint cap)
{
	return glIsEnabled(cap);
}

JNIEXPORT jboolean JNICALL Java_android_opengl_GLES20_glIsFramebuffer(JNIEnv *env, jclass class, jint framebuffer)
{
	return glIsFramebuffer(framebuffer);
}

JNIEXPORT jboolean JNICALL Java_android_opengl_GLES20_glIsProgram(JNIEnv *env, jclass class, jint program)
{
	return glIsProgram(program);
}

JNIEXPORT jboolean JNICALL Java_android_opengl_GLES20_glIsRenderbuffer(JNIEnv *env, jclass class, jint renderbuffer)
{
	return glIsRenderbuffer(renderbuffer);
}

JNIEXPORT jboolean JNICALL Java_android_opengl_GLES20_glIsShader(JNIEnv *env, jclass class, jint shader)
{
	return glIsShader(shader);
}

JNIEXPORT jboolean JNICALL Java_android_opengl_GLES20_glIsTexture(JNIEnv *env, jclass class, jint texture)
{
	return glIsTexture(texture);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glLineWidth(JNIEnv *env, jclass class, jfloat width)
{
	glLineWidth(width);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glLinkProgram(JNIEnv *env, jclass class, jint program)
{
	glLinkProgram(program);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glPixelStorei(JNIEnv *env, jclass class, jint pname, jint param)
{
	glPixelStorei(pname, param);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glPolygonOffset(JNIEnv *env, jclass class, jfloat factor, jfloat units)
{
	glPolygonOffset(factor, units);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glReadPixels(JNIEnv *env, jclass class, jint x, jint y, jint width, jint height, jint format, jint type, jobject pixels_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, pixels_buf, 0, 1, "pixels"))
		return;
	glReadPixels(x, y, width, height, format, type, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glReleaseShaderCompiler(JNIEnv *env, jclass class)
{
	glReleaseShaderCompiler();
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glRenderbufferStorage(JNIEnv *env, jclass class, jint target, jint internalformat, jint width, jint height)
{
	glRenderbufferStorage(target, internalformat, width, height);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glSampleCoverage(JNIEnv *env, jclass class, jfloat value, jboolean invert)
{
	glSampleCoverage(value, invert);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glScissor(JNIEnv *env, jclass class, jint x, jint y, jint width, jint height)
{
	glScissor(x, y, width, height);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glShaderBinary__I_3IIILjava_nio_Buffer_2I(JNIEnv *env, jclass class, jint n, jintArray shaders_ref, jint offset, jint binaryformat, jobject binary_buf, jint length)
{
	if (!gl_check_array(env, shaders_ref, offset, n, "shaders") || !gl_check_buffer(env, binary_buf, length, 1, "binary"))
		return;
	GLuint *shaders = calloc(n > 0 ? n : 1, sizeof(*shaders));
	if (!shaders)
		return;
	if (n > 0)
		(*env)->GetIntArrayRegion(env, shaders_ref, offset, n, (jint *)shaders);
	shader_binary(env, n, shaders, binaryformat, binary_buf, length);
	free(shaders);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glShaderBinary__ILjava_nio_IntBuffer_2ILjava_nio_Buffer_2I(JNIEnv *env, jclass class, jint n, jobject shaders_buf, jint binaryformat, jobject binary_buf, jint length)
{
	if (!gl_check_buffer(env, binary_buf, length, 1, "binary"))
		return;
	struct gl_data data;
	if (!gl_open_buffer(env, &data, shaders_buf, n, sizeof(GLuint), "shaders"))
		return;
	GLuint *shaders = calloc(n > 0 ? n : 1, sizeof(*shaders));
	if (shaders && n > 0)
		memcpy(shaders, data.data, n * sizeof(*shaders));
	gl_close(env, &data);
	if (!shaders)
		return;
	shader_binary(env, n, shaders, binaryformat, binary_buf, length);
	free(shaders);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glShaderSource(JNIEnv *env, jclass class, jint shader, jstring string)
{
	if (!string) {
		gl_throw_illegal_argument(env, "string == null");
		return;
	}
	char *source = jstring_to_utf8(env, string);
	if (!source)
		return;
	glShaderSource(shader, 1, (const GLchar *const *)&source, NULL);
	free(source);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glStencilFunc(JNIEnv *env, jclass class, jint func, jint ref, jint mask)
{
	glStencilFunc(func, ref, mask);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glStencilFuncSeparate(JNIEnv *env, jclass class, jint face, jint func, jint ref, jint mask)
{
	glStencilFuncSeparate(face, func, ref, mask);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glStencilMask(JNIEnv *env, jclass class, jint mask)
{
	glStencilMask(mask);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glStencilMaskSeparate(JNIEnv *env, jclass class, jint face, jint mask)
{
	glStencilMaskSeparate(face, mask);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glStencilOp(JNIEnv *env, jclass class, jint fail, jint zfail, jint zpass)
{
	glStencilOp(fail, zfail, zpass);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glStencilOpSeparate(JNIEnv *env, jclass class, jint face, jint fail, jint zfail, jint zpass)
{
	glStencilOpSeparate(face, fail, zfail, zpass);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glTexImage2D(JNIEnv *env, jclass class, jint target, jint level, jint internalformat, jint width, jint height, jint border, jint format, jint type, jobject pixels_buf)
{
	struct gl_data data = {0};
	if (pixels_buf && !gl_open_buffer(env, &data, pixels_buf, 0, 1, "pixels"))
		return;
	glTexImage2D(target, level, internalformat, width, height, border, format, type, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glTexParameterf(JNIEnv *env, jclass class, jint target, jint pname, jfloat param)
{
	glTexParameterf(target, pname, param);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glTexParameterfv__II_3FI(JNIEnv *env, jclass class, jint target, jint pname, jfloatArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLfloat), "params"))
		return;
	glTexParameterfv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glTexParameterfv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLfloat), "params"))
		return;
	glTexParameterfv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glTexParameteri(JNIEnv *env, jclass class, jint target, jint pname, jint param)
{
	glTexParameteri(target, pname, param);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glTexParameteriv__II_3II(JNIEnv *env, jclass class, jint target, jint pname, jintArray params_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, params_ref, offset, 1, sizeof(GLint), "params"))
		return;
	glTexParameteriv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glTexParameteriv__IILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint target, jint pname, jobject params_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, params_buf, 1, sizeof(GLint), "params"))
		return;
	glTexParameteriv(target, pname, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glTexSubImage2D(JNIEnv *env, jclass class, jint target, jint level, jint xoffset, jint yoffset, jint width, jint height, jint format, jint type, jobject pixels_buf)
{
	struct gl_data data = {0};
	if (pixels_buf && !gl_open_buffer(env, &data, pixels_buf, 0, 1, "pixels"))
		return;
	glTexSubImage2D(target, level, xoffset, yoffset, width, height, format, type, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform1f(JNIEnv *env, jclass class, jint location, jfloat x)
{
	glUniform1f(location, x);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform1fv__II_3FI(JNIEnv *env, jclass class, jint location, jint count, jfloatArray v_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, v_ref, offset, count, sizeof(GLfloat), "v"))
		return;
	glUniform1fv(location, count, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform1fv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint location, jint count, jobject v_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, v_buf, count, sizeof(GLfloat), "v"))
		return;
	glUniform1fv(location, count, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform1i(JNIEnv *env, jclass class, jint location, jint x)
{
	glUniform1i(location, x);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform1iv__II_3II(JNIEnv *env, jclass class, jint location, jint count, jintArray v_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, v_ref, offset, count, sizeof(GLint), "v"))
		return;
	glUniform1iv(location, count, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform1iv__IILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint location, jint count, jobject v_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, v_buf, count, sizeof(GLint), "v"))
		return;
	glUniform1iv(location, count, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform2f(JNIEnv *env, jclass class, jint location, jfloat x, jfloat y)
{
	glUniform2f(location, x, y);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform2fv__II_3FI(JNIEnv *env, jclass class, jint location, jint count, jfloatArray v_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, v_ref, offset, count * 2LL, sizeof(GLfloat), "v"))
		return;
	glUniform2fv(location, count, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform2fv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint location, jint count, jobject v_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, v_buf, count * 2LL, sizeof(GLfloat), "v"))
		return;
	glUniform2fv(location, count, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform2i(JNIEnv *env, jclass class, jint location, jint x, jint y)
{
	glUniform2i(location, x, y);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform2iv__II_3II(JNIEnv *env, jclass class, jint location, jint count, jintArray v_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, v_ref, offset, count * 2LL, sizeof(GLint), "v"))
		return;
	glUniform2iv(location, count, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform2iv__IILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint location, jint count, jobject v_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, v_buf, count * 2LL, sizeof(GLint), "v"))
		return;
	glUniform2iv(location, count, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform3f(JNIEnv *env, jclass class, jint location, jfloat x, jfloat y, jfloat z)
{
	glUniform3f(location, x, y, z);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform3fv__II_3FI(JNIEnv *env, jclass class, jint location, jint count, jfloatArray v_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, v_ref, offset, count * 3LL, sizeof(GLfloat), "v"))
		return;
	glUniform3fv(location, count, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform3fv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint location, jint count, jobject v_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, v_buf, count * 3LL, sizeof(GLfloat), "v"))
		return;
	glUniform3fv(location, count, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform3i(JNIEnv *env, jclass class, jint location, jint x, jint y, jint z)
{
	glUniform3i(location, x, y, z);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform3iv__II_3II(JNIEnv *env, jclass class, jint location, jint count, jintArray v_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, v_ref, offset, count * 3LL, sizeof(GLint), "v"))
		return;
	glUniform3iv(location, count, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform3iv__IILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint location, jint count, jobject v_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, v_buf, count * 3LL, sizeof(GLint), "v"))
		return;
	glUniform3iv(location, count, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform4f(JNIEnv *env, jclass class, jint location, jfloat x, jfloat y, jfloat z, jfloat w)
{
	glUniform4f(location, x, y, z, w);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform4fv__II_3FI(JNIEnv *env, jclass class, jint location, jint count, jfloatArray v_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, v_ref, offset, count * 4LL, sizeof(GLfloat), "v"))
		return;
	glUniform4fv(location, count, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform4fv__IILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint location, jint count, jobject v_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, v_buf, count * 4LL, sizeof(GLfloat), "v"))
		return;
	glUniform4fv(location, count, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform4i(JNIEnv *env, jclass class, jint location, jint x, jint y, jint z, jint w)
{
	glUniform4i(location, x, y, z, w);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform4iv__II_3II(JNIEnv *env, jclass class, jint location, jint count, jintArray v_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, v_ref, offset, count * 4LL, sizeof(GLint), "v"))
		return;
	glUniform4iv(location, count, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniform4iv__IILjava_nio_IntBuffer_2(JNIEnv *env, jclass class, jint location, jint count, jobject v_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, v_buf, count * 4LL, sizeof(GLint), "v"))
		return;
	glUniform4iv(location, count, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniformMatrix2fv__IIZ_3FI(JNIEnv *env, jclass class, jint location, jint count, jboolean transpose, jfloatArray value_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, value_ref, offset, count * 4LL, sizeof(GLfloat), "value"))
		return;
	glUniformMatrix2fv(location, count, transpose, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniformMatrix2fv__IIZLjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint location, jint count, jboolean transpose, jobject value_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, value_buf, count * 4LL, sizeof(GLfloat), "value"))
		return;
	glUniformMatrix2fv(location, count, transpose, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniformMatrix3fv__IIZ_3FI(JNIEnv *env, jclass class, jint location, jint count, jboolean transpose, jfloatArray value_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, value_ref, offset, count * 9LL, sizeof(GLfloat), "value"))
		return;
	glUniformMatrix3fv(location, count, transpose, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniformMatrix3fv__IIZLjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint location, jint count, jboolean transpose, jobject value_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, value_buf, count * 9LL, sizeof(GLfloat), "value"))
		return;
	glUniformMatrix3fv(location, count, transpose, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniformMatrix4fv__IIZ_3FI(JNIEnv *env, jclass class, jint location, jint count, jboolean transpose, jfloatArray value_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, value_ref, offset, count * 16LL, sizeof(GLfloat), "value"))
		return;
	glUniformMatrix4fv(location, count, transpose, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUniformMatrix4fv__IIZLjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint location, jint count, jboolean transpose, jobject value_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, value_buf, count * 16LL, sizeof(GLfloat), "value"))
		return;
	glUniformMatrix4fv(location, count, transpose, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glUseProgram(JNIEnv *env, jclass class, jint program)
{
	glUseProgram(program);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glValidateProgram(JNIEnv *env, jclass class, jint program)
{
	glValidateProgram(program);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glVertexAttrib1f(JNIEnv *env, jclass class, jint indx, jfloat x)
{
	glVertexAttrib1f(indx, x);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glVertexAttrib1fv__I_3FI(JNIEnv *env, jclass class, jint indx, jfloatArray values_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, values_ref, offset, 1, sizeof(GLfloat), "values"))
		return;
	glVertexAttrib1fv(indx, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glVertexAttrib1fv__ILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint indx, jobject values_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, values_buf, 1, sizeof(GLfloat), "values"))
		return;
	glVertexAttrib1fv(indx, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glVertexAttrib2f(JNIEnv *env, jclass class, jint indx, jfloat x, jfloat y)
{
	glVertexAttrib2f(indx, x, y);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glVertexAttrib2fv__I_3FI(JNIEnv *env, jclass class, jint indx, jfloatArray values_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, values_ref, offset, 2, sizeof(GLfloat), "values"))
		return;
	glVertexAttrib2fv(indx, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glVertexAttrib2fv__ILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint indx, jobject values_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, values_buf, 2, sizeof(GLfloat), "values"))
		return;
	glVertexAttrib2fv(indx, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glVertexAttrib3f(JNIEnv *env, jclass class, jint indx, jfloat x, jfloat y, jfloat z)
{
	glVertexAttrib3f(indx, x, y, z);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glVertexAttrib3fv__I_3FI(JNIEnv *env, jclass class, jint indx, jfloatArray values_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, values_ref, offset, 3, sizeof(GLfloat), "values"))
		return;
	glVertexAttrib3fv(indx, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glVertexAttrib3fv__ILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint indx, jobject values_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, values_buf, 3, sizeof(GLfloat), "values"))
		return;
	glVertexAttrib3fv(indx, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glVertexAttrib4f(JNIEnv *env, jclass class, jint indx, jfloat x, jfloat y, jfloat z, jfloat w)
{
	glVertexAttrib4f(indx, x, y, z, w);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glVertexAttrib4fv__I_3FI(JNIEnv *env, jclass class, jint indx, jfloatArray values_ref, jint offset)
{
	struct gl_data data = {0};
	if (!gl_open_array(env, &data, values_ref, offset, 4, sizeof(GLfloat), "values"))
		return;
	glVertexAttrib4fv(indx, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glVertexAttrib4fv__ILjava_nio_FloatBuffer_2(JNIEnv *env, jclass class, jint indx, jobject values_buf)
{
	struct gl_data data = {0};
	if (!gl_open_buffer(env, &data, values_buf, 4, sizeof(GLfloat), "values"))
		return;
	glVertexAttrib4fv(indx, data.data);
	gl_close(env, &data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glVertexAttribPointer(JNIEnv *env, jclass class, jint indx, jint size, jint type, jboolean normalized, jint stride, jint offset)
{
	glVertexAttribPointer(indx, size, type, normalized, stride, _PTR(offset));
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glVertexAttribPointerBounds(JNIEnv *env, jclass class, jint indx, jint size, jint type, jboolean normalized, jint stride, jobject ptr_buf, jint remaining)
{
	struct gl_data data;
	if (!gl_open_direct(env, &data, ptr_buf))
		return;
	glVertexAttribPointer(indx, size, type, normalized, stride, data.data);
}

JNIEXPORT void JNICALL Java_android_opengl_GLES20_glViewport(JNIEnv *env, jclass class, jint x, jint y, jint width, jint height)
{
	glViewport(x, y, width, height);
}

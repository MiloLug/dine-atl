/*
 * Portions Copyright (C) 2007 The Android Open Source Project, from
 * core/jni/android/opengl/util.cpp at android-17.0.0_r2,
 * Apache License 2.0; see licensing/AOSP.md.
 */
#include <GLES3/gl3.h>
#include <stdbool.h>
#include <stdlib.h>

#include "defines.h"
#include "jni_calls.h"
#include "src/libandroid/bitmap.h"
#include "src/shared/bitmap.h"

#include "generated_headers/android_opengl_GLUtils.h"

static bool is_accepted(int32_t bitmap_format, int internal_format, int type)
{
	switch (bitmap_format) {
		case ANDROID_BITMAP_FORMAT_RGBA_8888:
			return type == GL_UNSIGNED_BYTE && (internal_format == GL_RGBA || internal_format == GL_SRGB8_ALPHA8);
		case ANDROID_BITMAP_FORMAT_A_8:
			return type == GL_UNSIGNED_BYTE && internal_format == GL_ALPHA;
		case ANDROID_BITMAP_FORMAT_RGBA_4444:
			return type == GL_UNSIGNED_SHORT_4_4_4_4 && internal_format == GL_RGBA;
		case ANDROID_BITMAP_FORMAT_RGB_565:
			return type == GL_UNSIGNED_SHORT_5_6_5 && internal_format == GL_RGB;
		case ANDROID_BITMAP_FORMAT_RGBA_F16:
			return type == GL_HALF_FLOAT && internal_format == GL_RGBA16F;
		default:
			return false;
	}
}

static int pixel_format_of(int internal_format)
{
	return internal_format == GL_RGBA16F || internal_format == GL_SRGB8_ALPHA8 ? GL_RGBA : internal_format;
}

static int internal_format_of(int32_t bitmap_format)
{
	switch (bitmap_format) {
		case ANDROID_BITMAP_FORMAT_A_8:
			return GL_ALPHA;
		case ANDROID_BITMAP_FORMAT_RGBA_4444:
		case ANDROID_BITMAP_FORMAT_RGBA_8888:
			return GL_RGBA;
		case ANDROID_BITMAP_FORMAT_RGB_565:
			return GL_RGB;
		case ANDROID_BITMAP_FORMAT_RGBA_F16:
			return GL_RGBA16F;
		default:
			return -1;
	}
}

static int type_of(int32_t bitmap_format)
{
	switch (bitmap_format) {
		case ANDROID_BITMAP_FORMAT_A_8:
		case ANDROID_BITMAP_FORMAT_RGBA_8888:
			return GL_UNSIGNED_BYTE;
		case ANDROID_BITMAP_FORMAT_RGBA_4444:
			return GL_UNSIGNED_SHORT_4_4_4_4;
		case ANDROID_BITMAP_FORMAT_RGB_565:
			return GL_UNSIGNED_SHORT_5_6_5;
		case ANDROID_BITMAP_FORMAT_RGBA_F16:
			return GL_HALF_FLOAT;
		default:
			return -1;
	}
}

static AndroidBitmapInfo info_of(JNIEnv *env, jobject bitmap)
{
	AndroidBitmapInfo info = {0};
	AndroidBitmap_getInfo(env, bitmap, &info);
	return info;
}

// a copy: an unlock would write the pixels back and give the bitmap a new generation; NULL without pixels
static uint8_t *copy_pixels(JNIEnv *env, jobject bitmap, const AndroidBitmapInfo *info)
{
	const struct gfx_bitmap *source = _PTR(jc_Bitmap_getNativeInstance(env, bitmap));
	if (!source || source->config == GFX_BITMAP_HARDWARE)
		return NULL;
	uint8_t *pixels = malloc((size_t)info->stride * info->height);
	if (pixels)
		bitmap_pack(source, pixels, info->stride);
	return pixels;
}

JNIEXPORT jint JNICALL Java_android_opengl_GLUtils_native_1getInternalFormat(JNIEnv *env, jclass class, jobject bitmap)
{
	return internal_format_of(info_of(env, bitmap).format);
}

JNIEXPORT jint JNICALL Java_android_opengl_GLUtils_native_1getType(JNIEnv *env, jclass class, jobject bitmap)
{
	return type_of(info_of(env, bitmap).format);
}

JNIEXPORT jint JNICALL Java_android_opengl_GLUtils_native_1texImage2D(JNIEnv *env, jclass class, jint target, jint level, jint internal_format, jobject bitmap, jint type, jint border)
{
	AndroidBitmapInfo info = info_of(env, bitmap);
	if (internal_format < 0)
		internal_format = internal_format_of(info.format);
	if (type < 0)
		type = type_of(info.format);
	uint8_t *pixels = is_accepted(info.format, internal_format, type) ? copy_pixels(env, bitmap, &info) : NULL;
	if (!pixels)
		return -1;
	glTexImage2D(target, level, internal_format, info.width, info.height, border, pixel_format_of(internal_format), type, pixels);
	free(pixels);
	return 0;
}

JNIEXPORT jint JNICALL Java_android_opengl_GLUtils_native_1texSubImage2D(JNIEnv *env, jclass class, jint target, jint level, jint xoffset, jint yoffset, jobject bitmap, jint format, jint type)
{
	AndroidBitmapInfo info = info_of(env, bitmap);
	int internal_format = internal_format_of(info.format);
	if (format < 0)
		format = pixel_format_of(internal_format);
	uint8_t *pixels = is_accepted(info.format, internal_format, type) ? copy_pixels(env, bitmap, &info) : NULL;
	if (!pixels)
		return -1;
	glTexSubImage2D(target, level, xoffset, yoffset, info.width, info.height, format, type, pixels);
	free(pixels);
	return 0;
}

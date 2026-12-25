/* SPDX-License-Identifier: MIT */
#include <stddef.h>
#include <stdlib.h>

#include "../api-impl-jni/defines.h"
#include "bitmap.h"
#include "jni_calls.h"
#include "src/shared/bitmap.h"

#define DATASPACE_SRGB 142671872 // android/data_space.h's ADATASPACE_SRGB

/* Bitmap.bytes is the address of pixels while they are locked. The reference keeps the bitmap's own
 * words for the unlock when Java recycles the bitmap meanwhile. */
struct lock {
	struct gfx_bitmap *bitmap;
	int row_bytes;
	int count;
	_Alignas(16) uint8_t pixels[];
};

static struct lock *lock_of(JNIEnv *env, jobject bitmap)
{
	uint8_t *pixels = _PTR(jc_get_Bitmap_bytes(env, bitmap));
	return pixels ? (struct lock *)(pixels - offsetof(struct lock, pixels)) : NULL;
}

int AndroidBitmap_getInfo(JNIEnv *env, jobject bitmap, AndroidBitmapInfo *info)
{
	if (!env || !bitmap)
		return ANDROID_BITMAP_RESULT_BAD_PARAMETER;
	if (!info)
		return ANDROID_BITMAP_RESULT_SUCCESS;
	jobject config = jc_get_Bitmap_config(env, bitmap);
	info->width = jc_get_Bitmap_width(env, bitmap);
	info->height = jc_get_Bitmap_height(env, bitmap);
	info->stride = jc_get_Bitmap_stride(env, bitmap);
	info->format = jc_get_Bitmap_Config_android_memory_format(env, config);
	info->flags = info->format == ANDROID_BITMAP_FORMAT_RGB_565 ? ANDROID_BITMAP_FLAGS_ALPHA_OPAQUE : ANDROID_BITMAP_FLAGS_ALPHA_PREMUL;
	const struct gfx_bitmap *pixels = _PTR(jc_Bitmap_getNativeInstance(env, bitmap));
	if (pixels && pixels->config == GFX_BITMAP_HARDWARE)
		info->flags |= ANDROID_BITMAP_FLAGS_IS_HARDWARE;
	(*env)->DeleteLocalRef(env, config);
	return ANDROID_BITMAP_RESULT_SUCCESS;
}

int32_t AndroidBitmap_getDataSpace(JNIEnv *env, jobject bitmap)
{
	return env && bitmap ? DATASPACE_SRGB : 0;
}

int AndroidBitmap_lockPixels(JNIEnv *env, jobject bitmap, void **pixels)
{
	if (!env || !bitmap)
		return ANDROID_BITMAP_RESULT_BAD_PARAMETER;
	struct gfx_bitmap *source = _PTR(jc_Bitmap_getNativeInstance(env, bitmap));
	if (!source || source->config == GFX_BITMAP_HARDWARE)
		return ANDROID_BITMAP_RESULT_JNI_EXCEPTION;
	struct lock *lock = lock_of(env, bitmap);
	if (!lock) {
		int row_bytes = jc_get_Bitmap_stride(env, bitmap);
		lock = malloc(sizeof(*lock) + (size_t)row_bytes * source->height);
		if (!lock)
			return ANDROID_BITMAP_RESULT_ALLOCATION_FAILED;
		gfx_bitmap_ref(source);
		lock->bitmap = source;
		lock->row_bytes = row_bytes;
		lock->count = 0;
		bitmap_pack(source, lock->pixels, row_bytes);
		jc_set_Bitmap_bytes(env, bitmap, _INTPTR(lock->pixels));
	}
	lock->count++;
	if (pixels)
		*pixels = lock->pixels;
	return ANDROID_BITMAP_RESULT_SUCCESS;
}

int AndroidBitmap_unlockPixels(JNIEnv *env, jobject bitmap)
{
	if (!env || !bitmap)
		return ANDROID_BITMAP_RESULT_BAD_PARAMETER;
	struct lock *lock = lock_of(env, bitmap);
	if (!lock)
		return ANDROID_BITMAP_RESULT_JNI_EXCEPTION;
	bitmap_unpack(lock->bitmap, lock->pixels, lock->row_bytes);
	if (--lock->count)
		return ANDROID_BITMAP_RESULT_SUCCESS;
	jc_set_Bitmap_bytes(env, bitmap, 0);
	gfx_bitmap_unref(lock->bitmap);
	free(lock);
	return ANDROID_BITMAP_RESULT_SUCCESS;
}

// the formats Android compresses, less RGBA_1010102, which no bitmap here has
static bool config_of_format(int32_t format, enum gfx_bitmap_config *config)
{
	switch (format) {
		case ANDROID_BITMAP_FORMAT_RGBA_8888:
			*config = GFX_BITMAP_ARGB_8888;
			return true;
		case ANDROID_BITMAP_FORMAT_RGB_565:
			*config = GFX_BITMAP_RGB_565;
			return true;
		case ANDROID_BITMAP_FORMAT_RGBA_F16:
			*config = GFX_BITMAP_RGBA_F16;
			return true;
		default:
			return false;
	}
}

// PNG only: the gfx slot has no other encoder
int AndroidBitmap_compress(const AndroidBitmapInfo *info, int32_t dataspace, const void *pixels, int32_t format,
                           int32_t quality, void *context, AndroidBitmap_CompressWriteFunc fn)
{
	enum gfx_bitmap_config config;
	if (!info || !pixels || !fn || !info->width || !info->height || quality < 0 || quality > 100 || !config_of_format(info->format, &config) ||
	    info->stride < (uint64_t)info->width * bitmap_bytes_per_pixel(config))
		return ANDROID_BITMAP_RESULT_BAD_PARAMETER;
	bool unpremultiplied = (info->flags & ANDROID_BITMAP_FLAGS_ALPHA_MASK) == ANDROID_BITMAP_FLAGS_ALPHA_UNPREMUL;
	if (format != ANDROID_BITMAP_COMPRESS_FORMAT_PNG || dataspace != DATASPACE_SRGB || unpremultiplied)
		return ANDROID_BITMAP_RESULT_JNI_EXCEPTION;
	struct gfx_bitmap *bitmap = gfx_bitmap_new(info->width, info->height, config);
	bitmap_unpack(bitmap, pixels, info->stride);
	size_t size;
	void *png = gfx_bitmap_encode_png(bitmap, &size);
	gfx_bitmap_unref(bitmap);
	bool written = png && fn(context, png, size);
	free(png);
	return written ? ANDROID_BITMAP_RESULT_SUCCESS : ANDROID_BITMAP_RESULT_JNI_EXCEPTION;
}

// no bitmap has one
int AndroidBitmap_getHardwareBuffer(JNIEnv *env, jobject bitmap, AHardwareBuffer **buffer)
{
	return ANDROID_BITMAP_RESULT_BAD_PARAMETER;
}

#include <jni.h>
#include <stdio.h>
#include <stdlib.h>

// FIXME: put the header in a common place
#include "../api-impl-jni/defines.h"
#include "jni_calls.h"
#include "../shared/bitmap.h"
#include "bitmap.h"

#define ANDROID_BITMAP_RESULT_SUCCESS 0
#define ANDROID_BITMAP_RESULT_JNI_EXCEPTION -2

/* app threads that never return to Java keep every local ref they make */
static int config_format(JNIEnv *env, jobject bitmap)
{
	jobject config = jc_get_Bitmap_config(env, bitmap);
	int value = jc_get_Bitmap_Config_android_memory_format(env, config);
	(*env)->DeleteLocalRef(env, config);
	return value;
}

static struct gfx_bitmap *native_of(JNIEnv *env, jobject bitmap)
{
	return _PTR(jc_Bitmap_getNativeInstance(env, bitmap));
}

int AndroidBitmap_getInfo(JNIEnv *env, jobject bitmap, struct AndroidBitmapInfo *info)
{
	info->width = jc_get_Bitmap_width(env, bitmap);
	info->height = jc_get_Bitmap_height(env, bitmap);
	info->stride = jc_get_Bitmap_stride(env, bitmap);
	info->format = config_format(env, bitmap);
	return ANDROID_BITMAP_RESULT_SUCCESS;
}

// a copy in the config's NDK format until unlockPixels writes it back
int AndroidBitmap_lockPixels(JNIEnv *env, jobject bitmap, void **pixels)
{
	struct gfx_bitmap *native = native_of(env, bitmap);
	if (!native) // recycled
		return ANDROID_BITMAP_RESULT_JNI_EXCEPTION;
	int stride = jc_get_Bitmap_stride(env, bitmap);
	uint8_t *buffer = malloc((size_t)stride * native->height);
	bitmap_pack(native, buffer, stride);
	jc_set_Bitmap_bytes(env, bitmap, _INTPTR(buffer));
	*pixels = buffer;
	return ANDROID_BITMAP_RESULT_SUCCESS;
}

int AndroidBitmap_unlockPixels(JNIEnv *env, jobject bitmap)
{
	uint8_t *buffer = _PTR(jc_get_Bitmap_bytes(env, bitmap));
	if (!buffer) {
		fprintf(stderr, "AndroidBitmap_unlockPixels: no pixels; was AndroidBitmap_lockPixels called?\n");
		return -1; // ANDROID_BITMAP_RESULT_BAD_PARAMETER
	}
	struct gfx_bitmap *native = native_of(env, bitmap);
	if (native) // else recycled while locked
		bitmap_unpack(native, buffer, jc_get_Bitmap_stride(env, bitmap));
	free(buffer);
	jc_set_Bitmap_bytes(env, bitmap, 0);
	return native ? ANDROID_BITMAP_RESULT_SUCCESS : ANDROID_BITMAP_RESULT_JNI_EXCEPTION;
}

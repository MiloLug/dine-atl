/* SPDX-License-Identifier: MIT */
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_app_WallpaperManager.h"
#include "src/slots/gfx.h"

#include "system_hooks.h"

JNIEXPORT jboolean JNICALL Java_android_app_WallpaperManager_nativeAllowed(JNIEnv *env, jclass class)
{
	return atl_system_wallpaper_allowed();
}

JNIEXPORT void JNICALL Java_android_app_WallpaperManager_nativeSetBitmap(JNIEnv *env, jclass class, jlong bitmap)
{
	size_t len;
	void *png = gfx_bitmap_encode_png(_PTR(bitmap), &len);
	if (!png)
		return;
	atl_system_wallpaper_set_png(png, len);
	free(png);
}

#ifdef ATL_TEST_HOOKS
JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_setWallpaper(JNIEnv *env, jclass class, jboolean test)
{
	atl_test_system_set_wallpaper(test);
}

JNIEXPORT jbyteArray JNICALL Java_android_atl_ATLTestHooks_wallpaperPng(JNIEnv *env, jclass class)
{
	size_t len;
	void *png = atl_test_system_wallpaper_png(&len);
	if (!png)
		return NULL;
	jbyteArray array = (*env)->NewByteArray(env, len);
	if (array)
		(*env)->SetByteArrayRegion(env, array, 0, len, png);
	free(png);
	return array;
}
#endif

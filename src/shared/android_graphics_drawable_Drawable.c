/* SPDX-License-Identifier: MIT */
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_graphics_drawable_Drawable.h"
#include "src/slots/gfx.h"

#include "jni_calls.h"
#include "paint.h"

// 0: a class without a draw() of its own supplies its handle itself
JNIEXPORT jlong JNICALL Java_android_graphics_drawable_Drawable_native_1constructor(JNIEnv *env, jobject this)
{
	if (!jc_overrides(env, this, JC_Drawable_draw))
		return 0;
	return _INTPTR(gfx_drawable_new((struct atl_ref *)_WEAK_REF(this)));
}

JNIEXPORT void JNICALL Java_android_graphics_drawable_Drawable_native_1ref(JNIEnv *env, jobject this, jlong drawable)
{
	gfx_drawable_ref(_PTR(drawable));
}

JNIEXPORT void JNICALL Java_android_graphics_drawable_Drawable_native_1unref(JNIEnv *env, jobject this, jlong drawable)
{
	gfx_drawable_unref(_PTR(drawable));
}

JNIEXPORT void JNICALL Java_android_graphics_drawable_Drawable_native_1invalidate(JNIEnv *env, jobject this, jlong drawable)
{
	if (drawable)
		gfx_drawable_invalidate(_PTR(drawable));
}

JNIEXPORT void JNICALL Java_android_graphics_drawable_Drawable_native_1setColorFilter(JNIEnv *env, jclass class, jlong drawable, jint mode, jint color, jfloatArray matrix)
{
	struct gfx_color_filter filter = atl_color_filter(env, mode, color, matrix);
	gfx_drawable_set_color_filter(_PTR(drawable), &filter);
}

JNIEXPORT void JNICALL Java_android_graphics_drawable_Drawable_native_1setFilterBitmap(JNIEnv *env, jclass class, jlong drawable, jboolean filter)
{
	if (drawable)
		gfx_drawable_set_filter_bitmap(_PTR(drawable), filter);
}

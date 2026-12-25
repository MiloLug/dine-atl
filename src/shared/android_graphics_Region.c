/* SPDX-License-Identifier: MIT */
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "jni_calls.h"
#include "src/api-impl-jni/generated_headers/android_graphics_Region.h"

#include "region.h"

#define R(name) JNICALL Java_android_graphics_Region_##name

JNIEXPORT jlong R(nativeConstructor)(JNIEnv *env, jclass class)
{
	return _INTPTR(region_new());
}

JNIEXPORT void R(nativeDestructor)(JNIEnv *env, jclass class, jlong region)
{
	if (region)
		region_free(_PTR(region));
}

JNIEXPORT void R(nativeSetRegion)(JNIEnv *env, jclass class, jlong dst, jlong src)
{
	if (dst != src)
		region_set(_PTR(dst), _PTR(src));
}

JNIEXPORT jboolean R(nativeSetRect)(JNIEnv *env, jclass class, jlong region, jint left, jint top, jint right, jint bottom)
{
	region_set_rect(_PTR(region), left, top, right, bottom);
	return !region_is_empty(_PTR(region));
}

JNIEXPORT jboolean R(nativeSetPath)(JNIEnv *env, jclass class, jlong region, jlong path, jlong clip, jboolean even_odd, jboolean inverse)
{
	region_set_path(_PTR(region), _PTR(path), _PTR(clip), even_odd, inverse);
	return !region_is_empty(_PTR(region));
}

JNIEXPORT jboolean R(nativeOp)(JNIEnv *env, jclass class, jlong dst, jlong a, jlong b, jint op)
{
	region_op(_PTR(dst), _PTR(a), _PTR(b), op);
	return !region_is_empty(_PTR(dst));
}

JNIEXPORT void R(nativeTranslate)(JNIEnv *env, jclass class, jlong region, jint dx, jint dy)
{
	region_translate(_PTR(region), dx, dy);
}

JNIEXPORT void R(nativeScale)(JNIEnv *env, jclass class, jlong dst, jlong src, jfloat scale)
{
	region_scale(_PTR(dst), _PTR(src), scale);
}

JNIEXPORT jint R(nativeRectCount)(JNIEnv *env, jclass class, jlong region)
{
	return region_rect_count(_PTR(region));
}

// left, top, right and bottom of each rect
JNIEXPORT jintArray R(nativeGetRects)(JNIEnv *env, jclass class, jlong region)
{
	size_t n = region_rect_count(_PTR(region)), band = 0;
	jintArray array = (*env)->NewIntArray(env, n * 4);
	jint *values = array && n ? malloc(n * 4 * sizeof(*values)) : NULL;
	if (!values)
		return array;
	for (size_t i = 0; i < n; i++) {
		struct region_rect r = region_rect_at(_PTR(region), i, &band);
		jint *v = &values[i * 4];
		v[0] = r.left, v[1] = r.top, v[2] = r.right, v[3] = r.bottom;
	}
	(*env)->SetIntArrayRegion(env, array, 0, n * 4, values);
	free(values);
	return array;
}

JNIEXPORT jboolean R(nativeGetBounds)(JNIEnv *env, jclass class, jlong region, jobject rect)
{
	struct region_rect bounds = region_bounds(_PTR(region));
	jc_set_Rect_left(env, rect, bounds.left);
	jc_set_Rect_top(env, rect, bounds.top);
	jc_set_Rect_right(env, rect, bounds.right);
	jc_set_Rect_bottom(env, rect, bounds.bottom);
	return !region_is_empty(_PTR(region));
}

JNIEXPORT jboolean R(nativeContains)(JNIEnv *env, jclass class, jlong region, jint x, jint y)
{
	return region_contains(_PTR(region), x, y);
}

JNIEXPORT jboolean R(nativeContainsRect)(JNIEnv *env, jclass class, jlong region, jint left, jint top, jint right, jint bottom)
{
	return region_contains_rect(_PTR(region), left, top, right, bottom);
}

JNIEXPORT jboolean R(nativeIntersectsRect)(JNIEnv *env, jclass class, jlong region, jint left, jint top, jint right, jint bottom)
{
	return region_intersects_rect(_PTR(region), left, top, right, bottom);
}

JNIEXPORT jboolean R(nativeEquals)(JNIEnv *env, jclass class, jlong a, jlong b)
{
	return region_equal(_PTR(a), _PTR(b));
}

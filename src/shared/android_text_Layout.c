/* SPDX-License-Identifier: MIT */
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_text_Layout.h"
#include "src/slots/gfx.h"

static uint16_t *copy_units(JNIEnv *env, jstring text, jsize *len)
{
	*len = (*env)->GetStringLength(env, text);
	uint16_t *units = malloc((*len ?: 1) * sizeof(*units));
	(*env)->GetStringRegion(env, text, 0, *len, units);
	return units;
}

JNIEXPORT jfloatArray JNICALL Java_android_text_Layout_nativeCarets(JNIEnv *env, jclass clazz, jlong paint, jstring text)
{
	jsize len;
	uint16_t *units = copy_units(env, text, &len);
	float *x = malloc((len + 1) * sizeof(*x));
	gfx_text_carets(_PTR(paint), units, len, x);
	jfloatArray carets = (*env)->NewFloatArray(env, len + 1);
	if (carets)
		(*env)->SetFloatArrayRegion(env, carets, 0, len + 1, x);
	free(x);
	free(units);
	return carets;
}

JNIEXPORT jintArray JNICALL Java_android_text_Layout_nativeLineEnds(JNIEnv *env, jclass clazz, jlong paint, jstring text, jfloat width)
{
	jsize len;
	uint16_t *units = copy_units(env, text, &len);
	size_t *ends;
	size_t count = gfx_text_break_lines(_PTR(paint), units, len, width, &ends);
	jint *copy = malloc(count * sizeof(*copy));
	for (size_t i = 0; i < count; i++)
		copy[i] = ends[i];
	jintArray result = (*env)->NewIntArray(env, count);
	if (result)
		(*env)->SetIntArrayRegion(env, result, 0, count, copy);
	free(copy);
	free(ends);
	free(units);
	return result;
}

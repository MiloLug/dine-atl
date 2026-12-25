/* Portions Copyright (C) 2006 The Android Open Source Project, from core/jni/android_util_StringBlock.cpp
 * at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */

#include <androidfw/androidfw_c_api.h>

#include "jni_calls.h"
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_content_res_StringBlock.h"

#define SPAN_INTS (sizeof(struct ResStringPool_span) / sizeof(jint))

JNIEXPORT jlong JNICALL Java_android_content_res_StringBlock_nativeCreate(JNIEnv *env, jclass class, jbyteArray data, jint offset, jint size)
{
	if (!data) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_NullPointerException), NULL);
		return 0;
	}
	jsize length = (*env)->GetArrayLength(env, data);
	if (offset < 0 || offset >= length || size < 0 || size > length - offset) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IndexOutOfBoundsException), NULL);
		return 0;
	}

	jbyte *bytes = (*env)->GetByteArrayElements(env, data, NULL);
	if (!bytes)
		return 0;
	struct ResStringPool *pool = ResStringPool_new(bytes + offset, size, true);
	(*env)->ReleaseByteArrayElements(env, data, bytes, JNI_ABORT);
	if (ResStringPool_getErrors(pool)) {
		ResStringPool_delete(pool);
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IllegalArgumentException), NULL);
		return 0;
	}
	return _INTPTR(pool);
}

JNIEXPORT jint JNICALL Java_android_content_res_StringBlock_nativeGetSize(JNIEnv *env, jclass class, jlong pool)
{
	return ResStringPool_getSize(_PTR(pool));
}

JNIEXPORT jstring JNICALL Java_android_content_res_StringBlock_nativeGetString(JNIEnv *env, jclass class, jlong pool, jint index)
{
	// also for a UTF-8 pool: NewStringUTF would garble characters outside the basic plane
	size_t length;
	const char16_t *string = ResStringPool_stringAt(_PTR(pool), index, &length);
	if (!string) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IndexOutOfBoundsException), NULL);
		return NULL;
	}
	return (*env)->NewString(env, (const jchar *)string, length);
}

JNIEXPORT jintArray JNICALL Java_android_content_res_StringBlock_nativeGetStyle(JNIEnv *env, jclass class, jlong pool, jint index)
{
	const struct ResStringPool_span *spans = ResStringPool_styleAt(_PTR(pool), index);
	if (!spans)
		return NULL;

	jsize count = 0;
	while (spans[count].name != RES_STRING_POOL_SPAN_END)
		count++;
	if (!count)
		return NULL;

	jintArray style = (*env)->NewIntArray(env, count * SPAN_INTS);
	if (style)
		(*env)->SetIntArrayRegion(env, style, 0, count * SPAN_INTS, (const jint *)spans);
	return style;
}

JNIEXPORT void JNICALL Java_android_content_res_StringBlock_nativeDestroy(JNIEnv *env, jclass class, jlong pool)
{
	ResStringPool_delete(_PTR(pool));
}

/* //device/libs/android_runtime/android_util_StringBlock.cpp
**
** Copyright 2006, The Android Open Source Project
**
** Licensed under the Apache License, Version 2.0 (the "License");
** you may not use this file except in compliance with the License.
** You may obtain a copy of the License at
**
**     http://www.apache.org/licenses/LICENSE-2.0
**
** Unless required by applicable law or agreed to in writing, software
** distributed under the License is distributed on an "AS IS" BASIS,
** WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
** See the License for the specific language governing permissions and
** limitations under the License.
**
** From core/jni/android_util_StringBlock.cpp at android-security-10.0.0_r75,
** ported to C for dine-atl.
*/

#include <androidfw/androidfw_c_api.h>
#include <jni.h>

#include "jni_calls.h"
#include "src/api-impl-jni/generated_headers/android_content_res_StringBlock.h"

static struct ResStringPool *pool_or_throw(JNIEnv *env, jlong token)
{
	if (!token)
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_NullPointerException), NULL);
	return (struct ResStringPool *)(intptr_t)token;
}

JNIEXPORT jlong JNICALL Java_android_content_res_StringBlock_nativeCreate(JNIEnv *env, jclass clazz,
                                                                          jbyteArray bArray, jint off, jint len)
{
	if (!bArray) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_NullPointerException), NULL);
		return 0;
	}

	jsize bLen = (*env)->GetArrayLength(env, bArray);
	if (off < 0 || off >= bLen || len < 0 || len > bLen - off) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IndexOutOfBoundsException), NULL);
		return 0;
	}

	jbyte *b = (*env)->GetByteArrayElements(env, bArray, NULL);
	if (!b)
		return 0;
	struct ResStringPool *osb = ResStringPool_new(b + off, len, true);
	(*env)->ReleaseByteArrayElements(env, bArray, b, JNI_ABORT);

	if (ResStringPool_getErrors(osb) != 0) {
		ResStringPool_delete(osb);
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IllegalArgumentException), NULL);
		return 0;
	}

	return (intptr_t)osb;
}

JNIEXPORT jint JNICALL Java_android_content_res_StringBlock_nativeGetSize(JNIEnv *env, jclass clazz, jlong token)
{
	struct ResStringPool *osb = pool_or_throw(env, token);
	return osb ? (jint)ResStringPool_getSize(osb) : 0;
}

JNIEXPORT jstring JNICALL Java_android_content_res_StringBlock_nativeGetString(JNIEnv *env, jclass clazz, jlong token,
                                                                               jint idx)
{
	struct ResStringPool *osb = pool_or_throw(env, token);
	if (!osb)
		return NULL;

	size_t len;
	const char16_t *str = ResStringPool_stringAt(osb, idx, &len);
	if (!str) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IndexOutOfBoundsException), NULL);
		return NULL;
	}

	return (*env)->NewString(env, str, len);
}

JNIEXPORT jintArray JNICALL Java_android_content_res_StringBlock_nativeGetStyle(JNIEnv *env, jclass clazz,
                                                                                jlong token, jint idx)
{
	struct ResStringPool *osb = pool_or_throw(env, token);
	if (!osb)
		return NULL;

	const struct ResStringPool_span *spans = ResStringPool_styleAt(osb, idx);
	if (!spans)
		return NULL;

	int num = 0;
	while (spans[num].name != RES_STRING_POOL_SPAN_END)
		num++;
	if (num == 0)
		return NULL;

	jsize size = num * (sizeof *spans / sizeof(jint));
	jintArray array = (*env)->NewIntArray(env, size);
	if (array)
		(*env)->SetIntArrayRegion(env, array, 0, size, (const jint *)spans);
	return array;
}

JNIEXPORT void JNICALL Java_android_content_res_StringBlock_nativeDestroy(JNIEnv *env, jclass clazz, jlong token)
{
	struct ResStringPool *osb = pool_or_throw(env, token);
	if (osb)
		ResStringPool_delete(osb);
}

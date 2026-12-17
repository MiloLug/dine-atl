/* //device/libs/android_runtime/android_util_XmlBlock.cpp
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
** From core/jni/android_util_XmlBlock.cpp at android-security-10.0.0_r75,
** ported to C for dine-atl.
*/

#include <androidfw/androidfw_c_api.h>
#include <jni.h>

#include "jni_calls.h"
#include "src/api-impl-jni/generated_headers/android_content_res_XmlBlock.h"

static struct ResXMLTree *tree_or_throw(JNIEnv *env, jlong token)
{
	if (!token)
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_NullPointerException), NULL);
	return (struct ResXMLTree *)(intptr_t)token;
}

static struct ResXMLParser *parser_or_throw(JNIEnv *env, jlong token)
{
	if (!token)
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_NullPointerException), NULL);
	return (struct ResXMLParser *)(intptr_t)token;
}

JNIEXPORT jlong JNICALL Java_android_content_res_XmlBlock_nativeCreate(JNIEnv *env, jclass clazz, jbyteArray bArray,
                                                                       jint off, jint len)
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
	struct ResXMLTree *osb = ResXMLTree_new();
	ResXMLTree_setTo(osb, b + off, len, true);
	(*env)->ReleaseByteArrayElements(env, bArray, b, JNI_ABORT);

	if (ResXMLTree_getError(osb) != 0) {
		ResXMLTree_delete(osb);
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IllegalArgumentException), NULL);
		return 0;
	}

	return (intptr_t)osb;
}

JNIEXPORT jlong JNICALL Java_android_content_res_XmlBlock_nativeGetStringBlock(JNIEnv *env, jclass clazz, jlong token)
{
	struct ResXMLTree *osb = tree_or_throw(env, token);
	return osb ? (intptr_t)ResXMLTree_getStrings(osb) : 0;
}

JNIEXPORT jlong JNICALL Java_android_content_res_XmlBlock_nativeCreateParseState(JNIEnv *env, jclass clazz,
                                                                                 jlong token, jint res_id)
{
	struct ResXMLTree *osb = tree_or_throw(env, token);
	if (!osb)
		return 0;

	struct ResXMLParser *st = ResXMLParser_new(osb);
	ResXMLParser_setSourceResourceId(st, res_id);
	ResXMLParser_restart(st);
	return (intptr_t)st;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeNext(JNIEnv *env, jclass clazz, jlong token)
{
	struct ResXMLParser *st = (struct ResXMLParser *)(intptr_t)token;
	if (!st)
		return END_DOCUMENT;

	for (;;) {
		switch (ResXMLParser_next(st)) {
			case START_TAG:
				return 2;
			case END_TAG:
				return 3;
			case TEXT:
				return 4;
			case START_DOCUMENT:
				return 0;
			case END_DOCUMENT:
				return 1;
			case BAD_DOCUMENT:
				(*env)->ThrowNew(env, jc_class(env, JC_CLASS_XmlPullParserException), "Corrupt XML binary file");
				return BAD_DOCUMENT;
			default:
				break;
		}
	}
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetNamespace(JNIEnv *env, jclass clazz, jlong token)
{
	struct ResXMLParser *st = (struct ResXMLParser *)(intptr_t)token;
	return st ? ResXMLParser_getElementNamespaceID(st) : -1;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetName(JNIEnv *env, jclass clazz, jlong token)
{
	struct ResXMLParser *st = (struct ResXMLParser *)(intptr_t)token;
	return st ? ResXMLParser_getElementNameID(st) : -1;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetText(JNIEnv *env, jclass clazz, jlong token)
{
	struct ResXMLParser *st = (struct ResXMLParser *)(intptr_t)token;
	return st ? ResXMLParser_getTextID(st) : -1;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetLineNumber(JNIEnv *env, jclass clazz, jlong token)
{
	struct ResXMLParser *st = parser_or_throw(env, token);
	return st ? (jint)ResXMLParser_getLineNumber(st) : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetAttributeCount(JNIEnv *env, jclass clazz,
                                                                                 jlong token)
{
	struct ResXMLParser *st = parser_or_throw(env, token);
	return st ? (jint)ResXMLParser_getAttributeCount(st) : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetAttributeNamespace(JNIEnv *env, jclass clazz,
                                                                                     jlong token, jint idx)
{
	struct ResXMLParser *st = parser_or_throw(env, token);
	return st ? ResXMLParser_getAttributeNamespaceID(st, idx) : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetAttributeName(JNIEnv *env, jclass clazz,
                                                                                jlong token, jint idx)
{
	struct ResXMLParser *st = parser_or_throw(env, token);
	return st ? (jint)ResXMLParser_getAttributeNameID(st, idx) : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetAttributeResource(JNIEnv *env, jclass clazz,
                                                                                    jlong token, jint idx)
{
	struct ResXMLParser *st = parser_or_throw(env, token);
	return st ? (jint)ResXMLParser_getAttributeNameResID(st, idx) : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetAttributeDataType(JNIEnv *env, jclass clazz,
                                                                                    jlong token, jint idx)
{
	struct ResXMLParser *st = parser_or_throw(env, token);
	return st ? ResXMLParser_getAttributeDataType(st, idx) : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetAttributeData(JNIEnv *env, jclass clazz,
                                                                                jlong token, jint idx)
{
	struct ResXMLParser *st = parser_or_throw(env, token);
	return st ? ResXMLParser_getAttributeData(st, idx) : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetAttributeStringValue(JNIEnv *env, jclass clazz,
                                                                                       jlong token, jint idx)
{
	struct ResXMLParser *st = parser_or_throw(env, token);
	return st ? ResXMLParser_getAttributeValueStringID(st, idx) : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetAttributeIndex(JNIEnv *env, jclass clazz,
                                                                                 jlong token, jstring ns,
                                                                                 jstring name)
{
	struct ResXMLParser *st = (struct ResXMLParser *)(intptr_t)token;
	if (!st || !name) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_NullPointerException), NULL);
		return 0;
	}

	const jchar *ns16 = NULL;
	jsize nsLen = 0;
	if (ns) {
		ns16 = (*env)->GetStringChars(env, ns, NULL);
		if (!ns16)
			return 0;
		nsLen = (*env)->GetStringLength(env, ns);
	}

	jint idx = 0;
	const jchar *name16 = (*env)->GetStringChars(env, name, NULL);
	if (name16) {
		idx = ResXMLParser_indexOfAttribute(st, ns16, nsLen, name16, (*env)->GetStringLength(env, name));
		(*env)->ReleaseStringChars(env, name, name16);
	}
	if (ns)
		(*env)->ReleaseStringChars(env, ns, ns16);
	return idx;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetIdAttribute(JNIEnv *env, jclass clazz, jlong token)
{
	struct ResXMLParser *st = parser_or_throw(env, token);
	if (!st)
		return 0;

	ssize_t idx = ResXMLParser_indexOfID(st);
	return idx >= 0 ? ResXMLParser_getAttributeValueStringID(st, idx) : -1;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetClassAttribute(JNIEnv *env, jclass clazz,
                                                                                 jlong token)
{
	struct ResXMLParser *st = parser_or_throw(env, token);
	if (!st)
		return 0;

	ssize_t idx = ResXMLParser_indexOfClass(st);
	return idx >= 0 ? ResXMLParser_getAttributeValueStringID(st, idx) : -1;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetStyleAttribute(JNIEnv *env, jclass clazz,
                                                                                 jlong token)
{
	struct ResXMLParser *st = parser_or_throw(env, token);
	if (!st)
		return 0;

	ssize_t idx = ResXMLParser_indexOfStyle(st);
	if (idx < 0)
		return 0;

	// In a damaged document the index may be past the last attribute; then the value stays as it is here.
	struct Res_value value = { 0 };
	ResXMLParser_getAttributeValue(st, idx, &value);
	return value.dataType == TYPE_REFERENCE || value.dataType == TYPE_ATTRIBUTE ? value.data : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetSourceResId(JNIEnv *env, jclass clazz, jlong token)
{
	struct ResXMLParser *st = (struct ResXMLParser *)(intptr_t)token;
	return st ? (jint)ResXMLParser_getSourceResId(st) : 0;
}

JNIEXPORT void JNICALL Java_android_content_res_XmlBlock_nativeDestroyParseState(JNIEnv *env, jclass clazz,
                                                                                 jlong token)
{
	struct ResXMLParser *st = parser_or_throw(env, token);
	if (st)
		ResXMLParser_delete(st);
}

JNIEXPORT void JNICALL Java_android_content_res_XmlBlock_nativeDestroy(JNIEnv *env, jclass clazz, jlong token)
{
	struct ResXMLTree *osb = tree_or_throw(env, token);
	if (osb)
		ResXMLTree_delete(osb);
}

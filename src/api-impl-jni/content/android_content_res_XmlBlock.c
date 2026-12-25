/* Portions Copyright (C) 2006 The Android Open Source Project, from core/jni/android_util_XmlBlock.cpp
 * at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */

#include <androidfw/androidfw_c_api.h>

#include "jni_calls.h"
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_content_res_XmlBlock.h"

// XmlPullParser's event types
enum {
	PULL_START_DOCUMENT = 0,
	PULL_END_DOCUMENT = 1,
	PULL_START_TAG = 2,
	PULL_END_TAG = 3,
	PULL_TEXT = 4,
};

// The parse state is 0 once the Java parser is closed.
static struct ResXMLParser *open_parser(JNIEnv *env, jlong state)
{
	if (!state)
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_NullPointerException), NULL);
	return _PTR(state);
}

JNIEXPORT jlong JNICALL Java_android_content_res_XmlBlock_nativeCreate(JNIEnv *env, jclass class, jbyteArray data, jint offset, jint size)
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
	struct ResXMLTree *tree = ResXMLTree_new();
	ResXMLTree_setTo(tree, bytes + offset, size, true);
	(*env)->ReleaseByteArrayElements(env, data, bytes, JNI_ABORT);
	if (ResXMLTree_getError(tree)) {
		ResXMLTree_delete(tree);
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_IllegalArgumentException), NULL);
		return 0;
	}
	return _INTPTR(tree);
}

JNIEXPORT jlong JNICALL Java_android_content_res_XmlBlock_nativeGetStringBlock(JNIEnv *env, jclass class, jlong tree)
{
	return _INTPTR(ResXMLTree_getStrings(_PTR(tree)));
}

JNIEXPORT jlong JNICALL Java_android_content_res_XmlBlock_nativeCreateParseState(JNIEnv *env, jclass class, jlong tree, jint res_id)
{
	struct ResXMLParser *parser = ResXMLParser_new(_PTR(tree));
	ResXMLParser_setSourceResourceId(parser, res_id);
	ResXMLParser_restart(parser);
	return _INTPTR(parser);
}

JNIEXPORT void JNICALL Java_android_content_res_XmlBlock_nativeDestroyParseState(JNIEnv *env, jclass class, jlong state)
{
	ResXMLParser_delete(_PTR(state));
}

JNIEXPORT void JNICALL Java_android_content_res_XmlBlock_nativeDestroy(JNIEnv *env, jclass class, jlong tree)
{
	ResXMLTree_delete(_PTR(tree));
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeNext(JNIEnv *env, jclass class, jlong state)
{
	if (!state)
		return PULL_END_DOCUMENT;

	for (;;) {
		switch (ResXMLParser_next(_PTR(state))) {
			case START_DOCUMENT:
				return PULL_START_DOCUMENT;
			case END_DOCUMENT:
				return PULL_END_DOCUMENT;
			case START_TAG:
				return PULL_START_TAG;
			case END_TAG:
				return PULL_END_TAG;
			case TEXT:
				return PULL_TEXT;
			case BAD_DOCUMENT:
				(*env)->ThrowNew(env, jc_class(env, JC_CLASS_XmlPullParserException), "Corrupt XML binary file");
				return BAD_DOCUMENT;
			default:
				break;
		}
	}
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetNamespace(JNIEnv *env, jclass class, jlong state)
{
	return state ? ResXMLParser_getElementNamespaceID(_PTR(state)) : -1;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetName(JNIEnv *env, jclass class, jlong state)
{
	return state ? ResXMLParser_getElementNameID(_PTR(state)) : -1;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetText(JNIEnv *env, jclass class, jlong state)
{
	return state ? ResXMLParser_getTextID(_PTR(state)) : -1;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetSourceResId(JNIEnv *env, jclass class, jlong state)
{
	return state ? ResXMLParser_getSourceResId(_PTR(state)) : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetLineNumber(JNIEnv *env, jclass class, jlong state)
{
	struct ResXMLParser *parser = open_parser(env, state);
	return parser ? ResXMLParser_getLineNumber(parser) : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetAttributeCount(JNIEnv *env, jclass class, jlong state)
{
	struct ResXMLParser *parser = open_parser(env, state);
	return parser ? ResXMLParser_getAttributeCount(parser) : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetAttributeNamespace(JNIEnv *env, jclass class, jlong state, jint index)
{
	struct ResXMLParser *parser = open_parser(env, state);
	return parser ? ResXMLParser_getAttributeNamespaceID(parser, index) : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetAttributeName(JNIEnv *env, jclass class, jlong state, jint index)
{
	struct ResXMLParser *parser = open_parser(env, state);
	return parser ? ResXMLParser_getAttributeNameID(parser, index) : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetAttributeResource(JNIEnv *env, jclass class, jlong state, jint index)
{
	struct ResXMLParser *parser = open_parser(env, state);
	return parser ? ResXMLParser_getAttributeNameResID(parser, index) : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetAttributeDataType(JNIEnv *env, jclass class, jlong state, jint index)
{
	struct ResXMLParser *parser = open_parser(env, state);
	return parser ? ResXMLParser_getAttributeDataType(parser, index) : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetAttributeData(JNIEnv *env, jclass class, jlong state, jint index)
{
	struct ResXMLParser *parser = open_parser(env, state);
	return parser ? ResXMLParser_getAttributeData(parser, index) : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetAttributeStringValue(JNIEnv *env, jclass class, jlong state, jint index)
{
	struct ResXMLParser *parser = open_parser(env, state);
	return parser ? ResXMLParser_getAttributeValueStringID(parser, index) : 0;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetAttributeIndex(JNIEnv *env, jclass class, jlong state, jstring namespace, jstring name)
{
	struct ResXMLParser *parser = open_parser(env, state);
	if (!parser)
		return 0;
	if (!name) {
		(*env)->ThrowNew(env, jc_class(env, JC_CLASS_NullPointerException), NULL);
		return 0;
	}

	const jchar *name_chars = (*env)->GetStringChars(env, name, NULL);
	if (!name_chars)
		return 0;
	const jchar *ns_chars = NULL;
	jsize ns_length = 0;
	if (namespace) {
		ns_chars = (*env)->GetStringChars(env, namespace, NULL);
		if (!ns_chars) {
			(*env)->ReleaseStringChars(env, name, name_chars);
			return 0;
		}
		ns_length = (*env)->GetStringLength(env, namespace);
	}

	jint index = ResXMLParser_indexOfAttribute(parser, (const char16_t *)ns_chars, ns_length,
	                                           (const char16_t *)name_chars, (*env)->GetStringLength(env, name));

	if (ns_chars)
		(*env)->ReleaseStringChars(env, namespace, ns_chars);
	(*env)->ReleaseStringChars(env, name, name_chars);
	return index;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetIdAttribute(JNIEnv *env, jclass class, jlong state)
{
	struct ResXMLParser *parser = open_parser(env, state);
	if (!parser)
		return 0;
	ssize_t index = ResXMLParser_indexOfID(parser);
	return index >= 0 ? ResXMLParser_getAttributeValueStringID(parser, index) : -1;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetClassAttribute(JNIEnv *env, jclass class, jlong state)
{
	struct ResXMLParser *parser = open_parser(env, state);
	if (!parser)
		return 0;
	ssize_t index = ResXMLParser_indexOfClass(parser);
	return index >= 0 ? ResXMLParser_getAttributeValueStringID(parser, index) : -1;
}

JNIEXPORT jint JNICALL Java_android_content_res_XmlBlock_nativeGetStyleAttribute(JNIEnv *env, jclass class, jlong state)
{
	struct ResXMLParser *parser = open_parser(env, state);
	if (!parser)
		return 0;
	ssize_t index = ResXMLParser_indexOfStyle(parser);
	if (index < 0)
		return 0;

	struct Res_value value = {0};
	ResXMLParser_getAttributeValue(parser, index, &value);
	return value.dataType == TYPE_REFERENCE || value.dataType == TYPE_ATTRIBUTE ? value.data : 0;
}

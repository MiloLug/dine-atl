/* SPDX-License-Identifier: MIT */
#include <glib.h>
#include <stdbool.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_GVariantIterParcel.h"
#include "src/api-impl-jni/util.h"

/* The next value, for g_variant_unref; NULL past the end or for another type: any process on the bus
 * can send the tuple. */
static GVariant *next(jlong iter, const GVariantType *type)
{
	GVariant *value = g_variant_iter_next_value(_PTR(iter));
	if (value && !g_variant_is_of_type(value, type)) {
		g_variant_unref(value);
		return NULL;
	}
	return value;
}

JNIEXPORT jbyte JNICALL Java_android_atl_GVariantIterParcel_native_1readByte(JNIEnv *env, jclass class, jlong iter)
{
	GVariant *value = next(iter, G_VARIANT_TYPE_BYTE);
	if (!value)
		return 0;
	jbyte byte = (jbyte)g_variant_get_byte(value);
	g_variant_unref(value);
	return byte;
}

JNIEXPORT jint JNICALL Java_android_atl_GVariantIterParcel_native_1readInt(JNIEnv *env, jclass class, jlong iter)
{
	GVariant *value = next(iter, G_VARIANT_TYPE_INT32);
	if (!value)
		return 0;
	jint number = g_variant_get_int32(value);
	g_variant_unref(value);
	return number;
}

JNIEXPORT jstring JNICALL Java_android_atl_GVariantIterParcel_native_1readString(JNIEnv *env, jclass class, jlong iter)
{
	GVariant *value = next(iter, G_VARIANT_TYPE_BOOLEAN);
	if (!value)
		return NULL;
	bool there = g_variant_get_boolean(value);
	g_variant_unref(value);
	value = there ? next(iter, G_VARIANT_TYPE_STRING) : NULL;
	if (!value)
		return NULL;
	jstring string = utf8_to_jstring(env, g_variant_get_string(value, NULL));
	g_variant_unref(value);
	return string;
}

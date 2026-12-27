/* SPDX-License-Identifier: MIT */
#include <glib.h>
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_GVariantBuilderParcel.h"
#include "src/api-impl-jni/util.h"

JNIEXPORT void JNICALL Java_android_atl_GVariantBuilderParcel_native_1writeByte(JNIEnv *env, jclass class, jlong builder, jbyte value)
{
	g_variant_builder_add(_PTR(builder), "y", (guchar)value);
}

JNIEXPORT void JNICALL Java_android_atl_GVariantBuilderParcel_native_1writeInt(JNIEnv *env, jclass class, jlong builder, jint value)
{
	g_variant_builder_add(_PTR(builder), "i", value);
}

JNIEXPORT void JNICALL Java_android_atl_GVariantBuilderParcel_native_1writeString(JNIEnv *env, jclass class, jlong builder, jstring value)
{
	char *utf8 = jstring_to_utf8(env, value);
	if (!utf8 && (*env)->ExceptionCheck(env))
		return;
	g_variant_builder_add(_PTR(builder), "b", utf8 != NULL);
	if (utf8)
		g_variant_builder_add(_PTR(builder), "s", utf8);
	free(utf8);
}

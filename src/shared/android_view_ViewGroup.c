// SPDX-License-Identifier: MIT
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_view_ViewGroup.h"
#include "src/slots/ui.h"

JNIEXPORT void JNICALL Java_android_view_ViewGroup_native_1addView(JNIEnv *env, jobject this, jlong widget, jlong child, jint index, jobject params)
{
	ui_view_add_child(_PTR(widget), _PTR(child), index);
}

JNIEXPORT void JNICALL Java_android_view_ViewGroup_native_1removeView(JNIEnv *env, jobject this, jlong widget, jlong child)
{
	if (child)
		ui_view_remove_child(_PTR(widget), _PTR(child));
}

// a Canvas the app kept after its draw has the handle 0
JNIEXPORT void JNICALL Java_android_view_ViewGroup_native_1drawChildren(JNIEnv *env, jobject this, jlong widget, jlong canvas)
{
	if (canvas)
		ui_view_draw_children(_PTR(widget), _PTR(canvas));
}

JNIEXPORT void JNICALL Java_android_view_ViewGroup_native_1drawChild(JNIEnv *env, jobject this, jlong widget, jlong child, jlong canvas)
{
	if (canvas)
		ui_view_draw_child(_PTR(widget), _PTR(child), _PTR(canvas));
}

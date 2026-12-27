/* SPDX-License-Identifier: MIT */
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_widget_TextView.h"
#include "src/api-impl-jni/util.h"
#include "src/slots/ui.h"
#include "jni_calls.h"

#include "view.h"

#define RUN_INTS   android_widget_TextView_RUN_INTS
#define RUN_FLOATS android_widget_TextView_RUN_FLOATS

_Static_assert(RUN_INTS == 7 && RUN_FLOATS == 3, "read_run reads this many");
_Static_assert(UI_RUN_COLOR == android_widget_TextView_RUN_COLOR && UI_RUN_BACKGROUND == android_widget_TextView_RUN_BACKGROUND
               && UI_RUN_SIZE == android_widget_TextView_RUN_SIZE && UI_RUN_STYLE == android_widget_TextView_RUN_STYLE
               && UI_RUN_FAMILY == android_widget_TextView_RUN_FAMILY && UI_RUN_UNDERLINE == android_widget_TextView_RUN_UNDERLINE
               && UI_RUN_STRIKE == android_widget_TextView_RUN_STRIKE && UI_RUN_BASELINE == android_widget_TextView_RUN_BASELINE
               && UI_RUN_SCALE_X == android_widget_TextView_RUN_SCALE_X,
               "TextView's RUN_* are the slot's UI_RUN_*");
_Static_assert(UI_ELLIPSIZE_NONE == android_widget_TextView_ELLIPSIZE_NONE && UI_ELLIPSIZE_START == android_widget_TextView_ELLIPSIZE_START
               && UI_ELLIPSIZE_MIDDLE == android_widget_TextView_ELLIPSIZE_MIDDLE && UI_ELLIPSIZE_END == android_widget_TextView_ELLIPSIZE_END,
               "TextView's ELLIPSIZE_* are the slot's ui_ellipsize");

static struct ui_view *text_view(JNIEnv *env, jobject this)
{
	return _PTR(jc_get_View_widget(env, this));
}

JNIEXPORT jlong JNICALL Java_android_widget_TextView_native_1constructor(JNIEnv *env, jobject this, jobject context, jobject attrs)
{
	struct ui_view_traits traits;
	atl_view_traits_get(env, this, &traits);
	char *name = atl_view_class_name(env, this);
	if (!name)
		return 0;
	struct ui_view *view = ui_text_new((struct atl_ref *)_WEAK_REF(this), name, &traits, NULL);
	free(name);
	return _INTPTR(view);
}

static struct ui_text_run read_run(const jint *ints, const jfloat *floats)
{
	return (struct ui_text_run){
		.start = ints[0],
		.end = ints[1],
		.set = ints[2],
		.color = (uint32_t)ints[3],
		.background = (uint32_t)ints[4],
		.style = ints[5],
		.family = ints[6],
		.size = floats[0],
		.baseline_shift = floats[1],
		.scale_x = floats[2],
	};
}

JNIEXPORT void JNICALL Java_android_widget_TextView_native_1setText(JNIEnv *env, jobject this, jstring text, jintArray run_ints, jfloatArray run_floats)
{
	size_t n = run_ints ? (*env)->GetArrayLength(env, run_ints) / RUN_INTS : 0;
	struct ui_text_run *runs = NULL;
	if (n) {
		jint *ints = (*env)->GetIntArrayElements(env, run_ints, NULL);
		if (!ints)
			return;
		jfloat *floats = (*env)->GetFloatArrayElements(env, run_floats, NULL);
		if (!floats) {
			(*env)->ReleaseIntArrayElements(env, run_ints, ints, JNI_ABORT);
			return;
		}
		runs = malloc(n * sizeof(*runs));
		for (size_t i = 0; i < n; i++)
			runs[i] = read_run(ints + i * RUN_INTS, floats + i * RUN_FLOATS);
		(*env)->ReleaseFloatArrayElements(env, run_floats, floats, JNI_ABORT);
		(*env)->ReleaseIntArrayElements(env, run_ints, ints, JNI_ABORT);
	}
	char *utf8 = jstring_to_utf8(env, text);
	if (!utf8 && (*env)->ExceptionCheck(env)) {
		free(runs);
		return;
	}
	ui_text_set_styled(text_view(env, this), utf8 ?: "", runs, n);
	free(utf8);
	free(runs);
}

JNIEXPORT void JNICALL Java_android_widget_TextView_native_1setTextSize(JNIEnv *env, jobject this, jfloat size)
{
	ui_text_set_size(text_view(env, this), size);
}

JNIEXPORT jfloat JNICALL Java_android_widget_TextView_native_1getTextSize(JNIEnv *env, jobject this)
{
	return ui_text_get_size(text_view(env, this));
}

JNIEXPORT void JNICALL Java_android_widget_TextView_native_1setTextColor(JNIEnv *env, jobject this, jint color)
{
	ui_text_set_color(text_view(env, this), (uint32_t)color);
}

JNIEXPORT void JNICALL Java_android_widget_TextView_native_1setTextStyle(JNIEnv *env, jobject this, jint style)
{
	ui_text_set_style(text_view(env, this), style);
}

JNIEXPORT void JNICALL Java_android_widget_TextView_native_1setEllipsize(JNIEnv *env, jobject this, jint ellipsize)
{
	ui_text_set_ellipsize(text_view(env, this), ellipsize);
}

JNIEXPORT void JNICALL Java_android_widget_TextView_native_1setLines(JNIEnv *env, jobject this, jint min, jint max)
{
	ui_text_set_lines(text_view(env, this), min, max);
}

JNIEXPORT void JNICALL Java_android_widget_TextView_native_1setCompoundDrawables(JNIEnv *env, jobject this, jlong widget, jlong left, jlong top, jlong right, jlong bottom)
{
	ui_text_set_drawables(_PTR(widget), _PTR(left), _PTR(top), _PTR(right), _PTR(bottom));
}

JNIEXPORT void JNICALL Java_android_widget_TextView_native_1setSelectable(JNIEnv *env, jobject this, jboolean selectable)
{
	ui_text_set_selectable(text_view(env, this), selectable);
}

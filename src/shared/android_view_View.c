/* SPDX-License-Identifier: MIT */
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/util.h"
#include "src/api-impl-jni/generated_headers/android_view_View.h"
#include "jni_calls.h"
#include "src/slots/loop.h"
#include "src/slots/ui.h"

#include "app.h"
#include "app_end.h"
#include "nav.h"
#include "upcall.h"
#include "view.h"

void atl_view_traits_get(JNIEnv *env, jobject view, struct ui_view_traits *traits)
{
	traits->draws = jc_overrides(env, view, JC_View_onDraw) || jc_overrides(env, view, JC_View_draw) || jc_overrides(env, view, JC_View_dispatchDraw);
	traits->scrolls = jc_overrides(env, view, JC_View_computeScroll);
	traits->generic_motion = jc_overrides(env, view, JC_View_onGenericMotionEvent) || jc_overrides(env, view, JC_View_dispatchGenericMotionEvent);
	traits->hovers = jc_overrides(env, view, JC_View_dispatchHoverEvent);
}

char *atl_view_class_name(JNIEnv *env, jobject view)
{
	jclass class = _CLASS(view);
	jstring name = jc_JavaClass_getName(env, class);
	char *copy = jstring_to_utf8(env, name);
	(*env)->DeleteLocalRef(env, name);
	(*env)->DeleteLocalRef(env, class);
	if (ATL_ONE_PROCESS && !copy && !(*env)->ExceptionCheck(env))
		return strdup(""); // a stopping thread's constructor goes on, with a node
	return copy;
}

JNIEXPORT jlong JNICALL Java_android_view_View_native_1constructor(JNIEnv *env, jobject this, jobject context, jobject attrs)
{
	struct ui_view_traits traits;
	atl_view_traits_get(env, this, &traits);
	char *name = atl_view_class_name(env, this);
	if (!name)
		return 0;
	struct ui_view *view = ui_view_new((struct atl_ref *)_WEAK_REF(this), name, &traits);
	free(name);
	return _INTPTR(view);
}

static void free_node(void *view)
{
	ui_view_free(view);
}

// the finalizer thread's: the node goes on the main loop of the app that made it, where ui.h wants it
JNIEXPORT void JNICALL Java_android_view_View_native_1destructor(JNIEnv *env, jobject this, jlong widget)
{
	struct ui_view *view = _PTR(widget);
	if (!view)
		return;
	struct atl_app *app = ui_view_app(view);
	if (app)
		atl_app_free_on_main(app, free_node, view);
	else
		fprintf(stderr, "View: node %p of a thread of no app is leaked\n", (void *)view);
}

JNIEXPORT void JNICALL Java_android_view_View_native_1setLayoutParams(JNIEnv *env, jobject this, jlong widget, jint width, jint height, jint left, jint top, jint right, jint bottom)
{
	struct ui_layout_params params = {
		.width = width,
		.height = height,
		.margin_left = left,
		.margin_top = top,
		.margin_right = right,
		.margin_bottom = bottom,
	};
	ui_view_set_layout_params(_PTR(widget), &params);
}

JNIEXPORT void JNICALL Java_android_view_View_native_1measure(JNIEnv *env, jobject this, jlong widget, jint width_spec, jint height_spec)
{
	int width, height;
	ui_view_measure(_PTR(widget), width_spec, height_spec, &width, &height);
	jc_View_setMeasuredDimension(env, this, width, height);
}

JNIEXPORT void JNICALL Java_android_view_View_native_1layout(JNIEnv *env, jobject this, jlong widget, jint left, jint top, jint right, jint bottom, jboolean relayout)
{
	ui_view_layout(_PTR(widget), left, top, right, bottom, jc_get_View_translationX(env, this), jc_get_View_translationY(env, this), relayout);
}

JNIEXPORT void JNICALL Java_android_view_View_native_1requestLayout(JNIEnv *env, jobject this, jlong widget)
{
	ui_view_request_layout(_PTR(widget));
}

JNIEXPORT void JNICALL Java_android_view_View_native_1setBackgroundDrawable(JNIEnv *env, jobject this, jlong widget, jlong paintable)
{
	ui_view_set_background_drawable(_PTR(widget), _PTR(paintable));
}

JNIEXPORT void JNICALL Java_android_view_View_native_1setBackgroundColor(JNIEnv *env, jobject this, jlong widget, jint color)
{
	ui_view_set_background_color(_PTR(widget), (uint32_t)color);
}

JNIEXPORT void JNICALL Java_android_view_View_native_1setTextAlignment(JNIEnv *env, jobject this, jlong widget, jint alignment)
{
	ui_text_set_alignment(_PTR(widget), alignment);
}

JNIEXPORT jboolean JNICALL Java_android_view_View_native_1drawBackground(JNIEnv *env, jobject this, jlong widget, jlong canvas)
{
	return !canvas || ui_view_draw_background(_PTR(widget), _PTR(canvas));
}

JNIEXPORT jboolean JNICALL Java_android_view_View_native_1drawContent(JNIEnv *env, jobject this, jlong widget, jlong canvas)
{
	return !canvas || ui_view_draw_content(_PTR(widget), _PTR(canvas));
}

JNIEXPORT void JNICALL Java_android_view_View_native_1setFocused(JNIEnv *env, jobject this, jlong widget, jboolean focused)
{
	ui_view_set_focused(_PTR(widget), focused);
}

JNIEXPORT void JNICALL Java_android_view_View_native_1scrollTo(JNIEnv *env, jobject this, jlong widget, jint x, jint y, jboolean animated)
{
	ui_view_scroll_to(_PTR(widget), x, y, animated);
}

JNIEXPORT void JNICALL Java_android_view_View_nativeInvalidate(JNIEnv *env, jclass class, jlong widget)
{
	ui_view_invalidate(_PTR(widget));
}

JNIEXPORT void JNICALL Java_android_view_View_native_1setVisibility(JNIEnv *env, jobject this, jlong widget, jint visibility, jfloat alpha, jboolean enabled)
{
	ui_view_set_visibility(_PTR(widget), visibility, alpha, enabled);
}

JNIEXPORT void JNICALL Java_android_view_View_native_1setPadding(JNIEnv *env, jobject this, jlong widget, jint left, jint top, jint right, jint bottom)
{
	ui_view_set_padding(_PTR(widget), left, top, right, bottom);
}

static int edge_px(float a, float b, float c, float scale)
{
	float dp = a > b ? a : b;
	return roundf((dp > c ? dp : c) * scale);
}

// the app's window less its system bars and the keyboard, rounded per edge as Window's insets are
JNIEXPORT void JNICALL Java_android_view_View_getWindowVisibleDisplayFrame(JNIEnv *env, jobject this, jobject rect)
{
	jobject context = jc_View_getContext(env, this);
	if ((*env)->ExceptionCheck(env))
		return;
	struct atl_app *app = atl_app_of(env, context);
	(*env)->DeleteLocalRef(env, context);
	struct ui_window *window = app ? atl_app_window(app) : NULL;
	int width = 0, height = 0;
	struct atl_window_insets insets = {0};
	if (window) {
		ui_window_get_size(window, &width, &height);
		insets = atl_app_insets(app);
	}
	float scale = atl_screen_get()->density_dpi / 160.f;
	const struct atl_edges *s = &insets.status_bars, *n = &insets.navigation_bars, *k = &insets.ime;
	jc_set_Rect_left(env, rect, edge_px(s->left, n->left, k->left, scale));
	jc_set_Rect_top(env, rect, edge_px(s->top, n->top, k->top, scale));
	jc_set_Rect_right(env, rect, width - edge_px(s->right, n->right, k->right, scale));
	jc_set_Rect_bottom(env, rect, height - edge_px(s->bottom, n->bottom, k->bottom, scale));
}

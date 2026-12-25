// SPDX-License-Identifier: MIT
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_view_ViewTreeObserver.h"
#include "src/slots/ui.h"

#include "jni_calls.h"

/* The observation to keep after a wish for one: the current, a new or none. */
static jlong observe(JNIEnv *env, jobject observer, jlong current, bool wanted, enum ui_observe what)
{
	struct ui_window *window = _PTR(jc_get_ViewTreeObserver_window(env, observer));
	if (!window || wanted == (current != 0))
		return current;
	if (wanted)
		return _INTPTR(ui_window_observe(window, (struct atl_ref *)_WEAK_REF(observer), what));
	ui_window_unobserve(window, _PTR(current));
	return 0;
}

JNIEXPORT void JNICALL Java_android_view_ViewTreeObserver_native_1observe_1global_1layout(JNIEnv *env, jobject this, jboolean wanted)
{
	jlong current = jc_get_ViewTreeObserver_global_layout_observation(env, this);
	jc_set_ViewTreeObserver_global_layout_observation(env, this, observe(env, this, current, wanted, UI_OBSERVE_LAYOUT));
}

JNIEXPORT void JNICALL Java_android_view_ViewTreeObserver_native_1observe_1pre_1draw(JNIEnv *env, jobject this, jboolean wanted)
{
	jlong current = jc_get_ViewTreeObserver_pre_draw_observation(env, this);
	jc_set_ViewTreeObserver_pre_draw_observation(env, this, observe(env, this, current, wanted, UI_OBSERVE_DRAW));
}

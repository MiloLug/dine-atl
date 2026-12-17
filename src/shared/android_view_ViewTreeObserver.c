#include "src/api-impl-jni/defines.h"
#include "jni_calls.h"
#include "src/api-impl-jni/generated_headers/android_view_ViewTreeObserver.h"
#include "src/slots/ui.h"

// the observer's observation of `what` from now on, for its Java field
static jlong observe(JNIEnv *env, jobject this, jlong observation, enum ui_observe what, bool observed)
{
	struct ui_window *window = _PTR(jc_get_ViewTreeObserver_window(env, this));
	if (!window) // a floating observer: merged into its view's window on attach
		return observation;
	if (observed && !observation)
		return _INTPTR(ui_window_observe(window, (struct atl_ref *)_WEAK_REF(this), what));
	if (!observed && observation) {
		ui_window_unobserve(window, _PTR(observation));
		return 0;
	}
	return observation;
}

JNIEXPORT void JNICALL Java_android_view_ViewTreeObserver_native_1set_1have_1global_1layout_1listeners(JNIEnv *env, jobject this, jboolean have_listeners)
{
	jlong observation = jc_get_ViewTreeObserver_global_layout_observation(env, this);
	jc_set_ViewTreeObserver_global_layout_observation(env, this, observe(env, this, observation, UI_OBSERVE_LAYOUT, have_listeners));
}

JNIEXPORT void JNICALL Java_android_view_ViewTreeObserver_native_1set_1have_1predraw_1listeners(JNIEnv *env, jobject this, jboolean have_listeners)
{
	jlong observation = jc_get_ViewTreeObserver_pre_draw_observation(env, this);
	jc_set_ViewTreeObserver_pre_draw_observation(env, this, observe(env, this, observation, UI_OBSERVE_DRAW, have_listeners));
}

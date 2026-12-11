#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/util.h"

#include "src/api-impl-jni/app/android_app_Activity.h"
#include "src/slots/ui.h"

#include "display.h"
#include "input.h"
#include "startup.h"
#include "upcall.h"

const struct atl_window_config *atl_screen_get(void)
{
	return &atl_screen;
}

void atl_upcall_looper_loop(void)
{
	JNIEnv *env = get_jni_env();
	(*env)->CallStaticVoidMethod(env, handle_cache.looper.class, handle_cache.looper.loop);
	exit_on_exception(env);
}

#ifdef ATL_TEST_HOOKS
bool atl_upcall_looper_message_due(void)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 16);
	jclass looper_class = (*env)->FindClass(env, "android/os/Looper");
	jobject looper = (*env)->CallStaticObjectMethod(env, looper_class, (*env)->GetStaticMethodID(env, looper_class, "myLooper", "()Landroid/os/Looper;"));
	jobject queue = looper ? (*env)->GetObjectField(env, looper, (*env)->GetFieldID(env, looper_class, "mQueue", "Landroid/os/MessageQueue;")) : NULL;
	jobject head = queue ? (*env)->GetObjectField(env, queue, (*env)->GetFieldID(env, (*env)->GetObjectClass(env, queue), "mMessages", "Landroid/os/Message;")) : NULL;
	jobject message = head;
	if (head) {
		jclass message_class = (*env)->GetObjectClass(env, head);
		jfieldID next = (*env)->GetFieldID(env, message_class, "next", "Landroid/os/Message;");
		jmethodID async = (*env)->GetMethodID(env, message_class, "isAsynchronous", "()Z");
		// a sync barrier: as MessageQueue.next(), the first asynchronous message after it
		if (!(*env)->GetObjectField(env, head, (*env)->GetFieldID(env, message_class, "target", "Landroid/os/Handler;"))) {
			do {
				jobject after = (*env)->GetObjectField(env, message, next);
				if (message != head)
					(*env)->DeleteLocalRef(env, message);
				message = after;
			} while (message && !(*env)->CallBooleanMethod(env, message, async));
		}
	}
	bool due = message && (*env)->GetLongField(env, message, (*env)->GetFieldID(env, (*env)->GetObjectClass(env, message), "when", "J")) <= atl_uptime_ms();
	(*env)->PopLocalFrame(env, NULL);
	return due;
}
#endif

void atl_upcall_display_changed(const struct ui_display *display)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 16); // backends call it from the base JNI frame
	atl_display_apply(env, NULL, display);
	// and each app's copy
	jclass manager = (*env)->FindClass(env, "android/atl/ATLLoadedAppManager");
	jobjectArray apps = (*env)->CallStaticObjectMethod(env, manager, _STATIC_METHOD(manager, "loaded", "()[Landroid/atl/ATLLoadedApp;"));
	jclass record_class = (*env)->FindClass(env, "android/atl/ATLLoadedApp");
	jobject system = (*env)->CallStaticObjectMethod(env, record_class, _STATIC_METHOD(record_class, "getSystemApplication", "()Landroid/atl/ATLLoadedApp;"));
	jobject system_config = _GET_OBJ_FIELD(system, "config", "Landroid/content/res/Configuration;");
	atl_display_apply(env, system_config, display);
	for (jsize i = 0; i < (*env)->GetArrayLength(env, apps); i++) {
		jobject app = (*env)->GetObjectArrayElement(env, apps, i);
		jobject config = _GET_OBJ_FIELD(app, "config", "Landroid/content/res/Configuration;");
		atl_display_apply(env, config, display);
		(*env)->DeleteLocalRef(env, config);
		(*env)->DeleteLocalRef(env, app);
	}
	(*env)->PopLocalFrame(env, NULL);
}

struct atl_ref *atl_ref_dup(struct atl_ref *ref)
{
	JNIEnv *env = get_jni_env();
	return (struct atl_ref *)_WEAK_REF((jobject)ref);
}

void atl_ref_free(struct atl_ref *ref)
{
	JNIEnv *env = get_jni_env();
	_WEAK_UNREF((jobject)ref);
}

void atl_upcall_view_measure(struct atl_ref *view, int width_spec, int height_spec)
{
	JNIEnv *env = get_jni_env();
	(*env)->CallVoidMethod(env, (jobject)view, handle_cache.view.measure, width_spec, height_spec);
	clear_app_exception(env);
}

int atl_upcall_view_get_measured(struct atl_ref *view, bool vertical)
{
	JNIEnv *env = get_jni_env();
	return (*env)->CallIntMethod(env, (jobject)view, vertical ? handle_cache.view.getMeasuredHeight : handle_cache.view.getMeasuredWidth);
}

int atl_upcall_view_get_suggested_min(struct atl_ref *view, bool vertical)
{
	JNIEnv *env = get_jni_env();
	return (*env)->CallIntMethod(env, (jobject)view, vertical ? handle_cache.view.getSuggestedMinimumHeight : handle_cache.view.getSuggestedMinimumWidth);
}

void atl_upcall_view_get_old_specs(struct atl_ref *view, int *width_spec, int *height_spec)
{
	JNIEnv *env = get_jni_env();
	*width_spec = _GET_INT_FIELD((jobject)view, "oldWidthMeasureSpec");
	*height_spec = _GET_INT_FIELD((jobject)view, "oldHeightMeasureSpec");
}

void atl_upcall_view_layout(struct atl_ref *view, int width, int height)
{
	JNIEnv *env = get_jni_env();
	(*env)->CallVoidMethod(env, (jobject)view, handle_cache.view.layoutInternal, width, height);
	exit_on_exception(env);
}

void atl_upcall_view_draw(struct atl_ref *view, struct gfx_canvas *canvas)
{
	JNIEnv *env = get_jni_env();
	jobject view_obj = (*env)->NewLocalRef(env, (jobject)view);
	if (!view_obj) // collected; its free is posted
		return;
	(*env)->CallVoidMethod(env, view_obj, handle_cache.view.atlDraw, _INTPTR(canvas));
	clear_app_exception(env);
	(*env)->DeleteLocalRef(env, view_obj);
}

void atl_upcall_view_compute_scroll(struct atl_ref *view)
{
	JNIEnv *env = get_jni_env();
	jobject view_obj = (*env)->NewLocalRef(env, (jobject)view);
	if (!view_obj) // collected; its free is posted
		return;
	(*env)->CallVoidMethod(env, view_obj, handle_cache.view.computeScroll);
	exit_on_exception(env);
	(*env)->DeleteLocalRef(env, view_obj);
}

void atl_upcall_window_ready(struct atl_app *app)
{
	activity_window_ready(app);
}

void atl_upcall_global_layout(struct atl_ref *observer)
{
	JNIEnv *env = get_jni_env();
	jobject observer_obj = (*env)->NewLocalRef(env, (jobject)observer);
	if (!observer_obj)
		return;
	(*env)->CallVoidMethod(env, observer_obj, handle_cache.view_tree_observer.dispatchOnGlobalLayout);
	clear_app_exception(env);
	(*env)->DeleteLocalRef(env, observer_obj);
}

bool atl_upcall_pre_draw(struct atl_ref *observer)
{
	JNIEnv *env = get_jni_env();
	jobject observer_obj = (*env)->NewLocalRef(env, (jobject)observer);
	if (!observer_obj)
		return false;
	bool cancelled = (*env)->CallBooleanMethod(env, observer_obj, handle_cache.view_tree_observer.dispatchOnPreDraw);
	if (clear_app_exception(env))
		cancelled = false;
	(*env)->DeleteLocalRef(env, observer_obj);
	return cancelled;
}

void atl_upcall_frame_request(struct ui_window *window)
{
	JNIEnv *env = get_jni_env();
	(*env)->CallStaticVoidMethod(env, handle_cache.window.class, handle_cache.window.atlPostFrame, _INTPTR(window));
	exit_on_exception(env);
}

bool atl_upcall_dialog_result(struct atl_ref *dialog, int which)
{
	JNIEnv *env = get_jni_env();
	jobject dialog_obj = (*env)->NewLocalRef(env, (jobject)dialog);
	if (!dialog_obj) // collected after its close
		return false;
	bool drawn = (*env)->CallBooleanMethod(env, dialog_obj, handle_cache.dialog.atlDialogResult, which);
	if (clear_app_exception(env))
		drawn = false;
	(*env)->DeleteLocalRef(env, dialog_obj);
	return drawn;
}

void atl_upcall_click(struct atl_ref *view)
{
	JNIEnv *env = get_jni_env();
	jobject view_obj = (*env)->NewLocalRef(env, (jobject)view);
	if (!view_obj)
		return;
	if ((*env)->CallBooleanMethod(env, view_obj, handle_cache.view.isClickable))
		(*env)->CallBooleanMethod(env, view_obj, handle_cache.view.performClick);
	clear_app_exception(env);
	(*env)->DeleteLocalRef(env, view_obj);
}

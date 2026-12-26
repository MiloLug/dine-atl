/* Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/os/MessageQueue.java at android-security-10.0.0_r75, Apache License 2.0; see
 * licensing/AOSP.md. */
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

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
	jc_Looper_loop(env);
	exit_on_exception(env);
}

#ifdef ATL_TEST_HOOKS
/* Copyright (C) 2006 The Android Open Source Project: MessageQueue.next's walk past a sync barrier */
bool atl_upcall_looper_message_due(void)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 16);
	jobject looper = jc_Looper_myLooper(env);
	jobject queue = looper ? jc_get_Looper_mQueue(env, looper) : NULL;
	jobject head = queue ? jc_get_MessageQueue_mMessages(env, queue) : NULL;
	jobject message = head;
	// a sync barrier: as MessageQueue.next(), the first asynchronous message after it
	if (head && !jc_get_Message_target(env, head)) {
		do {
			jobject after = jc_get_Message_next(env, message);
			if (message != head)
				(*env)->DeleteLocalRef(env, message);
			message = after;
		} while (message && !jc_Message_isAsynchronous(env, message));
	}
	bool due = message && jc_get_Message_when(env, message) <= atl_uptime_ms();
	(*env)->PopLocalFrame(env, NULL);
	return due;
}

bool atl_upcall_looper_message_waits(void)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 16);
	jobject looper = jc_Looper_myLooper(env);
	jobject queue = looper ? jc_get_Looper_mQueue(env, looper) : NULL;
	jobject head = queue ? jc_get_MessageQueue_mMessages(env, queue) : NULL;
	bool waits = head && jc_get_Message_when(env, head) <= atl_uptime_ms(); // a barrier has a time too
	(*env)->PopLocalFrame(env, NULL);
	return waits;
}
#endif

void atl_upcall_display_changed(const struct ui_display *display)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 16); // backends call it from the base JNI frame
	atl_display_apply(env, NULL, display);
	// and each record's copy
	jobjectArray apps = jc_ATLLoadedAppManager_records(env);
	exit_on_exception(env);
	jobject system = jc_ATLLoadedApp_getSystemApplication(env);
	exit_on_exception(env);
	jobject system_config = jc_get_ATLLoadedApp_config(env, system);
	atl_display_apply(env, system_config, display);
	jsize n_apps = ATL_ONE_PROCESS && !apps ? 0 : (*env)->GetArrayLength(env, apps);
	for (jsize i = 0; i < n_apps; i++) {
		jobject app = (*env)->GetObjectArrayElement(env, apps, i);
		jobject config = jc_get_ATLLoadedApp_config(env, app);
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
	jc_View_measure(env, (jobject)view, width_spec, height_spec);
	clear_app_exception(env);
}

int atl_upcall_view_get_measured(struct atl_ref *view, bool vertical)
{
	JNIEnv *env = get_jni_env();
	int size = vertical ? jc_View_getMeasuredHeight(env, (jobject)view) : jc_View_getMeasuredWidth(env, (jobject)view);
	return clear_app_exception(env) ? 0 : size;
}

int atl_upcall_view_get_suggested_min(struct atl_ref *view, bool vertical)
{
	JNIEnv *env = get_jni_env();
	int size = vertical ? jc_View_getSuggestedMinimumHeight(env, (jobject)view) : jc_View_getSuggestedMinimumWidth(env, (jobject)view);
	return clear_app_exception(env) ? 0 : size;
}

void atl_upcall_view_get_old_specs(struct atl_ref *view, int *width_spec, int *height_spec)
{
	JNIEnv *env = get_jni_env();
	*width_spec = jc_get_View_oldWidthMeasureSpec(env, (jobject)view);
	*height_spec = jc_get_View_oldHeightMeasureSpec(env, (jobject)view);
}

void atl_upcall_view_layout(struct atl_ref *view, int width, int height)
{
	JNIEnv *env = get_jni_env();
	jc_View_layoutInternal(env, (jobject)view, width, height);
	exit_on_exception(env);
}

void atl_upcall_view_draw(struct atl_ref *view, struct gfx_canvas *canvas)
{
	JNIEnv *env = get_jni_env();
	jobject view_obj = (*env)->NewLocalRef(env, (jobject)view);
	if (!view_obj) // collected; its free is posted
		return;
	jc_View_atlDraw(env, view_obj, _INTPTR(canvas));
	clear_app_exception(env);
	(*env)->DeleteLocalRef(env, view_obj);
}

void atl_upcall_view_compute_scroll(struct atl_ref *view)
{
	JNIEnv *env = get_jni_env();
	jobject view_obj = (*env)->NewLocalRef(env, (jobject)view);
	if (!view_obj) // collected; its free is posted
		return;
	jc_View_computeScroll(env, view_obj);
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
	jc_ViewTreeObserver_atlDispatchOnGlobalLayout(env, observer_obj);
	clear_app_exception(env);
	(*env)->DeleteLocalRef(env, observer_obj);
}

bool atl_upcall_pre_draw(struct atl_ref *observer)
{
	JNIEnv *env = get_jni_env();
	jobject observer_obj = (*env)->NewLocalRef(env, (jobject)observer);
	if (!observer_obj)
		return false;
	bool cancelled = jc_ViewTreeObserver_atlDispatchOnPreDraw(env, observer_obj);
	if (clear_app_exception(env))
		cancelled = false;
	(*env)->DeleteLocalRef(env, observer_obj);
	return cancelled;
}

void atl_upcall_frame_request(struct ui_window *window)
{
	JNIEnv *env = get_jni_env();
	jc_Window_atlPostFrame(env, _INTPTR(window));
	exit_on_exception(env);
}

bool atl_upcall_dialog_result(struct atl_ref *dialog, int which)
{
	JNIEnv *env = get_jni_env();
	jobject dialog_obj = (*env)->NewLocalRef(env, (jobject)dialog);
	if (!dialog_obj) // collected after its close
		return false;
	bool drawn = jc_Dialog_atlDialogResult(env, dialog_obj, which);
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
	if (jc_View_isClickable(env, view_obj) && !(*env)->ExceptionCheck(env))
		jc_View_performClick(env, view_obj);
	clear_app_exception(env);
	(*env)->DeleteLocalRef(env, view_obj);
}

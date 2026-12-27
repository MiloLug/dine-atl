/* SPDX-License-Identifier: MIT */

#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_app_AlertDialog.h"
#include "src/api-impl-jni/generated_headers/android_app_Dialog.h"
#include "src/api-impl-jni/util.h"
#include "src/slots/loop.h"
#include "src/slots/ui.h"

#include "app.h"
#include "jni_calls.h"
#include "test_hooks.h"
#include "upcall.h"
#include "windows.h"

#define SAME(java, slot) _Static_assert(android_app_AlertDialog_##java == (slot), #java)
SAME(CHECK_NONE, UI_ALERT_CHECK_NONE);
SAME(CHECK_SINGLE, UI_ALERT_CHECK_SINGLE);
SAME(CHECK_MULTI, UI_ALERT_CHECK_MULTI);
SAME(PROGRESS_NONE, UI_ALERT_PROGRESS_NONE);
SAME(PROGRESS_SPINNER, UI_ALERT_PROGRESS_SPINNER);
SAME(PROGRESS_BAR, UI_ALERT_PROGRESS_BAR);
_Static_assert(android_app_Dialog_RESULT_CANCEL == UI_DIALOG_CANCEL, "RESULT_CANCEL");

JNIEXPORT jlong JNICALL Java_android_app_Dialog_nativeInit(JNIEnv *env, jobject this)
{
	jobject context = jc_get_Dialog_context(env, this);
	struct atl_app *app = atl_app_of(env, context);
	(*env)->DeleteLocalRef(env, context);
	if (!app) // a context of a package that isn't running
		app = atl_app_current();
	return app ? _INTPTR(ui_dialog_new(app, (struct atl_ref *)_WEAK_REF(this))) : 0;
}

// n strings for free_strings; NULL for a NULL array and with an exception pending
static char **get_strings(JNIEnv *env, jobjectArray array, int *n)
{
	*n = 0;
	if (!array || (*env)->ExceptionCheck(env))
		return NULL;
	*n = (*env)->GetArrayLength(env, array);
	char **strings = calloc(*n + 1, sizeof(*strings));
	for (int i = 0; i < *n && !(*env)->ExceptionCheck(env); i++) {
		jstring string = (*env)->GetObjectArrayElement(env, array, i);
		strings[i] = jstring_to_utf8(env, string);
		(*env)->DeleteLocalRef(env, string);
	}
	return strings;
}

static void free_strings(char **strings, int n)
{
	for (int i = 0; i < n; i++)
		free(strings[i]);
	free(strings);
}

static bool *get_booleans(JNIEnv *env, jbooleanArray array)
{
	if (!array || (*env)->ExceptionCheck(env))
		return NULL;
	int n = (*env)->GetArrayLength(env, array);
	bool *values = calloc(n + 1, sizeof(*values));
	jboolean *elements = (*env)->GetBooleanArrayElements(env, array, NULL);
	for (int i = 0; elements && i < n; i++)
		values[i] = elements[i];
	if (elements)
		(*env)->ReleaseBooleanArrayElements(env, array, elements, JNI_ABORT);
	return values;
}

JNIEXPORT void JNICALL Java_android_app_AlertDialog_nativeShow(JNIEnv *env, jobject this, jlong ptr, jstring title, jstring message,
                                                               jobjectArray items, jint check, jbooleanArray checked, jint progress,
                                                               jboolean indeterminate, jint value, jint max, jboolean panel,
                                                               jboolean content, jboolean light, jobjectArray buttons,
                                                               jbooleanArray disabled, jboolean cancelable)
{
	struct ui_window *dialog = _PTR(ptr);
	int n_items, n_buttons;
	char *title_chars = jstring_to_utf8(env, title), *message_chars = jstring_to_utf8(env, message);
	char **item_chars = get_strings(env, items, &n_items), **labels = get_strings(env, buttons, &n_buttons);
	bool *checks = NULL, *off = NULL;
	if ((*env)->ExceptionCheck(env))
		goto release;
	checks = get_booleans(env, checked);
	off = get_booleans(env, disabled);
	if ((*env)->ExceptionCheck(env))
		goto release;
	struct ui_alert alert = {
		.title = title_chars,
		.message = message_chars,
		.items = (const char *const *)item_chars,
		.n_items = n_items,
		.check = check,
		.checked = checks,
		.progress = progress,
		.indeterminate = indeterminate,
		.value = value,
		.max = max,
		.panel = panel,
		.content = content,
		.light = light,
		.cancelable = cancelable,
	};
	for (int i = 0; i < 3; i++) {
		alert.buttons[i] = labels[i];
		alert.disabled[i] = off[i];
	}
	ui_dialog_show(dialog, &alert);
	windows_chrome_changed(dialog);
release:
	free(title_chars);
	free(message_chars);
	free_strings(item_chars, n_items);
	free_strings(labels, n_buttons);
	free(checks);
	free(off);
}

JNIEXPORT void JNICALL Java_android_app_AlertDialog_nativeSetButton(JNIEnv *env, jobject this, jlong ptr, jint which, jstring label, jboolean enabled)
{
	char *chars = jstring_to_utf8(env, label);
	if (!chars && (*env)->ExceptionCheck(env))
		return;
	ui_dialog_set_button(_PTR(ptr), which, chars, enabled);
	free(chars);
	windows_chrome_changed(_PTR(ptr));
}

JNIEXPORT void JNICALL Java_android_app_AlertDialog_nativeSetProgress(JNIEnv *env, jobject this, jlong ptr, jint value, jint max, jboolean indeterminate, jboolean restyled)
{
	ui_dialog_set_progress(_PTR(ptr), value, max, indeterminate);
	if (restyled)
		windows_chrome_changed(_PTR(ptr));
}

JNIEXPORT void JNICALL Java_android_app_AlertDialog_nativeSetCanceledOnTouchOutside(JNIEnv *env, jobject this, jlong ptr, jboolean cancel)
{
	ui_dialog_set_cancel_on_touch_outside(_PTR(ptr), cancel);
}

JNIEXPORT void JNICALL Java_android_app_AlertDialog_nativeClose(JNIEnv *env, jobject this, jlong ptr)
{
	ui_dialog_close(_PTR(ptr));
}

static void free_dialog(void *dialog)
{
	atl_test_dialog_freed();
	ui_dialog_free(dialog);
}

// the finalizer thread, of no app
JNIEXPORT void JNICALL Java_android_app_AlertDialog_nativeFree(JNIEnv *env, jclass class, jlong ptr)
{
	struct ui_window *dialog = _PTR(ptr);
	if (!loop_main_post(atl_app_loop(ui_window_app(dialog)), free_dialog, dialog))
		fprintf(stderr, "atl: an alert of an app that ended stays allocated\n");
}

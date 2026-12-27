/* SPDX-License-Identifier: MIT */
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLClipboard.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "app.h"
#include "clipboard_service.h"
#include "system_hooks.h"
#include "upcall.h"
#include "watchdog.h"

static jobjectArray strings_of(JNIEnv *env, const struct system_clip *clip)
{
	const char *fields[] = {clip->text, clip->html, clip->uri};
	jobjectArray strings = (*env)->NewObjectArray(env, 3, jc_class(env, JC_CLASS_String), NULL);
	for (int i = 0; strings && i < 3 && !(*env)->ExceptionCheck(env); i++) {
		jstring string = utf8_to_jstring(env, fields[i]);
		if (string)
			(*env)->SetObjectArrayElement(env, strings, i, string);
		(*env)->DeleteLocalRef(env, string);
	}
	return strings;
}

static struct system_clip clip_of(JNIEnv *env, jstring text, jstring html, jstring uri)
{
	return (struct system_clip){jstring_to_utf8(env, text), jstring_to_utf8(env, html), jstring_to_utf8(env, uri)};
}

JNIEXPORT jlong JNICALL Java_android_atl_ATLClipboard_nativeCount(JNIEnv *env, jclass class)
{
	return atl_system_clipboard_count();
}

JNIEXPORT jbooleanArray JNICALL Java_android_atl_ATLClipboard_nativeKinds(JNIEnv *env, jclass class)
{
	bool text, html, uri;
	atl_system_clipboard_kinds(&text, &html, &uri);
	jbooleanArray kinds = (*env)->NewBooleanArray(env, 3);
	if (kinds)
		(*env)->SetBooleanArrayRegion(env, kinds, 0, 3, (jboolean[]){text, html, uri});
	return kinds;
}

JNIEXPORT jobjectArray JNICALL Java_android_atl_ATLClipboard_nativeRead(JNIEnv *env, jclass class)
{
	struct system_clip clip;
	struct atl_app *app = loop_main_current() ? atl_app_current() : NULL;
	if (app) // iOS may ask the person first, for as long as they take
		atl_watch_person(app, true);
	bool found = atl_system_clipboard_read(&clip);
	if (app)
		atl_watch_person(app, false);
	if (!found)
		return NULL;
	jobjectArray strings = strings_of(env, &clip);
	system_clip_free(&clip);
	return strings;
}

JNIEXPORT jlong JNICALL Java_android_atl_ATLClipboard_nativeWrite(JNIEnv *env, jclass class, jstring text, jstring html, jstring uri)
{
	struct system_clip clip = clip_of(env, text, html, uri);
	if ((*env)->ExceptionCheck(env)) {
		system_clip_free(&clip);
		return 0;
	}
	uint64_t count = atl_system_clipboard_write(&clip);
	system_clip_free(&clip);
	// not every backend tells of Dine's own writes; a second notice of a count is ignored
	atl_upcall_clipboard_changed();
	return count;
}

JNIEXPORT void JNICALL Java_android_atl_ATLClipboard_nativeWatch(JNIEnv *env, jclass class, jlong app, jboolean watch)
{
	clipboard_service_watch(_PTR(app), watch);
}

void clipboard_service_deliver(struct atl_app *app, uint64_t count)
{
	JNIEnv *env = get_jni_env();
	jc_ATLClipboard_hostChanged(env, app->record, count);
	exit_on_exception(env);
}

#ifdef ATL_TEST_HOOKS
#include "src/api-impl-jni/generated_headers/android_atl_ATLTestHooks.h"

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_setClipboard(JNIEnv *env, jclass class, jboolean test)
{
	atl_test_system_set_clipboard(test);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_hostCopy(JNIEnv *env, jclass class, jstring text, jstring html, jstring uri)
{
	struct system_clip clip = clip_of(env, text, html, uri);
	if ((*env)->ExceptionCheck(env)) {
		system_clip_free(&clip);
		return;
	}
	atl_test_system_host_copy(&clip);
	system_clip_free(&clip);
}

JNIEXPORT jobjectArray JNICALL Java_android_atl_ATLTestHooks_hostItem(JNIEnv *env, jclass class)
{
	struct system_clip clip;
	if (!atl_test_system_host_item(&clip))
		return NULL;
	jobjectArray strings = strings_of(env, &clip);
	system_clip_free(&clip);
	return strings;
}
#endif

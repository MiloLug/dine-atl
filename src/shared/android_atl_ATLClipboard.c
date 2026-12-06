#include <string.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLClipboard.h"
#include "src/api-impl-jni/util.h"

#include "app.h"
#include "clipboard_service.h"
#include "system_hooks.h"
#include "upcall.h"

JNIEXPORT jlong JNICALL Java_android_atl_ATLClipboard_nativeCount(JNIEnv *env, jclass class)
{
	return atl_system_clipboard_count();
}

JNIEXPORT jint JNICALL Java_android_atl_ATLClipboard_nativeKinds(JNIEnv *env, jclass class)
{
	bool text = false, html = false, uri = false;
	atl_system_clipboard_kinds(&text, &html, &uri);
	return (text ? android_atl_ATLClipboard_KIND_TEXT : 0) | (html ? android_atl_ATLClipboard_KIND_HTML : 0) |
	       (uri ? android_atl_ATLClipboard_KIND_URI : 0);
}

static jstring string_or_null(JNIEnv *env, const char *string)
{
	return string ? _JSTRING(string) : NULL;
}

// {text, html, uri}, or NULL for an empty clip
static jobjectArray clip_to_java(JNIEnv *env, const struct system_clip *clip)
{
	if (!clip->text && !clip->html && !clip->uri)
		return NULL;
	jobjectArray array = (*env)->NewObjectArray(env, 3, (*env)->FindClass(env, "java/lang/String"), NULL);
	const char *fields[] = {clip->text, clip->html, clip->uri};
	for (int i = 0; i < 3; i++) {
		jstring string = string_or_null(env, fields[i]);
		(*env)->SetObjectArrayElement(env, array, i, string);
		if (string)
			(*env)->DeleteLocalRef(env, string);
	}
	return array;
}

JNIEXPORT jobjectArray JNICALL Java_android_atl_ATLClipboard_nativeRead(JNIEnv *env, jclass class)
{
	struct system_clip clip = {0};
	atl_system_clipboard_read(&clip);
	jobjectArray array = clip_to_java(env, &clip);
	system_clip_free(&clip);
	return array;
}

static char *utf8_or_null(JNIEnv *env, jstring string)
{
	if (!string)
		return NULL;
	const char *chars = (*env)->GetStringUTFChars(env, string, NULL);
	char *copy = strdup(chars);
	(*env)->ReleaseStringUTFChars(env, string, chars);
	return copy;
}

static struct system_clip clip_from_java(JNIEnv *env, jstring text, jstring html, jstring uri)
{
	return (struct system_clip){utf8_or_null(env, text), utf8_or_null(env, html), utf8_or_null(env, uri)};
}

JNIEXPORT jlong JNICALL Java_android_atl_ATLClipboard_nativeWrite(JNIEnv *env, jclass class, jstring text, jstring html, jstring uri)
{
	struct system_clip clip = clip_from_java(env, text, html, uri);
	uint64_t count = atl_system_clipboard_write(&clip);
	system_clip_free(&clip);
	return count;
}

JNIEXPORT void JNICALL Java_android_atl_ATLClipboard_nativeChanged(JNIEnv *env, jclass class)
{
	atl_upcall_clipboard_changed();
}

JNIEXPORT void JNICALL Java_android_atl_ATLClipboard_nativeWatch(JNIEnv *env, jclass class, jlong app, jboolean watch)
{
	clipboard_service_watch(_PTR(app), watch);
}

void clipboard_service_deliver(struct atl_app *app, uint64_t count)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 4); // posted callbacks run in the base JNI frame, which never pops
	jclass class = (*env)->FindClass(env, "android/atl/ATLClipboard");
	(*env)->CallStaticVoidMethod(env, class, _STATIC_METHOD(class, "hostChanged", "(Landroid/atl/ATLLoadedApp;J)V"), app->record,
	                             (jlong)count);
	exit_on_exception(env);
	(*env)->PopLocalFrame(env, NULL);
}

#ifdef ATL_TEST_HOOKS
JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_setClipboard(JNIEnv *env, jclass class, jboolean test)
{
	atl_test_system_set_clipboard(test);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_hostCopy(JNIEnv *env, jclass class, jstring text, jstring html, jstring uri)
{
	struct system_clip clip = clip_from_java(env, text, html, uri);
	atl_test_system_host_copy(&clip);
	system_clip_free(&clip);
}

JNIEXPORT jobjectArray JNICALL Java_android_atl_ATLTestHooks_hostItem(JNIEnv *env, jclass class)
{
	struct system_clip clip;
	atl_test_system_host_item(&clip);
	jobjectArray array = clip_to_java(env, &clip);
	system_clip_free(&clip);
	return array;
}
#endif

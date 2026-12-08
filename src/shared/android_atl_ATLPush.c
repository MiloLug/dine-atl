#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLPush.h"
#include "src/api-impl-jni/util.h"
#include "src/slots/system.h"

#include "app.h"
#include "push_service.h"
#include "upcall.h"

JNIEXPORT jboolean JNICALL Java_android_atl_ATLPush_nativeAvailable(JNIEnv *env, jclass class)
{
	return system_push_available();
}

JNIEXPORT void JNICALL Java_android_atl_ATLPush_nativeExport(JNIEnv *env, jclass class, jlong app, jstring pkg)
{
	const char *chars = (*env)->GetStringUTFChars(env, pkg, NULL);
	push_service_export(_PTR(app), chars);
	(*env)->ReleaseStringUTFChars(env, pkg, chars);
}

JNIEXPORT void JNICALL Java_android_atl_ATLPush_nativeRegister(JNIEnv *env, jclass class, jstring pkg, jstring token)
{
	const char *pkg_chars = (*env)->GetStringUTFChars(env, pkg, NULL);
	const char *token_chars = (*env)->GetStringUTFChars(env, token, NULL);
	system_push_register(pkg_chars, token_chars);
	(*env)->ReleaseStringUTFChars(env, pkg, pkg_chars);
	(*env)->ReleaseStringUTFChars(env, token, token_chars);
}

void push_service_deliver(const struct push_delivery *delivery)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 8); // posted callbacks run in the base JNI frame, which never pops
	jclass class = (*env)->FindClass(env, "android/atl/ATLPush");
	jstring token = _JSTRING(delivery->token);
	if (delivery->endpoint) {
		(*env)->CallStaticVoidMethod(env, class, _STATIC_METHOD(class, "endpoint", "(Landroid/atl/ATLLoadedApp;Ljava/lang/String;Ljava/lang/String;)V"),
		                             delivery->app->record, token, _JSTRING(delivery->endpoint));
	} else {
		jbyteArray message = (*env)->NewByteArray(env, delivery->len);
		(*env)->SetByteArrayRegion(env, message, 0, delivery->len, delivery->message);
		(*env)->CallStaticVoidMethod(env, class, _STATIC_METHOD(class, "message", "(Landroid/atl/ATLLoadedApp;Ljava/lang/String;[B)V"),
		                             delivery->app->record, token, message);
	}
	exit_on_exception(env);
	(*env)->PopLocalFrame(env, NULL);
}

#ifdef ATL_TEST_HOOKS
JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_pushEndpoint(JNIEnv *env, jclass class, jstring pkg, jstring token, jstring endpoint)
{
	const char *pkg_chars = (*env)->GetStringUTFChars(env, pkg, NULL);
	const char *token_chars = (*env)->GetStringUTFChars(env, token, NULL);
	const char *endpoint_chars = (*env)->GetStringUTFChars(env, endpoint, NULL);
	atl_upcall_push_endpoint(pkg_chars, token_chars, endpoint_chars);
	(*env)->ReleaseStringUTFChars(env, pkg, pkg_chars);
	(*env)->ReleaseStringUTFChars(env, token, token_chars);
	(*env)->ReleaseStringUTFChars(env, endpoint, endpoint_chars);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_pushMessage(JNIEnv *env, jclass class, jstring pkg, jstring token, jbyteArray message)
{
	const char *pkg_chars = (*env)->GetStringUTFChars(env, pkg, NULL);
	const char *token_chars = (*env)->GetStringUTFChars(env, token, NULL);
	jsize len = (*env)->GetArrayLength(env, message);
	jbyte *bytes = (*env)->GetByteArrayElements(env, message, NULL);
	atl_upcall_push_message(pkg_chars, token_chars, bytes, len);
	(*env)->ReleaseByteArrayElements(env, message, bytes, JNI_ABORT);
	(*env)->ReleaseStringUTFChars(env, pkg, pkg_chars);
	(*env)->ReleaseStringUTFChars(env, token, token_chars);
}
#endif

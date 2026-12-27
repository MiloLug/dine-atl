/* SPDX-License-Identifier: MIT */
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLPush.h"
#include "src/api-impl-jni/util.h"
#include "src/slots/system.h"
#include "jni_calls.h"

#include "app.h"
#include "push_service.h"
#include "upcall.h"

JNIEXPORT jboolean JNICALL Java_android_atl_ATLPush_nativeAvailable(JNIEnv *env, jclass class)
{
	return system_push_available();
}

JNIEXPORT void JNICALL Java_android_atl_ATLPush_nativeExport(JNIEnv *env, jclass class, jlong app, jstring package_jstr)
{
	char *package = jstring_to_utf8(env, package_jstr);
	if (!package && (*env)->ExceptionCheck(env))
		return;
	push_service_export(_PTR(app), package);
	free(package);
}

JNIEXPORT void JNICALL Java_android_atl_ATLPush_nativeRegister(JNIEnv *env, jclass class, jstring package_jstr, jstring token_jstr)
{
	char *package = jstring_to_utf8(env, package_jstr), *token = jstring_to_utf8(env, token_jstr);
	if ((*env)->ExceptionCheck(env)) {
		free(package);
		free(token);
		return;
	}
	system_push_register(package, token);
	free(package);
	free(token);
}

void push_service_deliver(const struct push_delivery *delivery)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, 4); // posted callbacks run in the base JNI frame, which never pops
	jstring token = utf8_to_jstring(env, delivery->token);
	if (token && delivery->endpoint) {
		jstring endpoint = utf8_to_jstring(env, delivery->endpoint);
		if (endpoint)
			jc_ATLPush_endpoint(env, delivery->app->record, token, endpoint);
	} else if (token) {
		jbyteArray message = (*env)->NewByteArray(env, delivery->len);
		if (message) {
			(*env)->SetByteArrayRegion(env, message, 0, delivery->len, delivery->message);
			jc_ATLPush_message(env, delivery->app->record, token, message);
		}
	}
	exit_on_exception(env);
	(*env)->PopLocalFrame(env, NULL);
}

#ifdef ATL_TEST_HOOKS
#include "src/api-impl-jni/generated_headers/android_atl_ATLTestHooks.h"

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_pushEndpoint(JNIEnv *env, jclass class, jstring package_jstr, jstring token_jstr,
                                                                  jstring endpoint_jstr)
{
	char *package = jstring_to_utf8(env, package_jstr), *token = jstring_to_utf8(env, token_jstr);
	char *endpoint = jstring_to_utf8(env, endpoint_jstr);
	if ((*env)->ExceptionCheck(env)) {
		free(package);
		free(token);
		free(endpoint);
		return;
	}
	atl_upcall_push_endpoint(package, token, endpoint);
	free(package);
	free(token);
	free(endpoint);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_pushMessage(JNIEnv *env, jclass class, jstring package_jstr, jstring token_jstr,
                                                                 jbyteArray message)
{
	char *package = jstring_to_utf8(env, package_jstr), *token = jstring_to_utf8(env, token_jstr);
	jbyte *bytes = (*env)->ExceptionCheck(env) ? NULL : (*env)->GetByteArrayElements(env, message, NULL);
	if (bytes) {
		jsize len = (*env)->GetArrayLength(env, message);
		atl_upcall_push_message(package, token, bytes, len);
		(*env)->ReleaseByteArrayElements(env, message, bytes, JNI_ABORT);
	}
	free(package);
	free(token);
}
#endif

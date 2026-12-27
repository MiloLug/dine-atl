/* SPDX-License-Identifier: MIT */
#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLKeystore.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"
#include "src/slots/system.h"

static void throw_failed(JNIEnv *env)
{
	(*env)->ThrowNew(env, jc_class(env, JC_CLASS_KeyStoreException), "System error");
}

/* The backends take no NULL. */
static bool null_thrown(JNIEnv *env, jstring s, const char *message)
{
	if (s)
		return false;
	(*env)->ThrowNew(env, jc_class(env, JC_CLASS_NullPointerException), message);
	return true;
}

JNIEXPORT void JNICALL Java_android_atl_ATLKeystore_put(JNIEnv *env, jclass class, jstring package, jstring alias, jbyteArray blob)
{
	if (null_thrown(env, package, "package == null") || null_thrown(env, alias, "alias == null"))
		return;
	char *pkg = jstring_to_utf8(env, package);
	char *name = jstring_to_utf8(env, alias);
	jbyte *bytes = (*env)->ExceptionCheck(env) ? NULL : (*env)->GetByteArrayElements(env, blob, NULL);
	if (!bytes) {
		free(pkg);
		free(name);
		return;
	}
	jsize len = (*env)->GetArrayLength(env, blob);
	bool ok = system_keystore_put(pkg, name, bytes, len);
	(*env)->ReleaseByteArrayElements(env, blob, bytes, JNI_ABORT);
	free(pkg);
	free(name);
	if (!ok)
		throw_failed(env);
}

JNIEXPORT jobject JNICALL Java_android_atl_ATLKeystore_get(JNIEnv *env, jclass class, jstring package, jstring alias)
{
	if (null_thrown(env, package, "package == null") || null_thrown(env, alias, "alias == null"))
		return NULL;
	char *pkg = jstring_to_utf8(env, package);
	char *name = jstring_to_utf8(env, alias);
	if ((*env)->ExceptionCheck(env)) {
		free(pkg);
		free(name);
		return NULL;
	}
	void *blob = NULL;
	size_t len = 0;
	int64_t created_ms = -1;
	enum system_keystore_found found = system_keystore_get(pkg, name, &blob, &len, &created_ms);
	free(pkg);
	free(name);
	if (found == SYSTEM_KEYSTORE_FAILED)
		throw_failed(env);
	if (found != SYSTEM_KEYSTORE_FOUND)
		return NULL;
	jbyteArray array = (*env)->NewByteArray(env, len);
	if (array)
		(*env)->SetByteArrayRegion(env, array, 0, len, blob);
	free(blob);
	return array ? jc_ATLKeystore_Entry_new(env, array, (jlong)created_ms) : NULL;
}

JNIEXPORT void JNICALL Java_android_atl_ATLKeystore_delete(JNIEnv *env, jclass class, jstring package, jstring alias)
{
	if (null_thrown(env, package, "package == null") || null_thrown(env, alias, "alias == null"))
		return;
	char *pkg = jstring_to_utf8(env, package);
	char *name = jstring_to_utf8(env, alias);
	if ((*env)->ExceptionCheck(env)) {
		free(pkg);
		free(name);
		return;
	}
	bool ok = system_keystore_delete(pkg, name);
	free(pkg);
	free(name);
	if (!ok)
		throw_failed(env);
}

JNIEXPORT jobjectArray JNICALL Java_android_atl_ATLKeystore_aliases(JNIEnv *env, jclass class, jstring package)
{
	if (null_thrown(env, package, "package == null"))
		return NULL;
	char *pkg = jstring_to_utf8(env, package);
	if (!pkg && (*env)->ExceptionCheck(env))
		return NULL;
	char **aliases = NULL;
	size_t n = 0;
	bool ok = system_keystore_aliases(pkg, &aliases, &n);
	free(pkg);
	if (!ok) {
		throw_failed(env);
		return NULL;
	}
	jobjectArray array = (*env)->NewObjectArray(env, n, jc_class(env, JC_CLASS_String), NULL);
	for (size_t i = 0; i < n; i++) {
		jstring alias = !(*env)->ExceptionCheck(env) ? utf8_to_jstring(env, aliases[i]) : NULL;
		if (alias)
			(*env)->SetObjectArrayElement(env, array, i, alias);
		(*env)->DeleteLocalRef(env, alias);
		free(aliases[i]);
	}
	free(aliases);
	return array;
}

JNIEXPORT void JNICALL Java_android_atl_ATLKeystore_clear(JNIEnv *env, jclass class, jstring package)
{
	if (null_thrown(env, package, "package == null"))
		return;
	char *pkg = jstring_to_utf8(env, package);
	if (!pkg && (*env)->ExceptionCheck(env))
		return;
	bool ok = system_keystore_clear(pkg);
	free(pkg);
	if (!ok)
		throw_failed(env);
}

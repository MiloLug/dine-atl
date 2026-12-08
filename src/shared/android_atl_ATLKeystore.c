#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLKeystore.h"
#include "src/api-impl-jni/util.h"
#include "src/slots/system.h"

static void throw_failed(JNIEnv *env)
{
	(*env)->ThrowNew(env, (*env)->FindClass(env, "java/security/KeyStoreException"), "System error");
}

/* The backends take no NULL. */
static bool null_thrown(JNIEnv *env, jstring s, const char *message)
{
	if (s)
		return false;
	(*env)->ThrowNew(env, (*env)->FindClass(env, "java/lang/NullPointerException"), message);
	return true;
}

JNIEXPORT void JNICALL Java_android_atl_ATLKeystore_put(JNIEnv *env, jclass class, jstring package, jstring alias, jbyteArray blob)
{
	if (null_thrown(env, package, "package == null") || null_thrown(env, alias, "alias == null"))
		return;
	char *pkg = jstring_to_utf8(env, package);
	char *name = jstring_to_utf8(env, alias);
	jsize len = (*env)->GetArrayLength(env, blob);
	jbyte *bytes = (*env)->GetByteArrayElements(env, blob, NULL);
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
	(*env)->SetByteArrayRegion(env, array, 0, len, blob);
	free(blob);
	jclass entry = (*env)->FindClass(env, "android/atl/ATLKeystore$Entry");
	return (*env)->NewObject(env, entry, _METHOD(entry, "<init>", "([BJ)V"), array, (jlong)created_ms);
}

JNIEXPORT void JNICALL Java_android_atl_ATLKeystore_delete(JNIEnv *env, jclass class, jstring package, jstring alias)
{
	if (null_thrown(env, package, "package == null") || null_thrown(env, alias, "alias == null"))
		return;
	char *pkg = jstring_to_utf8(env, package);
	char *name = jstring_to_utf8(env, alias);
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
	char **aliases = NULL;
	size_t n = 0;
	bool ok = system_keystore_aliases(pkg, &aliases, &n);
	free(pkg);
	if (!ok) {
		throw_failed(env);
		return NULL;
	}
	jobjectArray array = (*env)->NewObjectArray(env, n, (*env)->FindClass(env, "java/lang/String"), NULL);
	for (size_t i = 0; i < n; i++) {
		jstring alias = utf8_to_jstring(env, aliases[i]);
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
	bool ok = system_keystore_clear(pkg);
	free(pkg);
	if (!ok)
		throw_failed(env);
}

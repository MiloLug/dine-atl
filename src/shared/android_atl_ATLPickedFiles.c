/* SPDX-License-Identifier: MIT */
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLPickedFiles.h"
#include "src/api-impl-jni/util.h"
#include "src/slots/shell.h"

#include "picked_files.h"

// modes[0] gets the grant's modes
JNIEXPORT jstring JNICALL Java_android_atl_ATLPickedFiles_nativeFind(JNIEnv *env, jclass class, jlong app, jlong id, jintArray modes)
{
	char *path;
	int grant_modes;
	if (!picked_files_find(_PTR(app), id, &path, &grant_modes))
		return NULL;
	jstring string = utf8_to_jstring(env, path);
	free(path);
	if (string)
		(*env)->SetIntArrayRegion(env, modes, 0, 1, &grant_modes);
	return string;
}

// false: the host has no type registry; else mime[0] is the registry's answer
JNIEXPORT jboolean JNICALL Java_android_atl_ATLPickedFiles_nativeMimeOf(JNIEnv *env, jclass class, jstring path, jobjectArray mime)
{
	char *utf8 = jstring_to_utf8(env, path), *answer = NULL;
	if (!utf8 && (*env)->ExceptionCheck(env))
		return false;
	bool known = shell_mime_of(utf8, &answer);
	free(utf8);
	if (answer) {
		jstring string = utf8_to_jstring(env, answer);
		if (string)
			(*env)->SetObjectArrayElement(env, mime, 0, string);
		(*env)->DeleteLocalRef(env, string);
		free(answer);
	}
	return known;
}

#ifdef ATL_TEST_HOOKS
#include "src/api-impl-jni/generated_headers/android_atl_ATLTestHooks.h"

#include "app.h"

JNIEXPORT jlong JNICALL Java_android_atl_ATLTestHooks_nativeGrantPicked(JNIEnv *env, jclass class, jobject context, jstring path, jint modes)
{
	// an app that never runs: never ends, never asks
	static char other;
	struct atl_app *app = context ? atl_app_of(env, context) : (struct atl_app *)&other;
	char *utf8 = jstring_to_utf8(env, path);
	if (!utf8 && (*env)->ExceptionCheck(env))
		return 0;
	uint64_t id = picked_files_grant(app, utf8, modes, 0);
	free(utf8);
	return id;
}
#endif

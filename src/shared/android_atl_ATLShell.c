/* SPDX-License-Identifier: MIT */
#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLShell.h"
#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "fd_path.h"
#include "picked_files.h"
#include "shell_hooks.h"

_Static_assert(SHELL_PICK_OPEN == android_atl_ATLShell_PICK_OPEN && SHELL_PICK_CREATE == android_atl_ATLShell_PICK_CREATE,
               "ATLShell's pick kinds are the slot's");

JNIEXPORT jboolean JNICALL Java_android_atl_ATLShell_nativeOpensScheme(JNIEnv *env, jclass class, jstring scheme)
{
	char *utf8 = jstring_to_utf8(env, scheme);
	if (!utf8 && (*env)->ExceptionCheck(env))
		return false;
	bool opens = atl_shell_opens_scheme(utf8);
	free(utf8);
	return opens;
}

JNIEXPORT jboolean JNICALL Java_android_atl_ATLShell_nativeOpensFiles(JNIEnv *env, jclass class)
{
	return atl_shell_opens_files();
}

JNIEXPORT void JNICALL Java_android_atl_ATLShell_nativeOpenUri(JNIEnv *env, jclass class, jlong app, jstring uri)
{
	char *utf8 = jstring_to_utf8(env, uri);
	if (!utf8 && (*env)->ExceptionCheck(env))
		return;
	atl_shell_open_uri(_PTR(app), utf8);
	free(utf8);
}

JNIEXPORT void JNICALL Java_android_atl_ATLShell_nativeOpenFile(JNIEnv *env, jclass class, jlong app, jstring path, jstring mime)
{
	char *path_utf8 = jstring_to_utf8(env, path), *mime_utf8 = jstring_to_utf8(env, mime);
	if ((*env)->ExceptionCheck(env)) {
		free(path_utf8);
		free(mime_utf8);
		return;
	}
	atl_shell_open_file(_PTR(app), path_utf8, mime_utf8);
	free(path_utf8);
	free(mime_utf8);
}

JNIEXPORT jboolean JNICALL Java_android_atl_ATLShell_nativeShares(JNIEnv *env, jclass class)
{
	return atl_shell_shares();
}

// one file per index of paths, names and mimes
JNIEXPORT void JNICALL Java_android_atl_ATLShell_nativeShare(JNIEnv *env, jclass class, jlong app, jstring text, jstring subject,
                                                             jobjectArray paths, jobjectArray names, jobjectArray mimes)
{
	int n = (*env)->GetArrayLength(env, paths);
	struct shell_share_file *files = calloc(n + 1, sizeof(*files));
	if (!files)
		abort();
	for (int i = 0; i < n && !(*env)->ExceptionCheck(env); i++) {
		jstring path = (*env)->GetObjectArrayElement(env, paths, i), name = (*env)->GetObjectArrayElement(env, names, i),
		        mime = (*env)->GetObjectArrayElement(env, mimes, i);
		files[i] = (struct shell_share_file){jstring_to_utf8(env, path), jstring_to_utf8(env, name), jstring_to_utf8(env, mime)};
		(*env)->DeleteLocalRef(env, path);
		(*env)->DeleteLocalRef(env, name);
		(*env)->DeleteLocalRef(env, mime);
	}
	struct shell_share share = {jstring_to_utf8(env, text), jstring_to_utf8(env, subject), files, n};
	if (!(*env)->ExceptionCheck(env))
		atl_shell_share(_PTR(app), &share);
	for (int i = 0; i < n; i++) {
		free((char *)files[i].path);
		free((char *)files[i].name);
		free((char *)files[i].mime);
	}
	free(files);
	free((char *)share.text);
	free((char *)share.subject);
}

// false: the app ended, nothing shows
JNIEXPORT jboolean JNICALL Java_android_atl_ATLShell_nativePick(JNIEnv *env, jclass class, jlong app, jlong request, jint kind,
                                                                jobjectArray mimes, jstring name, jboolean multiple, jint modes)
{
	int n = (*env)->GetArrayLength(env, mimes);
	char **utf8 = calloc(n + 1, sizeof(*utf8));
	if (!utf8)
		abort();
	for (int i = 0; i < n && !(*env)->ExceptionCheck(env); i++) {
		jstring mime = (*env)->GetObjectArrayElement(env, mimes, i);
		utf8[i] = jstring_to_utf8(env, mime);
		(*env)->DeleteLocalRef(env, mime);
	}
	char *name_utf8 = jstring_to_utf8(env, name);
	bool asked = !(*env)->ExceptionCheck(env) && picked_files_ask(_PTR(app), request, modes);
	if (asked)
		atl_shell_pick(_PTR(app), request, kind, (const char *const *)utf8, n, name_utf8, multiple);
	for (int i = 0; i < n; i++)
		free(utf8[i]);
	free(utf8);
	free(name_utf8);
	return asked;
}

void picked_files_deliver(struct atl_app *app, uint64_t request, const uint64_t *ids, char *const *paths, int n)
{
	JNIEnv *env = get_jni_env();
	(*env)->PushLocalFrame(env, n + 8); // posted callbacks run in the base JNI frame, which never pops
	jlongArray id_array = (*env)->NewLongArray(env, n);
	if (id_array)
		(*env)->SetLongArrayRegion(env, id_array, 0, n, (const jlong *)ids);
	jobjectArray path_array = id_array ? (*env)->NewObjectArray(env, n, jc_class(env, JC_CLASS_String), NULL) : NULL;
	for (int i = 0; path_array && i < n && !(*env)->ExceptionCheck(env); i++) {
		jstring path = utf8_to_jstring(env, paths[i]);
		if (path)
			(*env)->SetObjectArrayElement(env, path_array, i, path);
	}
	if (!(*env)->ExceptionCheck(env))
		jc_ATLShell_picked(env, (jlong)request, id_array, path_array);
	exit_on_exception(env);
	(*env)->PopLocalFrame(env, NULL);
}

JNIEXPORT jstring JNICALL Java_android_atl_ATLShell_nativeFdPath(JNIEnv *env, jclass class, jint fd)
{
	char *path = atl_fd_path(fd);
	jstring string = path ? utf8_to_jstring(env, path) : NULL;
	free(path);
	return string;
}

#ifdef ATL_TEST_HOOKS
#include "src/api-impl-jni/generated_headers/android_atl_ATLTestHooks.h"

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_setShell(JNIEnv *env, jclass class, jboolean test)
{
	atl_test_shell_set(test);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_shellOpens(JNIEnv *env, jclass class, jobjectArray schemes, jboolean files)
{
	int n = schemes ? (*env)->GetArrayLength(env, schemes) : 0;
	char **utf8 = calloc(n + 1, sizeof(*utf8));
	for (int i = 0; i < n && !(*env)->ExceptionCheck(env); i++) {
		jstring scheme = (*env)->GetObjectArrayElement(env, schemes, i);
		utf8[i] = jstring_to_utf8(env, scheme);
		(*env)->DeleteLocalRef(env, scheme);
	}
	if (!(*env)->ExceptionCheck(env))
		atl_test_shell_opens((const char *const *)utf8, n, files);
	for (int i = 0; i < n; i++)
		free(utf8[i]);
	free(utf8);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_shellShares(JNIEnv *env, jclass class, jboolean shares)
{
	atl_test_shell_shares(shares);
}

JNIEXPORT jboolean JNICALL Java_android_atl_ATLTestHooks_shellAnswerPick(JNIEnv *env, jclass class, jobjectArray paths)
{
	int n = paths ? (*env)->GetArrayLength(env, paths) : 0;
	char **utf8 = calloc(n + 1, sizeof(*utf8));
	if (!utf8)
		abort();
	for (int i = 0; i < n && !(*env)->ExceptionCheck(env); i++) {
		jstring path = (*env)->GetObjectArrayElement(env, paths, i);
		utf8[i] = jstring_to_utf8(env, path);
		(*env)->DeleteLocalRef(env, path);
	}
	bool answered = !(*env)->ExceptionCheck(env) && atl_test_shell_answer_pick((const char *const *)utf8, n);
	for (int i = 0; i < n; i++)
		free(utf8[i]);
	free(utf8);
	return answered;
}

JNIEXPORT jstring JNICALL Java_android_atl_ATLTestHooks_shellLog(JNIEnv *env, jclass class)
{
	char *log = malloc(ATL_TEST_SHELL_LOG + sizeof("overflow\n"));
	if (!log)
		abort();
	atl_test_shell_take_log(log, ATL_TEST_SHELL_LOG + sizeof("overflow\n"));
	jstring string = utf8_to_jstring(env, log);
	free(log);
	return string;
}
#endif

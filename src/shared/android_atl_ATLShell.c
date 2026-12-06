#include <stdlib.h>

#include "src/api-impl-jni/defines.h"
#include "src/api-impl-jni/generated_headers/android_atl_ATLShell.h"
#include "src/api-impl-jni/util.h"

#include "fd_path.h"
#include "shell_hooks.h"

JNIEXPORT jboolean JNICALL Java_android_atl_ATLShell_nativeOpensScheme(JNIEnv *env, jclass class, jstring scheme)
{
	char *utf8 = jstring_to_utf8(env, scheme);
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
	atl_shell_open_uri(_PTR(app), utf8);
	free(utf8);
}

JNIEXPORT void JNICALL Java_android_atl_ATLShell_nativeOpenFile(JNIEnv *env, jclass class, jlong app, jstring path, jstring mime)
{
	char *path_utf8 = jstring_to_utf8(env, path), *mime_utf8 = jstring_to_utf8(env, mime);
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
	for (int i = 0; i < n; i++) {
		jstring path = (*env)->GetObjectArrayElement(env, paths, i), name = (*env)->GetObjectArrayElement(env, names, i),
		        mime = (*env)->GetObjectArrayElement(env, mimes, i);
		files[i] = (struct shell_share_file){jstring_to_utf8(env, path), jstring_to_utf8(env, name), jstring_to_utf8(env, mime)};
		(*env)->DeleteLocalRef(env, path);
		(*env)->DeleteLocalRef(env, name);
		(*env)->DeleteLocalRef(env, mime);
	}
	struct shell_share share = {jstring_to_utf8(env, text), jstring_to_utf8(env, subject), files, n};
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
	for (int i = 0; i < n; i++) {
		jstring scheme = (*env)->GetObjectArrayElement(env, schemes, i);
		utf8[i] = jstring_to_utf8(env, scheme);
		(*env)->DeleteLocalRef(env, scheme);
	}
	atl_test_shell_opens((const char *const *)utf8, n, files);
	for (int i = 0; i < n; i++)
		free(utf8[i]);
	free(utf8);
}

JNIEXPORT void JNICALL Java_android_atl_ATLTestHooks_shellShares(JNIEnv *env, jclass class, jboolean shares)
{
	atl_test_shell_shares(shares);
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

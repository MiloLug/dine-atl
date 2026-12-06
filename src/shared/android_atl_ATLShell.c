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

/* SPDX-License-Identifier: MIT */
#define _GNU_SOURCE // asprintf
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "src/api-impl-jni/util.h"
#include "jni_calls.h"

#include "failure_exception.h"

// what the app's overrides, or a full heap, threw
static bool cleared(JNIEnv *env)
{
	bool pending = (*env)->ExceptionCheck(env);
	(*env)->ExceptionClear(env);
	return pending;
}

// the heap is full: no Java object may be made
static char *out_of_memory_summary(JNIEnv *env, jobject error)
{
	char *message = jstring_to_utf8(env, jc_Throwable_getMessage(env, error));
	if (cleared(env)) {
		free(message);
		message = NULL;
	}
	char *summary;
	if (asprintf(&summary, "java.lang.OutOfMemoryError%s%s", message ? ": " : "", message ?: "") < 0)
		summary = NULL;
	free(message);
	return summary;
}

static char *text_at(JNIEnv *env, jobjectArray texts, int i)
{
	char *text = jstring_to_utf8(env, (*env)->GetObjectArrayElement(env, texts, i));
	cleared(env);
	return text;
}

struct atl_failed_exception atl_failure_describe(JNIEnv *env, jthrowable exception)
{
	struct atl_failed_exception failed = {.code = ATL_FAILURE_EXCEPTION};
	(*env)->PushLocalFrame(env, 16);

	jobject out_of_memory = jc_ATLFailures_outOfMemory(env, exception);
	if (cleared(env))
		out_of_memory = NULL;
	if (out_of_memory)
		failed.code = ATL_FAILURE_OUT_OF_MEMORY;
	else if (jc_ATLFailures_lacksNativeCode(env, exception) && !(*env)->ExceptionCheck(env))
		failed.code = ATL_FAILURE_NO_NATIVE_CODE;
	cleared(env);

	jobjectArray texts = jc_ATLFailures_describe(env, exception);
	if (!cleared(env) && texts) {
		failed.summary = text_at(env, texts, 0);
		failed.details = text_at(env, texts, 1);
	} else {
		if (out_of_memory)
			failed.summary = out_of_memory_summary(env, out_of_memory);
		failed.details = strdup("no stack trace: there was no memory to make it");
	}
	cleared(env);

	(*env)->PopLocalFrame(env, NULL);
	return failed;
}

void atl_failed_exception_free(struct atl_failed_exception *failed)
{
	free(failed->summary);
	free(failed->details);
}

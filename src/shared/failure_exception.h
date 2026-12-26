/* SPDX-License-Identifier: MIT */
#ifndef SHARED_FAILURE_EXCEPTION_H
#define SHARED_FAILURE_EXCEPTION_H

#include <jni.h>

#include "failure.h"

/* An uncaught exception for struct atl_failure. */
struct atl_failed_exception {
	enum atl_failure_code code; // A01, A02 or A09
	char *summary, *details;    // NULL without the memory for them
};

/* With no exception pending, and none is left. It calls Java, methods the app overrides among them, so
 * it comes before the thread is marked stopping: from then on nothing answers. */
struct atl_failed_exception atl_failure_describe(JNIEnv *env, jthrowable exception);
void atl_failed_exception_free(struct atl_failed_exception *failed);

#endif

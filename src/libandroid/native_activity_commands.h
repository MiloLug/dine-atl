// SPDX-License-Identifier: MIT
#ifndef NATIVE_ACTIVITY_COMMANDS_H
#define NATIVE_ACTIVITY_COMMANDS_H

#include "src/api-impl-jni/native_activity.h"

enum native_activity_command {
	FINISH,
	SET_WINDOW_FORMAT,
	SET_WINDOW_FLAGS,
	SHOW_SOFT_INPUT,
	HIDE_SOFT_INPUT,
};

/* On any thread. In android_app_NativeActivity.c, whose library loads libandroid and so comes first. */
void native_activity_post(ANativeActivity *activity, enum native_activity_command command, int32_t arg1, int32_t arg2);

#endif

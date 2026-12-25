/*
 * Portions Copyright (C) 2010 The Android Open Source Project, from
 * native/android/native_activity.cpp at android-17.0.0_r2,
 * Apache License 2.0; see licensing/AOSP.md.
 */
#include "native_activity_commands.h"

// here, not with the rest of NativeActivity: apps may look them up in libandroid.so

void ANativeActivity_finish(ANativeActivity *activity)
{
	native_activity_post(activity, FINISH, 0, 0);
}

void ANativeActivity_setWindowFormat(ANativeActivity *activity, int32_t format)
{
	native_activity_post(activity, SET_WINDOW_FORMAT, format, 0);
}

void ANativeActivity_setWindowFlags(ANativeActivity *activity, uint32_t add_flags, uint32_t remove_flags)
{
	native_activity_post(activity, SET_WINDOW_FLAGS, add_flags, add_flags | remove_flags);
}

void ANativeActivity_showSoftInput(ANativeActivity *activity, uint32_t flags)
{
	native_activity_post(activity, SHOW_SOFT_INPUT, flags, 0);
}

void ANativeActivity_hideSoftInput(ANativeActivity *activity, uint32_t flags)
{
	native_activity_post(activity, HIDE_SOFT_INPUT, flags, 0);
}

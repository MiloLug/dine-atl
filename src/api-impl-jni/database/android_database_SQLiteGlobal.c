/*
 * Portions Copyright (C) 2007 The Android Open Source Project, from frameworks/base
 * core/jni/android_database_SQLiteGlobal.cpp at android-17.0.0_r2, Apache License 2.0; see
 * licensing/AOSP.md.
 */
#include <limits.h>
#include <sqlite3.h>

#include "src/api-impl-jni/generated_headers/android_database_sqlite_SQLiteGlobal.h"

/* Copyright (C) 2007 The Android Open Source Project */
JNIEXPORT jint JNICALL Java_android_database_sqlite_SQLiteGlobal_nativeReleaseMemory(JNIEnv *env, jclass class)
{
	return sqlite3_release_memory(INT_MAX);
}

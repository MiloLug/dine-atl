/*
 * Copyright (C) 2011 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * From core/jni/android_database_SQLiteGlobal.cpp at android-security-10.0.0_r75,
 * ported to C for dine-atl.
 */

#include <jni.h>
#include <sqlite3.h>

#include "src/api-impl-jni/generated_headers/android_database_sqlite_SQLiteGlobal.h"

// The soft heap limit of AOSP, which isn't set here: the process shares SQLite with code that ran before.
#define SOFT_HEAP_LIMIT (8 * 1024 * 1024)

JNIEXPORT jint JNICALL Java_android_database_sqlite_SQLiteGlobal_nativeReleaseMemory(JNIEnv *env, jclass clazz)
{
	return sqlite3_release_memory(SOFT_HEAP_LIMIT);
}

/*
 * Portions Copyright (C) 2007 The Android Open Source Project, from frameworks/base
 * core/jni/android_database_SQLiteCommon.h at android-17.0.0_r2, Apache License 2.0; see licensing/AOSP.md.
 */
#ifndef ANDROID_DATABASE_SQLITE_COMMON_H
#define ANDROID_DATABASE_SQLITE_COMMON_H

#include <jni.h>
#include <sqlite3.h>

/* Each throws the exception of a SQLite result code, unless one is already pending. The messages are
 * standard UTF-8; NULL for none. */
void throw_sqlite_error(JNIEnv *env, sqlite3 *db, const char *message); // db's last error
void throw_sqlite_errcode(JNIEnv *env, int errcode, const char *sqlite_message, const char *message);
void throw_sqlite_message(JNIEnv *env, const char *message); // no SQLite error: a plain SQLiteException

#endif

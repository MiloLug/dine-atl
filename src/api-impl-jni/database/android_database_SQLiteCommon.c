/*
 * Portions Copyright (C) 2011 The Android Open Source Project, from frameworks/base
 * core/jni/android_database_SQLiteCommon.cpp at android-17.0.0_r2, Apache License 2.0; see
 * licensing/AOSP.md.
 */
#define _GNU_SOURCE // asprintf
#include <stdio.h>
#include <stdlib.h>

#include "../util.h"
#include "android_database_SQLiteCommon.h"
#include "jni_calls.h"

/* Copyright (C) 2011 The Android Open Source Project */
static const struct {
	int code;
	const char *name;
} error_names[] = {
	{4, "SQLITE_ABORT"},
	{23, "SQLITE_AUTH"},
	{5, "SQLITE_BUSY"},
	{14, "SQLITE_CANTOPEN"},
	{19, "SQLITE_CONSTRAINT"},
	{11, "SQLITE_CORRUPT"},
	{101, "SQLITE_DONE"},
	{16, "SQLITE_EMPTY"},
	{1, "SQLITE_ERROR"},
	{24, "SQLITE_FORMAT"},
	{13, "SQLITE_FULL"},
	{2, "SQLITE_INTERNAL"},
	{9, "SQLITE_INTERRUPT"},
	{10, "SQLITE_IOERR"},
	{6, "SQLITE_LOCKED"},
	{20, "SQLITE_MISMATCH"},
	{21, "SQLITE_MISUSE"},
	{22, "SQLITE_NOLFS"},
	{7, "SQLITE_NOMEM"},
	{26, "SQLITE_NOTADB"},
	{12, "SQLITE_NOTFOUND"},
	{27, "SQLITE_NOTICE"},
	{0, "SQLITE_OK"},
	{3, "SQLITE_PERM"},
	{15, "SQLITE_PROTOCOL"},
	{25, "SQLITE_RANGE"},
	{8, "SQLITE_READONLY"},
	{100, "SQLITE_ROW"},
	{17, "SQLITE_SCHEMA"},
	{18, "SQLITE_TOOBIG"},
	{28, "SQLITE_WARNING"},
	{516, "SQLITE_ABORT_ROLLBACK"},
	{261, "SQLITE_BUSY_RECOVERY"},
	{517, "SQLITE_BUSY_SNAPSHOT"},
	{1038, "SQLITE_CANTOPEN_CONVPATH"},
	{782, "SQLITE_CANTOPEN_FULLPATH"},
	{526, "SQLITE_CANTOPEN_ISDIR"},
	{270, "SQLITE_CANTOPEN_NOTEMPDIR"},
	{275, "SQLITE_CONSTRAINT_CHECK"},
	{531, "SQLITE_CONSTRAINT_COMMITHOOK"},
	{787, "SQLITE_CONSTRAINT_FOREIGNKEY"},
	{1043, "SQLITE_CONSTRAINT_FUNCTION"},
	{1299, "SQLITE_CONSTRAINT_NOTNULL"},
	{1555, "SQLITE_CONSTRAINT_PRIMARYKEY"},
	{2579, "SQLITE_CONSTRAINT_ROWID"},
	{1811, "SQLITE_CONSTRAINT_TRIGGER"},
	{2067, "SQLITE_CONSTRAINT_UNIQUE"},
	{2323, "SQLITE_CONSTRAINT_VTAB"},
	{267, "SQLITE_CORRUPT_VTAB"},
	{3338, "SQLITE_IOERR_ACCESS"},
	{2826, "SQLITE_IOERR_BLOCKED"},
	{3594, "SQLITE_IOERR_CHECKRESERVEDLOCK"},
	{4106, "SQLITE_IOERR_CLOSE"},
	{6666, "SQLITE_IOERR_CONVPATH"},
	{2570, "SQLITE_IOERR_DELETE"},
	{5898, "SQLITE_IOERR_DELETE_NOENT"},
	{4362, "SQLITE_IOERR_DIR_CLOSE"},
	{1290, "SQLITE_IOERR_DIR_FSYNC"},
	{1802, "SQLITE_IOERR_FSTAT"},
	{1034, "SQLITE_IOERR_FSYNC"},
	{6410, "SQLITE_IOERR_GETTEMPPATH"},
	{3850, "SQLITE_IOERR_LOCK"},
	{6154, "SQLITE_IOERR_MMAP"},
	{3082, "SQLITE_IOERR_NOMEM"},
	{2314, "SQLITE_IOERR_RDLOCK"},
	{266, "SQLITE_IOERR_READ"},
	{5642, "SQLITE_IOERR_SEEK"},
	{5130, "SQLITE_IOERR_SHMLOCK"},
	{5386, "SQLITE_IOERR_SHMMAP"},
	{4618, "SQLITE_IOERR_SHMOPEN"},
	{4874, "SQLITE_IOERR_SHMSIZE"},
	{522, "SQLITE_IOERR_SHORT_READ"},
	{1546, "SQLITE_IOERR_TRUNCATE"},
	{2058, "SQLITE_IOERR_UNLOCK"},
	{778, "SQLITE_IOERR_WRITE"},
	{262, "SQLITE_LOCKED_SHAREDCACHE"},
	{539, "SQLITE_NOTICE_RECOVER_ROLLBACK"},
	{283, "SQLITE_NOTICE_RECOVER_WAL"},
	{256, "SQLITE_OK_LOAD_PERMANENTLY"},
	{520, "SQLITE_READONLY_CANTLOCK"},
	{1032, "SQLITE_READONLY_DBMOVED"},
	{264, "SQLITE_READONLY_RECOVERY"},
	{776, "SQLITE_READONLY_ROLLBACK"},
	{284, "SQLITE_WARNING_AUTOINDEX"},
};

static const char *error_name(int errcode)
{
	for (size_t i = 0; i < sizeof(error_names) / sizeof(error_names[0]); i++) {
		if (error_names[i].code == errcode)
			return error_names[i].name;
	}
	return NULL;
}

/* Copyright (C) 2011 The Android Open Source Project */
static jobject new_exception(JNIEnv *env, int errcode, jstring message)
{
	switch (errcode & 0xff) { // the primary code of an extended one
		case SQLITE_IOERR:
			return jc_SQLiteDiskIOException_new(env, message);
		case SQLITE_CORRUPT:
		case SQLITE_NOTADB:
			return jc_SQLiteDatabaseCorruptException_new(env, message);
		case SQLITE_CONSTRAINT:
			return jc_SQLiteConstraintException_new(env, message);
		case SQLITE_ABORT:
			return jc_SQLiteAbortException_new(env, message);
		case SQLITE_DONE:
			return jc_SQLiteDoneException_new(env, message);
		case SQLITE_FULL:
			return jc_SQLiteFullException_new(env, message);
		case SQLITE_MISUSE:
			return jc_SQLiteMisuseException_new(env, message);
		case SQLITE_PERM:
			return jc_SQLiteAccessPermException_new(env, message);
		case SQLITE_BUSY:
			return jc_SQLiteDatabaseLockedException_new(env, message);
		case SQLITE_LOCKED:
			return jc_SQLiteTableLockedException_new(env, message);
		case SQLITE_READONLY:
			return jc_SQLiteReadOnlyDatabaseException_new(env, message);
		case SQLITE_CANTOPEN:
			return jc_SQLiteCantOpenDatabaseException_new(env, message);
		case SQLITE_TOOBIG:
			return jc_SQLiteBlobTooBigException_new(env, message);
		case SQLITE_RANGE:
			return jc_SQLiteBindOrColumnIndexOutOfRangeException_new(env, message);
		case SQLITE_NOMEM:
			return jc_SQLiteOutOfMemoryException_new(env, message);
		case SQLITE_MISMATCH:
			return jc_SQLiteDatatypeMismatchException_new(env, message);
		case SQLITE_INTERRUPT:
			return jc_OperationCanceledException_new(env, message);
		default:
			return jc_SQLiteException_new(env, message);
	}
}

void throw_sqlite_errcode(JNIEnv *env, int errcode, const char *sqlite_message, const char *message)
{
	if ((*env)->ExceptionCheck(env))
		return;

	char *full = NULL;
	if (sqlite_message && (errcode & 0xff) != SQLITE_DONE) {
		const char *name = error_name(errcode);
		if (asprintf(&full, "%s (code %d%s%s)%s%s", sqlite_message, errcode, name ? " " : "", name ? name : "",
		             message ? ": " : "", message ? message : "") < 0)
			full = NULL;
	}
	jstring text = utf8_to_jstring(env, full ? full : message);
	free(full);
	if ((*env)->ExceptionCheck(env))
		return;
	jobject exception = new_exception(env, errcode, text);
	if (exception)
		(*env)->Throw(env, exception);
}

void throw_sqlite_error(JNIEnv *env, sqlite3 *db, const char *message)
{
	throw_sqlite_errcode(env, sqlite3_extended_errcode(db), sqlite3_errmsg(db), message);
}

void throw_sqlite_message(JNIEnv *env, const char *message)
{
	throw_sqlite_errcode(env, SQLITE_OK, "unknown error", message);
}

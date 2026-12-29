/*
 * Portions Copyright (C) 2011 The Android Open Source Project, from frameworks/base
 * core/jni/android_database_SQLiteConnection.cpp at android-security-10.0.0_r75, and
 * Copyright (C) 2007 The Android Open Source Project, from platform/external/sqlite
 * android/sqlite3_android.cpp at android-17.0.0_r2, Apache License 2.0; see licensing/AOSP.md.
 */
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unicode/ucol.h>
#include <unistd.h>

#include "../util.h"
#include "android_database_SQLiteCommon.h"
#include "jni_calls.h"
#include "src/api-impl-jni/generated_headers/android_database_sqlite_SQLiteConnection.h"

#define TAG "SQLiteConnection"

// Registry and app databases have writers in other processes and pools, which hold them for a commit.
#define BUSY_TIMEOUT_MS 2500
// bytes of a value or row: SQLite's default, which Android keeps; Apple's build allows twice that
#define MAX_LENGTH 1000000000

// SQLiteDatabase.java's open flags
#define OPEN_READONLY       0x00000001
#define CREATE_IF_NECESSARY 0x10000000

struct connection {
	sqlite3 *db;
	char *label;
	atomic_bool canceled; // set by the cancelling thread while another one steps
	UVersionInfo unicode_version;
};

static struct connection *to_connection(jlong pointer)
{
	return (struct connection *)(intptr_t)pointer;
}

static sqlite3_stmt *to_statement(jlong pointer)
{
	return (sqlite3_stmt *)(intptr_t)pointer;
}

/* Copyright (C) 2007 The Android Open Source Project */
static int collate(void *collator, int length1, const void *text1, int length2, const void *text2)
{
	UCharIterator iterator1, iterator2;
	uiter_setUTF8(&iterator1, text1, length1);
	uiter_setUTF8(&iterator2, text2, length2);
	UErrorCode status = U_ZERO_ERROR;
	return ucol_strcollIter(collator, &iterator1, &iterator2, &status);
}

static void close_collator(void *collator)
{
	ucol_close(collator);
}

/* Copyright (C) 2007 The Android Open Source Project */
static int register_collation(sqlite3 *db, const char *name, const char *locale, UCollationStrength strength, UVersionInfo version)
{
	UErrorCode status = U_ZERO_ERROR;
	UCollator *collator = ucol_open(locale, &status);
	if (U_FAILURE(status)) {
		android_log_printf(ANDROID_LOG_ERROR, TAG, "no collator for '%s': %s", locale, u_errorName(status));
		return SQLITE_ERROR;
	}
	ucol_setStrength(collator, strength);
	ucol_getVersion(collator, version);
	int err = sqlite3_create_collation_v2(db, name, SQLITE_UTF8, collator, collate, close_collator);
	if (err != SQLITE_OK) // SQLite calls the destructor of a collation only once it has it
		ucol_close(collator);
	return err;
}

static int on_trace(unsigned type, void *context, void *statement, void *detail)
{
	struct connection *connection = context;
	if (type == SQLITE_TRACE_STMT) {
		android_log_printf(ANDROID_LOG_VERBOSE, "SQLiteStatements", "%s: \"%s\"\n", connection->label, (const char *)detail);
	} else {
		android_log_printf(ANDROID_LOG_VERBOSE, "SQLiteTime", "%s: \"%s\" took %0.3f ms\n", connection->label,
		                   sqlite3_sql(statement), *(sqlite3_int64 *)detail * 0.000001);
	}
	return 0;
}

static int on_progress(void *context)
{
	struct connection *connection = context;
	return atomic_load(&connection->canceled);
}

/* Copyright (C) 2011 The Android Open Source Project */
JNIEXPORT jlong JNICALL Java_android_database_sqlite_SQLiteConnection_nativeOpen(JNIEnv *env, jclass class, jstring path_string, jint open_flags, jstring label, jboolean enable_trace, jboolean enable_profile)
{
	int flags;
	if (open_flags & CREATE_IF_NECESSARY)
		flags = SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE;
	else if (open_flags & OPEN_READONLY)
		flags = SQLITE_OPEN_READONLY;
	else
		flags = SQLITE_OPEN_READWRITE;

	sqlite3 *db = NULL;
	char *path = jstring_to_utf8(env, path_string);
	if (!path && (*env)->ExceptionCheck(env))
		return 0;
	int err = path ? sqlite3_open_v2(path, &db, flags, NULL) : SQLITE_NOMEM;
	free(path);
	if (err != SQLITE_OK) {
		throw_sqlite_errcode(env, db ? sqlite3_extended_errcode(db) : err, "unknown error", "Could not open database");
		sqlite3_close(db);
		return 0;
	}

	sqlite3_limit(db, SQLITE_LIMIT_LENGTH, MAX_LENGTH);
	sqlite3_db_config(db, SQLITE_DBCONFIG_DEFENSIVE, 0, NULL); // Apple's build has it on, Android's off

	struct connection *connection = NULL;
	const char *failure = NULL;
	UVersionInfo unicode_version, localized_version;
	// UNICODE keeps this root order, whatever the locale.
	if ((flags & SQLITE_OPEN_READWRITE) && sqlite3_db_readonly(db, NULL)) {
		failure = "Could not open the database in read/write mode.";
	} else if (sqlite3_busy_timeout(db, BUSY_TIMEOUT_MS) != SQLITE_OK) {
		failure = "Could not set busy timeout";
	} else if (register_collation(db, "UNICODE", "", UCOL_TERTIARY, unicode_version) != SQLITE_OK
	           || register_collation(db, "LOCALIZED", "", UCOL_PRIMARY, localized_version) != SQLITE_OK) {
		failure = "Could not register the collations";
	} else {
		connection = calloc(1, sizeof(*connection));
		if (!connection)
			failure = "Out of memory";
	}
	if (failure) {
		throw_sqlite_error(env, db, failure);
		sqlite3_close(db);
		return 0;
	}

	connection->db = db;
	memcpy(connection->unicode_version, unicode_version, sizeof(unicode_version));
	connection->label = jstring_to_utf8(env, label);
	if ((*env)->ExceptionCheck(env)) {
		sqlite3_close(db);
		free(connection);
		return 0;
	}
	unsigned trace = (enable_trace ? SQLITE_TRACE_STMT : 0) | (enable_profile ? SQLITE_TRACE_PROFILE : 0);
	if (trace)
		sqlite3_trace_v2(db, trace, on_trace, connection);
	return (intptr_t)connection;
}

/* Copyright (C) 2011 The Android Open Source Project */
JNIEXPORT void JNICALL Java_android_database_sqlite_SQLiteConnection_nativeClose(JNIEnv *env, jclass class, jlong connection_ptr)
{
	struct connection *connection = to_connection(connection_ptr);
	if (!connection)
		return;
	if (sqlite3_close(connection->db) != SQLITE_OK) { // a statement is left: the handle stays valid
		throw_sqlite_error(env, connection->db, "Could not close db.");
		return;
	}
	free(connection->label);
	free(connection);
}

/* Copyright (C) 2011 The Android Open Source Project */
static void call_custom_function(sqlite3_context *context, int argc, sqlite3_value **argv)
{
	JNIEnv *env = get_jni_env();
	// The callback may replace the function, and with it the global reference.
	jobject function = (*env)->NewLocalRef(env, sqlite3_user_data(context));
	jobjectArray args = (*env)->NewObjectArray(env, argc, jc_class(env, JC_CLASS_String), NULL);
	for (int i = 0; args && i < argc && !(*env)->ExceptionCheck(env); i++) {
		const jchar *text = sqlite3_value_text16(argv[i]);
		if (!text)
			continue; // SQL's NULL
		jstring arg = (*env)->NewString(env, text, sqlite3_value_bytes16(argv[i]) / sizeof(jchar));
		if (arg)
			(*env)->SetObjectArrayElement(env, args, i, arg);
		(*env)->DeleteLocalRef(env, arg);
	}
	if (!(*env)->ExceptionCheck(env))
		jc_SQLiteCustomFunction_dispatchCallback(env, function, args);
	clear_app_exception(env);
	(*env)->DeleteLocalRef(env, args);
	(*env)->DeleteLocalRef(env, function);
}

static void release_custom_function(void *function)
{
	JNIEnv *env = get_jni_env();
	(*env)->DeleteGlobalRef(env, function);
}

/* Copyright (C) 2011 The Android Open Source Project */
JNIEXPORT void JNICALL Java_android_database_sqlite_SQLiteConnection_nativeRegisterCustomFunction(JNIEnv *env, jclass class, jlong connection_ptr, jobject function)
{
	struct connection *connection = to_connection(connection_ptr);
	char *name = jstring_to_utf8(env, jc_get_SQLiteCustomFunction_name(env, function));
	if (!name && (*env)->ExceptionCheck(env))
		return;
	int num_args = jc_get_SQLiteCustomFunction_numArgs(env, function);
	// On failure SQLite calls the destructor itself.
	int err = sqlite3_create_function_v2(connection->db, name, num_args, SQLITE_UTF16, (*env)->NewGlobalRef(env, function),
	                                     call_custom_function, NULL, NULL, release_custom_function);
	free(name);
	if (err != SQLITE_OK)
		throw_sqlite_error(env, connection->db, NULL);
}

JNIEXPORT jstring JNICALL Java_android_database_sqlite_SQLiteConnection_nativeRegisterLocalizedCollators(JNIEnv *env, jclass class, jlong connection_ptr, jstring locale_string)
{
	struct connection *connection = to_connection(connection_ptr);
	char *locale = jstring_to_utf8(env, locale_string);
	if (!locale && (*env)->ExceptionCheck(env))
		return NULL;
	UVersionInfo version;
	int err = locale ? register_collation(connection->db, "LOCALIZED", locale, UCOL_PRIMARY, version) : SQLITE_NOMEM;
	free(locale);
	if (err != SQLITE_OK) {
		throw_sqlite_errcode(env, err, sqlite3_errstr(err), "Could not register the localized collation");
		return NULL;
	}
	char localized[U_MAX_VERSION_STRING_LENGTH], unicode[U_MAX_VERSION_STRING_LENGTH];
	u_versionToString(version, localized);
	u_versionToString(connection->unicode_version, unicode);
	char versions[2 * U_MAX_VERSION_STRING_LENGTH];
	snprintf(versions, sizeof(versions), "%s %s", localized, unicode);
	return (*env)->NewStringUTF(env, versions);
}

/* Copyright (C) 2011 The Android Open Source Project */
JNIEXPORT jlong JNICALL Java_android_database_sqlite_SQLiteConnection_nativePrepareStatement(JNIEnv *env, jclass class, jlong connection_ptr, jstring sql_string)
{
	struct connection *connection = to_connection(connection_ptr);
	jsize length = (*env)->GetStringLength(env, sql_string);
	const jchar *sql = (*env)->GetStringChars(env, sql_string, NULL);
	if (!sql)
		return 0;
	sqlite3_stmt *statement = NULL;
	int err = sqlite3_prepare16_v2(connection->db, sql, length * sizeof(jchar), &statement, NULL);
	(*env)->ReleaseStringChars(env, sql_string, sql);
	if (err == SQLITE_OK)
		return (intptr_t)statement;

	static const char prefix[] = ", while compiling: ";
	char *query = jstring_to_utf8(env, sql_string);
	if (!query && (*env)->ExceptionCheck(env))
		return 0;
	char *message = query ? malloc(sizeof(prefix) + strlen(query)) : NULL;
	if (message) {
		strcpy(message, prefix);
		strcat(message, query);
	}
	throw_sqlite_error(env, connection->db, message);
	free(message);
	free(query);
	return 0;
}

JNIEXPORT void JNICALL Java_android_database_sqlite_SQLiteConnection_nativeFinalizeStatement(JNIEnv *env, jclass class, jlong connection_ptr, jlong statement_ptr)
{
	sqlite3_finalize(to_statement(statement_ptr)); // its result is the last step's error, already reported
}

JNIEXPORT jint JNICALL Java_android_database_sqlite_SQLiteConnection_nativeGetParameterCount(JNIEnv *env, jclass class, jlong connection_ptr, jlong statement_ptr)
{
	return sqlite3_bind_parameter_count(to_statement(statement_ptr));
}

JNIEXPORT jboolean JNICALL Java_android_database_sqlite_SQLiteConnection_nativeIsReadOnly(JNIEnv *env, jclass class, jlong connection_ptr, jlong statement_ptr)
{
	return sqlite3_stmt_readonly(to_statement(statement_ptr)) != 0;
}

JNIEXPORT jint JNICALL Java_android_database_sqlite_SQLiteConnection_nativeGetColumnCount(JNIEnv *env, jclass class, jlong connection_ptr, jlong statement_ptr)
{
	return sqlite3_column_count(to_statement(statement_ptr));
}

JNIEXPORT jstring JNICALL Java_android_database_sqlite_SQLiteConnection_nativeGetColumnName(JNIEnv *env, jclass class, jlong connection_ptr, jlong statement_ptr, jint index)
{
	return utf8_to_jstring(env, sqlite3_column_name(to_statement(statement_ptr), index));
}

static void check_bind(JNIEnv *env, jlong connection_ptr, int err)
{
	if (err != SQLITE_OK)
		throw_sqlite_error(env, to_connection(connection_ptr)->db, NULL);
}

JNIEXPORT void JNICALL Java_android_database_sqlite_SQLiteConnection_nativeBindNull(JNIEnv *env, jclass class, jlong connection_ptr, jlong statement_ptr, jint index)
{
	check_bind(env, connection_ptr, sqlite3_bind_null(to_statement(statement_ptr), index));
}

JNIEXPORT void JNICALL Java_android_database_sqlite_SQLiteConnection_nativeBindLong(JNIEnv *env, jclass class, jlong connection_ptr, jlong statement_ptr, jint index, jlong value)
{
	check_bind(env, connection_ptr, sqlite3_bind_int64(to_statement(statement_ptr), index, value));
}

JNIEXPORT void JNICALL Java_android_database_sqlite_SQLiteConnection_nativeBindDouble(JNIEnv *env, jclass class, jlong connection_ptr, jlong statement_ptr, jint index, jdouble value)
{
	check_bind(env, connection_ptr, sqlite3_bind_double(to_statement(statement_ptr), index, value));
}

/* Copyright (C) 2011 The Android Open Source Project */
JNIEXPORT void JNICALL Java_android_database_sqlite_SQLiteConnection_nativeBindString(JNIEnv *env, jclass class, jlong connection_ptr, jlong statement_ptr, jint index, jstring value)
{
	jsize length = (*env)->GetStringLength(env, value);
	const jchar *text = (*env)->GetStringCritical(env, value, NULL);
	if (!text)
		return;
	int err = sqlite3_bind_text16(to_statement(statement_ptr), index, text, length * sizeof(jchar), SQLITE_TRANSIENT);
	(*env)->ReleaseStringCritical(env, value, text);
	check_bind(env, connection_ptr, err);
}

/* Copyright (C) 2011 The Android Open Source Project */
JNIEXPORT void JNICALL Java_android_database_sqlite_SQLiteConnection_nativeBindBlob(JNIEnv *env, jclass class, jlong connection_ptr, jlong statement_ptr, jint index, jbyteArray value)
{
	jsize length = (*env)->GetArrayLength(env, value);
	void *bytes = (*env)->GetPrimitiveArrayCritical(env, value, NULL);
	if (!bytes)
		return;
	int err = sqlite3_bind_blob(to_statement(statement_ptr), index, bytes, length, SQLITE_TRANSIENT);
	(*env)->ReleasePrimitiveArrayCritical(env, value, bytes, JNI_ABORT);
	check_bind(env, connection_ptr, err);
}

/* Copyright (C) 2011 The Android Open Source Project */
JNIEXPORT void JNICALL Java_android_database_sqlite_SQLiteConnection_nativeResetStatementAndClearBindings(JNIEnv *env, jclass class, jlong connection_ptr, jlong statement_ptr)
{
	sqlite3_stmt *statement = to_statement(statement_ptr);
	int err = sqlite3_reset(statement);
	if (err == SQLITE_OK)
		err = sqlite3_clear_bindings(statement);
	if (err != SQLITE_OK)
		throw_sqlite_error(env, to_connection(connection_ptr)->db, NULL);
}

/* Copyright (C) 2011 The Android Open Source Project */
static bool execute(JNIEnv *env, jlong connection_ptr, jlong statement_ptr)
{
	int err = sqlite3_step(to_statement(statement_ptr));
	if (err == SQLITE_ROW)
		throw_sqlite_message(env, "Queries can be performed using SQLiteDatabase query or rawQuery methods only.");
	else if (err != SQLITE_DONE)
		throw_sqlite_error(env, to_connection(connection_ptr)->db, NULL);
	return err == SQLITE_DONE;
}

JNIEXPORT void JNICALL Java_android_database_sqlite_SQLiteConnection_nativeExecute(JNIEnv *env, jclass class, jlong connection_ptr, jlong statement_ptr)
{
	execute(env, connection_ptr, statement_ptr);
}

/* Copyright (C) 2011 The Android Open Source Project */
JNIEXPORT jint JNICALL Java_android_database_sqlite_SQLiteConnection_nativeExecuteForChangedRowCount(JNIEnv *env, jclass class, jlong connection_ptr, jlong statement_ptr)
{
	return execute(env, connection_ptr, statement_ptr) ? sqlite3_changes(to_connection(connection_ptr)->db) : -1;
}

/* Copyright (C) 2011 The Android Open Source Project */
JNIEXPORT jlong JNICALL Java_android_database_sqlite_SQLiteConnection_nativeExecuteForLastInsertedRowId(JNIEnv *env, jclass class, jlong connection_ptr, jlong statement_ptr)
{
	sqlite3 *db = to_connection(connection_ptr)->db;
	return execute(env, connection_ptr, statement_ptr) && sqlite3_changes(db) > 0 ? sqlite3_last_insert_rowid(db) : -1;
}

/* Copyright (C) 2011 The Android Open Source Project */
static bool step_to_value(JNIEnv *env, jlong connection_ptr, sqlite3_stmt *statement)
{
	if (sqlite3_step(statement) != SQLITE_ROW) {
		throw_sqlite_error(env, to_connection(connection_ptr)->db, NULL);
		return false;
	}
	return sqlite3_column_count(statement) >= 1;
}

JNIEXPORT jlong JNICALL Java_android_database_sqlite_SQLiteConnection_nativeExecuteForLong(JNIEnv *env, jclass class, jlong connection_ptr, jlong statement_ptr)
{
	sqlite3_stmt *statement = to_statement(statement_ptr);
	return step_to_value(env, connection_ptr, statement) ? sqlite3_column_int64(statement, 0) : -1;
}

static jstring column_string(JNIEnv *env, sqlite3_stmt *statement, int column)
{
	const jchar *text = sqlite3_column_text16(statement, column);
	return text ? (*env)->NewString(env, text, sqlite3_column_bytes16(statement, column) / sizeof(jchar)) : NULL;
}

JNIEXPORT jstring JNICALL Java_android_database_sqlite_SQLiteConnection_nativeExecuteForString(JNIEnv *env, jclass class, jlong connection_ptr, jlong statement_ptr)
{
	sqlite3_stmt *statement = to_statement(statement_ptr);
	return step_to_value(env, connection_ptr, statement) ? column_string(env, statement, 0) : NULL;
}

/* Whether the field fitted; false with an exception pending too. */
static bool copy_field(JNIEnv *env, jobject window, sqlite3_stmt *statement, int row, int column)
{
	bool put = false;
	switch (sqlite3_column_type(statement, column)) {
		case SQLITE_TEXT: {
			jstring text = column_string(env, statement, column);
			if (text)
				put = jc_CursorWindow_putString(env, window, text, row, column);
			else if (!(*env)->ExceptionCheck(env))
				throw_sqlite_errcode(env, SQLITE_NOMEM, sqlite3_errstr(SQLITE_NOMEM), NULL);
			(*env)->DeleteLocalRef(env, text);
			break;
		}
		case SQLITE_INTEGER:
			put = jc_CursorWindow_putLong(env, window, sqlite3_column_int64(statement, column), row, column);
			break;
		case SQLITE_FLOAT:
			put = jc_CursorWindow_putDouble(env, window, sqlite3_column_double(statement, column), row, column);
			break;
		case SQLITE_BLOB: {
			const void *bytes = sqlite3_column_blob(statement, column); // NULL when empty
			int length = sqlite3_column_bytes(statement, column);
			jbyteArray blob = (*env)->NewByteArray(env, length);
			if (blob) {
				if (length > 0)
					(*env)->SetByteArrayRegion(env, blob, 0, length, bytes);
				put = jc_CursorWindow_putBlob(env, window, blob, row, column);
			}
			(*env)->DeleteLocalRef(env, blob);
			break;
		}
		default:
			put = jc_CursorWindow_putNull(env, window, row, column);
			break;
	}
	return put && !(*env)->ExceptionCheck(env);
}

/* Copyright (C) 2011 The Android Open Source Project */
static bool copy_row(JNIEnv *env, jobject window, sqlite3_stmt *statement, int columns, int row)
{
	if (!jc_CursorWindow_allocRow(env, window) || (*env)->ExceptionCheck(env))
		return false;
	for (int i = 0; i < columns; i++) {
		if (copy_field(env, window, statement, row, i))
			continue;
		if (!(*env)->ExceptionCheck(env))
			jc_CursorWindow_freeLastRow(env, window);
		return false;
	}
	return true;
}

static bool clear_window(JNIEnv *env, jobject window, int columns)
{
	jc_CursorWindow_clear(env, window);
	if ((*env)->ExceptionCheck(env))
		return false;
	bool set = jc_CursorWindow_setNumColumns(env, window, columns);
	if ((*env)->ExceptionCheck(env))
		return false;
	if (!set)
		throw_sqlite_message(env, "Failed to set the cursor window column count");
	return set;
}

/* Copyright (C) 2011 The Android Open Source Project */
JNIEXPORT jlong JNICALL Java_android_database_sqlite_SQLiteConnection_nativeExecuteForCursorWindow(JNIEnv *env, jclass class, jlong connection_ptr, jlong statement_ptr, jobject window, jint start_pos, jint required_pos, jboolean count_all_rows)
{
	sqlite3 *db = to_connection(connection_ptr)->db;
	sqlite3_stmt *statement = to_statement(statement_ptr);
	int columns = sqlite3_column_count(statement);
	if (!clear_window(env, window, columns))
		return 0;

	int retries = 0;
	int total_rows = 0;
	int added_rows = 0;
	bool full = false;
	while (!full || count_all_rows) {
		int err = sqlite3_step(statement);
		if (err == SQLITE_DONE)
			break;
		if ((err == SQLITE_LOCKED || err == SQLITE_BUSY) && retries++ < 50) {
			usleep(1000);
			continue;
		}
		if (err != SQLITE_ROW) {
			throw_sqlite_error(env, db, NULL);
			break;
		}
		retries = 0;
		total_rows++;
		if (full || total_rows <= start_pos)
			continue;

		bool copied = copy_row(env, window, statement, columns, added_rows);
		if (!copied && !(*env)->ExceptionCheck(env) && added_rows && start_pos + added_rows <= required_pos) {
			// Full before the row that the caller needs: the window starts again at this one.
			start_pos += added_rows;
			added_rows = 0;
			copied = clear_window(env, window, columns) && copy_row(env, window, statement, columns, 0);
		}
		if ((*env)->ExceptionCheck(env))
			break;
		if (copied)
			added_rows++;
		else
			full = true;
	}
	sqlite3_reset(statement);
	if ((*env)->ExceptionCheck(env))
		return 0;

	if (full && !added_rows) {
		char message[128];
		snprintf(message, sizeof(message), "Row too big to fit into CursorWindow requiredPos=%d, totalRows=%d", required_pos, total_rows);
		throw_sqlite_errcode(env, SQLITE_TOOBIG, NULL, message);
		return 0;
	}
	return (jlong)start_pos << 32 | total_rows;
}

JNIEXPORT jint JNICALL Java_android_database_sqlite_SQLiteConnection_nativeGetDbLookaside(JNIEnv *env, jclass class, jlong connection_ptr)
{
	int used = -1;
	int highest;
	sqlite3_db_status(to_connection(connection_ptr)->db, SQLITE_DBSTATUS_LOOKASIDE_USED, &used, &highest, 0);
	return used;
}

JNIEXPORT void JNICALL Java_android_database_sqlite_SQLiteConnection_nativeCancel(JNIEnv *env, jclass class, jlong connection_ptr)
{
	atomic_store(&to_connection(connection_ptr)->canceled, true);
}

/* Copyright (C) 2011 The Android Open Source Project */
JNIEXPORT void JNICALL Java_android_database_sqlite_SQLiteConnection_nativeResetCancel(JNIEnv *env, jclass class, jlong connection_ptr, jboolean cancelable)
{
	struct connection *connection = to_connection(connection_ptr);
	atomic_store(&connection->canceled, false);
	if (cancelable)
		sqlite3_progress_handler(connection->db, 4, on_progress, connection);
	else
		sqlite3_progress_handler(connection->db, 0, NULL, NULL);
}

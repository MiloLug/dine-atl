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
 * From core/java/android/database/sqlite/SQLiteGlobal.java at android-security-10.0.0_r75, modified.
 */

package android.database.sqlite;

import android.annotation.TestApi;
import android.content.res.Resources;

/**
 * Provides access to SQLite functions that affect all database connection,
 * such as memory management.
 *
 * No sqlite3_config() here, unlike AOSP: on iOS the host has used the same library before the VM.
 *
 * @hide
 */
@TestApi
public final class SQLiteGlobal {
    private static native int nativeReleaseMemory();

    private SQLiteGlobal() {
    }

    /**
     * Attempts to release memory by pruning the SQLite page cache and other
     * internal data structures.
     *
     * @return The number of bytes that were freed.
     */
    public static int releaseMemory() {
        return nativeReleaseMemory();
    }

    /**
     * Gets the default page size to use when creating a database.
     */
    public static int getDefaultPageSize() {
        return 4096;
    }

    /**
     * Gets the default journal mode when WAL is not in use.
     */
    public static String getDefaultJournalMode() {
        return Resources.getSystem().getString(
                com.android.internal.R.string.db_default_journal_mode);
    }

    /**
     * Gets the journal size limit in bytes.
     */
    public static int getJournalSizeLimit() {
        return Resources.getSystem().getInteger(
                com.android.internal.R.integer.db_journal_size_limit);
    }

    /**
     * Gets the default database synchronization mode when WAL is not in use.
     */
    public static String getDefaultSyncMode() {
        return Resources.getSystem().getString(
                com.android.internal.R.string.db_default_sync_mode);
    }

    /**
     * Gets the database synchronization mode when in WAL mode.
     */
    public static String getWALSyncMode() {
        return Resources.getSystem().getString(
                com.android.internal.R.string.db_wal_sync_mode);
    }

    /**
     * Gets the WAL auto-checkpoint integer in database pages.
     */
    public static int getWALAutoCheckpoint() {
        int value = Resources.getSystem().getInteger(
                com.android.internal.R.integer.db_wal_autocheckpoint);
        return Math.max(1, value);
    }

    /**
     * Gets the connection pool size when in WAL mode.
     */
    public static int getWALConnectionPoolSize() {
        int value = Resources.getSystem().getInteger(
                com.android.internal.R.integer.db_connection_pool_size);
        return Math.max(2, value);
    }
}

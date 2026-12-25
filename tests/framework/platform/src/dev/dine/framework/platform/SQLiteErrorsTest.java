// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteCantOpenDatabaseException;
import android.database.sqlite.SQLiteConstraintException;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteDatabaseCorruptException;
import android.database.sqlite.SQLiteDoneException;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteFullException;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;

// each SQLite error is the exception Android apps catch, with SQLite's text and code in its message
public class SQLiteErrorsTest extends android.test.InstrumentationTestCase {
	private SQLiteDatabase db;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		db = SQLiteDatabase.create(null);
		db.execSQL("CREATE TABLE parent (id INTEGER PRIMARY KEY, name TEXT UNIQUE)");
		db.execSQL("CREATE TABLE child (parent INTEGER NOT NULL REFERENCES parent(id))");
		db.execSQL("INSERT INTO parent VALUES (1, 'one')");
	}

	@Override
	protected void tearDown() throws Exception {
		db.close();
		super.tearDown();
	}

	private File file(String name) {
		File file = new File(getInstrumentation().getTargetContext().getCacheDir(), name);
		file.delete();
		return file;
	}

	private static void check(RuntimeException e, Class<? extends RuntimeException> type, String... parts) {
		assertSame(e.toString(), type, e.getClass());
		for (String part : parts)
			assertTrue("\"" + part + "\" in " + e, e.getMessage().contains(part));
	}

	private void fails(SQLiteDatabase database, String sql, Class<? extends RuntimeException> type, String... parts) {
		try {
			database.execSQL(sql);
		} catch (RuntimeException e) {
			check(e, type, parts);
			return;
		}
		fail(sql + " ran");
	}

	public void testConstraints() {
		fails(db, "INSERT INTO parent VALUES (2, 'one')", SQLiteConstraintException.class,
		      "UNIQUE constraint failed: parent.name (code 2067 SQLITE_CONSTRAINT_UNIQUE)");
		fails(db, "INSERT INTO parent VALUES (1, 'two')", SQLiteConstraintException.class, "(code 1555 SQLITE_CONSTRAINT_PRIMARYKEY)");
		fails(db, "INSERT INTO child VALUES (NULL)", SQLiteConstraintException.class, "(code 1299 SQLITE_CONSTRAINT_NOTNULL)");
		db.setForeignKeyConstraintsEnabled(true);
		fails(db, "INSERT INTO child VALUES (7)", SQLiteConstraintException.class,
		      "FOREIGN KEY constraint failed (code 787 SQLITE_CONSTRAINT_FOREIGNKEY)");
	}

	public void testSyntaxError() {
		fails(db, "SELEKT 1", SQLiteException.class, "near \"SELEKT\": syntax error (code 1 SQLITE_ERROR): , while compiling: SELEKT 1");
	}

	// outside the BMP: four bytes of UTF-8 in SQLite's message, which JNI's own UTF-8 isn't
	public void testAnEmojiInTheMessage() {
		fails(db, "SELECT * FROM \"smile \ud83d\ude00 end\"", SQLiteException.class, "no such table: smile \ud83d\ude00 end (code 1 SQLITE_ERROR)");
	}

	public void testDatatypeMismatch() {
		fails(db, "INSERT INTO parent VALUES ('text', 'two')", android.database.sqlite.SQLiteDatatypeMismatchException.class,
		      "datatype mismatch (code 20 SQLITE_MISMATCH)");
	}

	public void testTooBig() {
		fails(db, "INSERT INTO parent VALUES (2, zeroblob(2000000000))", android.database.sqlite.SQLiteBlobTooBigException.class,
		      "(code 18 SQLITE_TOOBIG)");
	}

	public void testFull() {
		db.rawQuery("PRAGMA max_page_count = 10", null).moveToFirst();
		fails(db, "INSERT INTO parent VALUES (2, zeroblob(100000))", SQLiteFullException.class, "database or disk is full (code 13 SQLITE_FULL)");
	}

	public void testReadOnlyDatabase() {
		File file = file("readonly.db");
		SQLiteDatabase.openOrCreateDatabase(file, null).close();
		SQLiteDatabase readOnly = SQLiteDatabase.openDatabase(file.getPath(), null, SQLiteDatabase.OPEN_READONLY);
		try {
			fails(readOnly, "CREATE TABLE t (x)", android.database.sqlite.SQLiteReadOnlyDatabaseException.class,
			      "attempt to write a readonly database (code 8 SQLITE_READONLY)");
		} finally {
			readOnly.close();
		}
	}

	public void testMissingPath() {
		try {
			SQLiteDatabase.openDatabase(file("missing").getPath() + "/a.db", null, SQLiteDatabase.OPEN_READWRITE).close();
		} catch (RuntimeException e) {
			check(e, SQLiteCantOpenDatabaseException.class, "(code 14 SQLITE_CANTOPEN)");
			return;
		}
		fail("opened");
	}

	public void testNoDatabaseFile() throws Exception {
		File file = file("garbage.db");
		byte[] garbage = new byte[4096];
		Arrays.fill(garbage, (byte)'x');
		try (FileOutputStream out = new FileOutputStream(file)) {
			out.write(garbage);
		}
		DatabaseErrorHandler keep = new DatabaseErrorHandler() { // the default one deletes the file
			@Override
			public void onCorruption(SQLiteDatabase database) {}
		};
		try {
			SQLiteDatabase opened = SQLiteDatabase.openDatabase(file.getPath(), null, SQLiteDatabase.OPEN_READWRITE, keep);
			try {
				opened.execSQL("CREATE TABLE t (x)");
			} finally {
				opened.close();
			}
		} catch (RuntimeException e) {
			check(e, SQLiteDatabaseCorruptException.class, "file is not a database (code 26 SQLITE_NOTADB)");
			return;
		}
		fail("opened");
	}

	// the one error without SQLite's text
	public void testNoRow() {
		try {
			db.compileStatement("SELECT id FROM parent WHERE id = 9").simpleQueryForLong();
		} catch (SQLiteDoneException e) {
			assertNull(e.getMessage());
			return;
		}
		fail("a row");
	}

	public void testCancelledQuery() throws Exception {
		final CancellationSignal signal = new CancellationSignal();
		Thread canceller = new Thread() {
			@Override
			public void run() {
				try {
					Thread.sleep(200); // into the query; an earlier cancel is refused in Java, without SQLite
				} catch (InterruptedException e) {
					throw new RuntimeException(e);
				}
				signal.cancel();
			}
		};
		canceller.start();
		try {
			db.rawQuery("WITH RECURSIVE n(x) AS (SELECT 1 UNION ALL SELECT x + 1 FROM n) SELECT count(*) FROM n", null, signal).moveToFirst();
		} catch (RuntimeException e) {
			check(e, OperationCanceledException.class, "interrupted (code 9 SQLITE_INTERRUPT)");
			return;
		} finally {
			canceller.join();
		}
		fail("an endless query ended");
	}

	private static Object call(String name, Object... args) throws Exception {
		for (Method method : Class.forName("android.database.sqlite.SQLiteConnection").getDeclaredMethods()) {
			if (method.getName().equals(name)) {
				method.setAccessible(true);
				return method.invoke(null, args);
			}
		}
		throw new NoSuchMethodException(name);
	}

	// SQLiteProgram refuses a bad index in Java; a direct bind reaches SQLite
	public void testBindIndexOutOfRange() throws Exception {
		Object connection = call("nativeOpen", ":memory:", SQLiteDatabase.CREATE_IF_NECESSARY, "test", false, false);
		Object statement = call("nativePrepareStatement", connection, "SELECT ?");
		try {
			call("nativeBindLong", connection, statement, 5, 1L);
			fail("bound");
		} catch (InvocationTargetException e) {
			check((RuntimeException)e.getCause(), android.database.sqlite.SQLiteBindOrColumnIndexOutOfRangeException.class, "(code 25 SQLITE_RANGE)");
		} finally {
			call("nativeFinalizeStatement", connection, statement);
			call("nativeClose", connection);
		}
	}

	public void testReleaseMemory() {
		assertTrue(SQLiteDatabase.releaseMemory() >= 0);
	}
}

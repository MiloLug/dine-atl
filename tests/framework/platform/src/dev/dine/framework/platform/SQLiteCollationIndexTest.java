// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteDatabaseLockedException;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;

// a file whose indexes on LOCALIZED and UNICODE have the order of another build, phone or ICU
public class SQLiteCollationIndexTest extends android.test.InstrumentationTestCase {
	private static final int NAMES = 300;

	private File file;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		file = new File(getInstrumentation().getTargetContext().getCacheDir(), "names.db");
		SQLiteDatabase.deleteDatabase(file);
	}

	private static String name(int i) {
		String name = Integer.toString(i * 7919 % 26 + 10, 36) + "ame" + i;
		return i % 3 == 0 ? name.toUpperCase(Locale.ROOT) : i % 3 == 1 ? "\u00e9" + name : name;
	}

	private SQLiteDatabase open(int flags) {
		return SQLiteDatabase.openDatabase(file.getPath(), null, SQLiteDatabase.CREATE_IF_NECESSARY | flags);
	}

	// built in BINARY's order; then only the schema's text names the other collations
	private void createStale() {
		SQLiteDatabase db = open(SQLiteDatabase.NO_LOCALIZED_COLLATORS);
		db.execSQL("CREATE TABLE android_metadata (locale TEXT)");
		db.execSQL("INSERT INTO android_metadata VALUES (?)", new Object[] {Locale.getDefault().toString()});
		db.execSQL("CREATE TABLE names (id INTEGER PRIMARY KEY, name TEXT)");
		for (int i = 0; i < NAMES; i++)
			db.execSQL("INSERT INTO names VALUES (?, ?)", new Object[] {i, name(i)});
		db.execSQL("PRAGMA writable_schema = 1");
		for (String collation : new String[] {"LOCALIZED", "UNICODE"}) {
			db.execSQL("CREATE INDEX by_" + collation + " ON names (name COLLATE BINARY)");
			db.execSQL("UPDATE sqlite_master SET sql = replace(sql, 'BINARY', '" + collation + "') WHERE name = 'by_" + collation + "'");
		}
		db.close();
	}

	private static void check(SQLiteDatabase db) {
		for (String collation : new String[] {"LOCALIZED", "UNICODE"}) {
			String query = "SELECT id FROM names INDEXED BY by_" + collation + " WHERE name = ? COLLATE " + collation;
			for (int i = 0; i < NAMES; i++) {
				try (Cursor cursor = db.rawQuery(query, new String[] {name(i)})) {
					assertTrue(collation + " " + name(i), cursor.moveToFirst());
					assertEquals(i, cursor.getInt(0));
				}
			}
		}
		assertEquals("ok", DatabaseUtils.stringForQuery(db, "PRAGMA integrity_check", null));
	}

	public void testStaleIndexesAreRebuilt() {
		createStale();
		SQLiteDatabase db = open(0);
		try {
			check(db);
			for (int i = 0; i < NAMES; i++)
				assertEquals(1, db.delete("names", "name = ? COLLATE UNICODE", new String[] {name(i)}));
			assertEquals(0, DatabaseUtils.queryNumEntries(db, "names"));
			assertEquals("ok", DatabaseUtils.stringForQuery(db, "PRAGMA integrity_check", null));
		} finally {
			db.close();
		}
	}

	public void testRebuiltOnce() throws Exception {
		createStale();
		open(0).close();
		byte[] rebuilt = Files.readAllBytes(file.toPath());
		open(0).close();
		assertTrue(Arrays.equals(rebuilt, Files.readAllBytes(file.toPath())));
	}

	private static String storedOrder(SQLiteDatabase db) {
		return DatabaseUtils.stringForQuery(db, "SELECT locale FROM android_metadata", null);
	}

	// until the thread has stayed in the locale step for 300 ms, so in SQLite's wait for the lock
	private static void awaitLocked(Thread thread) throws InterruptedException {
		long since = System.nanoTime();
		while (thread.isAlive() && System.nanoTime() - since < 300_000_000L) {
			boolean inside = false;
			for (StackTraceElement frame : thread.getStackTrace())
				inside |= frame.getMethodName().equals("setLocaleFromConfiguration");
			if (!inside)
				since = System.nanoTime();
			Thread.sleep(5);
		}
	}

	// the holder stores the order but rebuilds nothing, so a rebuild by the opener shows
	public void testAnOrderStoredDuringTheWaitIsTaken() throws Exception {
		SQLiteDatabase fresh = open(0);
		String order = storedOrder(fresh);
		fresh.close();
		SQLiteDatabase.deleteDatabase(file);
		createStale();

		FutureTask<SQLiteDatabase> opening = new FutureTask<>(() -> open(0));
		Thread opener = new Thread(opening);
		SQLiteDatabase holder = open(SQLiteDatabase.NO_LOCALIZED_COLLATORS);
		try {
			holder.beginTransactionNonExclusive();
			try {
				opener.start();
				awaitLocked(opener);
				holder.execSQL("UPDATE android_metadata SET locale = ?", new Object[] {order});
				holder.setTransactionSuccessful();
			} finally {
				holder.endTransaction();
			}
		} finally {
			holder.close();
		}
		SQLiteDatabase db = opening.get();
		try {
			assertEquals(order, storedOrder(db));
			assertFalse("rebuilt", "ok".equals(DatabaseUtils.stringForQuery(db, "PRAGMA integrity_check", null)));
		} finally {
			db.close();
		}
	}

	public void testALockTimeoutReachesTheApp() {
		createStale();
		SQLiteDatabase holder = open(SQLiteDatabase.NO_LOCALIZED_COLLATORS);
		holder.beginTransactionNonExclusive();
		try {
			open(0).close();
			fail("opened");
		} catch (SQLiteDatabaseLockedException e) {
		} finally {
			holder.endTransaction();
			holder.close();
		}
	}

	// connections of their own, so SQLite's locks part them as they do processes
	private void openAtOnce(final int flags) throws Exception {
		int count = 4;
		ExecutorService threads = Executors.newFixedThreadPool(count);
		final CyclicBarrier barrier = new CyclicBarrier(count);
		try {
			for (int round = 0; round < 5; round++) {
				SQLiteDatabase.deleteDatabase(file);
				createStale();
				List<Future<Void>> results = new ArrayList<>();
				for (int i = 0; i < count; i++) {
					results.add(threads.submit(new Callable<Void>() {
						@Override
						public Void call() throws Exception {
							barrier.await();
							SQLiteDatabase db = open(flags);
							try {
								check(db);
							} finally {
								db.close();
							}
							return null;
						}
					}));
				}
				for (Future<Void> result : results)
					result.get();
			}
		} finally {
			threads.shutdown();
		}
	}

	public void testSeveralOpenAtOnce() throws Exception {
		openAtOnce(0);
	}

	public void testSeveralOpenAtOnceWithWal() throws Exception {
		openAtOnce(SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING);
	}
}

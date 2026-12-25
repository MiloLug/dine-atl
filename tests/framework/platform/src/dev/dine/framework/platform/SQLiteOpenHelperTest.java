// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.content.Context;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import java.io.File;

public class SQLiteOpenHelperTest extends android.test.InstrumentationTestCase {
	private static final String NAME = "helper.db";

	private Context context;
	private StringBuilder calls;

	private class Helper extends SQLiteOpenHelper {
		Helper(String name, int version) {
			super(context, name, null, version);
		}

		private void call(String name, SQLiteDatabase db) {
			calls.append(name).append(db.inTransaction() ? "+ " : " ");
		}

		@Override
		public void onConfigure(SQLiteDatabase db) {
			call("configure", db);
		}

		@Override
		public void onCreate(SQLiteDatabase db) {
			call("create", db);
			db.execSQL("CREATE TABLE t (x)");
		}

		@Override
		public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
			call("upgrade" + oldVersion + newVersion, db);
		}

		@Override
		public void onOpen(SQLiteDatabase db) {
			call("open", db);
		}
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		context.deleteDatabase(NAME);
		calls = new StringBuilder();
	}

	private String open(Helper helper, int version) {
		calls.setLength(0);
		SQLiteDatabase db = helper.getWritableDatabase();
		assertEquals(version, db.getVersion());
		assertSame(db, helper.getWritableDatabase());
		helper.close();
		assertFalse(db.isOpen());
		return calls.toString();
	}

	public void testLifecycle() {
		assertEquals("configure create+ open ", open(new Helper(NAME, 1), 1));
		assertTrue(context.getDatabasePath(NAME).isFile());
		assertEquals("configure open ", open(new Helper(NAME, 1), 1));
		assertEquals("configure upgrade13+ open ", open(new Helper(NAME, 3), 3));
	}

	public void testDowngradeIsRefused() {
		open(new Helper(NAME, 3), 3);
		try {
			open(new Helper(NAME, 2), 2);
		} catch (SQLiteException e) {
			assertTrue(e.toString(), e.getMessage().contains("Can't downgrade database from version 3 to 2"));
			assertEquals("configure upgrade34+ open ", open(new Helper(NAME, 4), 4));
			return;
		}
		fail("opened");
	}

	public void testFailedCreateLeavesNothing() {
		SQLiteOpenHelper failing = new SQLiteOpenHelper(context, NAME, null, 1) {
			@Override
			public void onCreate(SQLiteDatabase db) {
				db.execSQL("CREATE TABLE t (x)");
				throw new IllegalStateException("test");
			}

			@Override
			public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {}
		};
		try {
			failing.getWritableDatabase();
			fail("opened");
		} catch (IllegalStateException e) {
			assertEquals("test", e.getMessage());
		}
		assertEquals("configure create+ open ", open(new Helper(NAME, 1), 1));
	}

	public void testReadOnlyFallback() {
		open(new Helper(NAME, 1), 1);
		File file = context.getDatabasePath(NAME);
		assertTrue(file.setWritable(false));
		if (file.canWrite()) // as root
			return;
		Helper helper = new Helper(NAME, 1);
		SQLiteDatabase db = helper.getReadableDatabase();
		assertTrue(db.isReadOnly());
		helper.close();
	}

	public void testNoNameIsInMemory() {
		Helper helper = new Helper(null, 1);
		assertEquals(":memory:", helper.getWritableDatabase().getPath());
		helper.close();
	}

	private static String journalMode(SQLiteOpenHelper helper) {
		return DatabaseUtils.stringForQuery(helper.getWritableDatabase(), "PRAGMA journal_mode", null);
	}

	public void testWriteAheadLogging() {
		Helper helper = new Helper(NAME, 1);
		helper.setWriteAheadLoggingEnabled(true);
		assertTrue(helper.getWritableDatabase().isWriteAheadLoggingEnabled());
		assertEquals("wal", journalMode(helper));
		helper.setWriteAheadLoggingEnabled(false);
		assertFalse(helper.getWritableDatabase().isWriteAheadLoggingEnabled());
		assertEquals("truncate", journalMode(helper));
		helper.close();
	}
}

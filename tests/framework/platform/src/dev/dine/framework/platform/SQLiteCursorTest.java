// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.database.Cursor;
import android.database.CursorWindow;
import android.database.sqlite.SQLiteCursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import java.util.Arrays;

public class SQLiteCursorTest extends android.test.InstrumentationTestCase {
	private SQLiteDatabase db;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		db = SQLiteDatabase.create(null);
	}

	@Override
	protected void tearDown() throws Exception {
		db.close();
		super.tearDown();
	}

	private Cursor numbered(int rows) {
		db.execSQL("CREATE TABLE t (id INTEGER PRIMARY KEY, body TEXT)");
		db.beginTransaction();
		SQLiteStatement insert = db.compileStatement("INSERT INTO t VALUES (?, ?)");
		char[] filler = new char[100];
		Arrays.fill(filler, 'x');
		for (int i = 0; i < rows; i++) {
			insert.bindLong(1, i);
			insert.bindString(2, i + new String(filler));
			insert.executeInsert();
		}
		db.setTransactionSuccessful();
		db.endTransaction();
		return db.rawQuery("SELECT id, body FROM t ORDER BY id", null);
	}

	private void at(Cursor cursor, int position) {
		assertTrue(cursor.moveToPosition(position));
		assertEquals(position, cursor.getInt(0));
		assertTrue(cursor.getString(1).startsWith(position + "x"));
	}

	public void testMoreRowsThanAWindowHolds() {
		int rows = 1000;
		Cursor cursor = numbered(rows);
		((SQLiteCursor)cursor).setWindow(new CursorWindow("small", 10000));
		assertEquals(rows, cursor.getCount());
		int seen = 0;
		while (cursor.moveToNext())
			assertEquals(seen++, cursor.getInt(0));
		assertEquals(rows, seen);
		assertTrue(((SQLiteCursor)cursor).getWindow().getNumRows() < 100);
		for (int position : new int[] {0, rows - 1, rows / 2, rows / 2 - 1, 1})
			at(cursor, position);
		assertFalse(cursor.moveToPosition(rows));
		cursor.close();
	}

	// the package registry keeps manifests in rows of this size
	public void testARowBiggerThanTheDefaultWindow() {
		db.execSQL("CREATE TABLE big (id INTEGER, body BLOB)");
		byte[] body = new byte[5000000];
		body[body.length - 1] = 7;
		for (int i = 0; i < 2; i++)
			db.execSQL("INSERT INTO big VALUES (?, ?)", new Object[] {i, body});
		Cursor cursor = db.rawQuery("SELECT id, body FROM big ORDER BY id", null);
		for (int i = 0; i < 2; i++) {
			assertTrue(cursor.moveToNext());
			assertEquals(i, cursor.getInt(0));
			assertTrue(Arrays.equals(body, cursor.getBlob(1)));
		}
		assertFalse(cursor.moveToNext());
		cursor.close();
	}

	public void testRequery() {
		Cursor cursor = numbered(3);
		assertEquals(3, cursor.getCount());
		db.execSQL("DELETE FROM t WHERE id = 1");
		assertTrue(cursor.requery());
		assertEquals(2, cursor.getCount());
		cursor.close();
	}

	private String sorted(String collation) {
		StringBuilder names = new StringBuilder();
		Cursor cursor = db.rawQuery("SELECT name FROM names ORDER BY name COLLATE " + collation, null);
		while (cursor.moveToNext())
			names.append(cursor.getString(0)).append(' ');
		cursor.close();
		return names.toString();
	}

	public void testCollations() {
		db.execSQL("CREATE TABLE names (name TEXT)");
		for (String name : new String[] {"zebra", "\u00e9clair", "Apple", "fig", "banana"})
			db.execSQL("INSERT INTO names VALUES (?)", new Object[] {name});
		assertEquals("Apple banana fig zebra \u00e9clair ", sorted("BINARY"));
		assertEquals("Apple banana \u00e9clair fig zebra ", sorted("UNICODE"));
		assertEquals("Apple banana \u00e9clair fig zebra ", sorted("LOCALIZED"));
	}

	private long equal(String collation) {
		return db.compileStatement("SELECT 'ecole' = '\u00c9cole' COLLATE " + collation).simpleQueryForLong();
	}

	// AOSP compares LOCALIZED at primary strength
	public void testStrengthOfCollations() {
		assertEquals(1, equal("LOCALIZED"));
		assertEquals(0, equal("UNICODE"));
	}

	public void testSetLocale() {
		db.execSQL("CREATE TABLE names (name TEXT)");
		for (String name : new String[] {"z", "\u00e4", "b"})
			db.execSQL("INSERT INTO names VALUES (?)", new Object[] {name});
		db.setLocale(java.util.Locale.GERMANY);
		assertEquals("\u00e4 b z ", sorted("LOCALIZED"));
		db.setLocale(new java.util.Locale("sv", "SE"));
		assertEquals("b z \u00e4 ", sorted("LOCALIZED"));
	}
}

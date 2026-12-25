// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.database.Cursor;
import android.database.CursorWindow;
import android.database.sqlite.SQLiteException;
import java.util.Arrays;

public class CursorWindowTest extends android.test.InstrumentationTestCase {
	private CursorWindow window;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		window = new CursorWindow("test");
		assertTrue(window.setNumColumns(1));
	}

	@Override
	protected void tearDown() throws Exception {
		window.close();
		super.tearDown();
	}

	private void row() {
		assertTrue(window.allocRow());
	}

	private String text(double value) {
		window.clear();
		window.setNumColumns(1);
		row();
		assertTrue(window.putDouble(value, 0, 0));
		return window.getString(0, 0);
	}

	private void parses(String text, long asLong, double asDouble) {
		window.clear();
		window.setNumColumns(1);
		row();
		assertTrue(window.putString(text, 0, 0));
		assertEquals(text, asLong, window.getLong(0, 0));
		assertEquals(text, asDouble, window.getDouble(0, 0), 0);
	}

	public void testTypes() {
		window.clear();
		assertTrue(window.setNumColumns(5));
		row();
		assertTrue(window.putLong(7, 0, 1));
		assertTrue(window.putDouble(1.5, 0, 2));
		assertTrue(window.putString("text", 0, 3));
		assertTrue(window.putBlob(new byte[] {1, 2}, 0, 4));
		int[] types = {Cursor.FIELD_TYPE_NULL, Cursor.FIELD_TYPE_INTEGER, Cursor.FIELD_TYPE_FLOAT, Cursor.FIELD_TYPE_STRING,
		               Cursor.FIELD_TYPE_BLOB};
		for (int i = 0; i < types.length; i++)
			assertEquals(types[i], window.getType(0, i));
		assertNull(window.getString(0, 0));
		assertNull(window.getBlob(0, 0));
		assertEquals(0, window.getLong(0, 0));
		assertEquals("7", window.getString(0, 1));
		assertEquals(1, window.getLong(0, 2));
		assertTrue(Arrays.equals(new byte[] {1, 2}, window.getBlob(0, 4)));
	}

	// C's %g
	public void testDoubleAsString() {
		assertEquals("1", text(1));
		assertEquals("0.1", text(0.1));
		assertEquals("3.14159", text(Math.PI));
		assertEquals("123457", text(123456.7));
		assertEquals("1.23457e+06", text(1234567));
		assertEquals("0.0001", text(0.0001));
		assertEquals("1e-05", text(0.00001));
		assertEquals("-1e+100", text(-1e100));
	}

	// C's strtoll with base 0, and strtod
	public void testStringAsNumber() {
		parses("42", 42, 42);
		parses("  -12abc", -12, -12);
		parses("0x1F", 31, 31);
		parses("010", 8, 10);
		parses("1.5e2x", 1, 150);
		parses("text", 0, 0);
		parses("", 0, 0);
		parses("9223372036854775808", Long.MAX_VALUE, 9223372036854775808.0);
		parses("-9223372036854775809", Long.MIN_VALUE, -9223372036854775808.0);
	}

	public void testBlobIsNoNumberOrText() {
		row();
		assertTrue(window.putBlob(new byte[] {1}, 0, 0));
		try {
			window.getLong(0, 0);
			fail("a long");
		} catch (SQLiteException e) {
		}
		try {
			window.getDouble(0, 0);
			fail("a double");
		} catch (SQLiteException e) {
		}
		try {
			window.getString(0, 0);
			fail("a string");
		} catch (SQLiteException e) {
		}
	}

	public void testStringAsBlobEndsWithZero() {
		row();
		assertTrue(window.putString("\u00e9", 0, 0));
		assertTrue(Arrays.equals(new byte[] {(byte)0xc3, (byte)0xa9, 0}, window.getBlob(0, 0)));
	}

	public void testOutsideTheWindow() {
		window.setStartPosition(10);
		row();
		assertTrue(window.putLong(1, 10, 0));
		assertEquals(1, window.getLong(10, 0));
		assertFalse(window.putLong(1, 11, 0));
		int[][] bad = {{9, 0}, {11, 0}, {10, 1}, {10, -1}};
		for (int[] at : bad) {
			try {
				window.getLong(at[0], at[1]);
			} catch (IllegalStateException e) {
				continue;
			}
			fail("read " + at[0] + ", " + at[1]);
		}
	}

	public void testFullWindow() {
		CursorWindow small = new CursorWindow("small", 1000);
		try {
			small.setNumColumns(1);
			assertTrue(small.allocRow());
			assertFalse(small.putBlob(new byte[2000], 0, 0));
			assertTrue(small.putBlob(new byte[900], 0, 0));
			int rows = 1;
			while (small.allocRow())
				assertTrue(++rows < 100);
			assertEquals(rows, small.getNumRows());
			small.freeLastRow();
			assertEquals(rows - 1, small.getNumRows());
			assertTrue(small.allocRow());
			small.clear();
			assertEquals(0, small.getNumRows());
			small.setNumColumns(1);
			assertTrue(small.allocRow());
			assertTrue(small.putBlob(new byte[900], 0, 0));
		} finally {
			small.close();
		}
	}

	public void testColumnsAreFixedOnceSet() {
		row();
		assertTrue(window.setNumColumns(1));
		assertFalse(window.setNumColumns(2));
	}

	public void testClosedWindow() {
		window.close();
		try {
			window.getNumRows();
		} catch (IllegalStateException e) {
			return;
		}
		fail("read a closed window");
	}
}

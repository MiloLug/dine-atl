// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.util.Log;

// the harness leaves ANDROID_LOG_TAGS unset, so INFO is the level
public class LogTest extends junit.framework.TestCase {
	public void testIsLoggable() {
		assertTrue(Log.isLoggable("LogTest", Log.INFO));
		assertTrue(Log.isLoggable("LogTest", Log.ASSERT));
		assertFalse(Log.isLoggable("LogTest", Log.DEBUG));
		assertFalse(Log.isLoggable("LogTest", Log.VERBOSE));
		assertFalse("a null tag", Log.isLoggable(null, Log.ERROR));
	}

	private static String refusal(int buffer, String message) {
		try {
			Log.println_native(buffer, Log.INFO, "LogTest", message);
		} catch (NullPointerException e) {
			return e.getMessage();
		}
		return "written";
	}

	public void testPrintlnRefuses() {
		assertEquals("println needs a message", refusal(Log.LOG_ID_MAIN, null));
		assertEquals("bad bufID", refusal(-1, "message"));
		assertEquals("bad bufID", refusal(99, "message"));
		assertEquals("the message is checked first", "println needs a message", refusal(99, null));
	}

	public void testPrintln() {
		assertTrue(Log.println(Log.INFO, "LogTest", "a line") > 0);
		assertTrue("a null tag", Log.i(null, "a line without a tag") > 0);
		assertTrue(Log.i("LogTest", "") > 0);
		assertTrue(Log.i("LogTest", "smile \ud83d\ude00, a lone surrogate \ud83d, a \0 and more") > 0);
	}

	public void testWtf() {
		assertTrue(Log.wtf("LogTest", "terrible") > 0);
		assertTrue(Log.wtf("LogTest", "terrible", new RuntimeException("its cause")) > 0);
	}
}

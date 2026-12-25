// SPDX-License-Identifier: MIT
package dev.dine.framework.text;

import android.content.Context;
import android.text.format.DateUtils;
import java.util.Locale;

public class DateUtilsTest extends android.test.InstrumentationTestCase {
	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	public void testARelativeDateTimeNamesTheSpanAndTheTime() {
		Locale saved = Locale.getDefault();
		Locale.setDefault(Locale.US);
		try {
			long time = System.currentTimeMillis() - 5 * DateUtils.MINUTE_IN_MILLIS;
			String text = DateUtils.getRelativeDateTimeString(context(), time, DateUtils.MINUTE_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0).toString();
			assertTrue(text, text.startsWith("5 minutes ago, "));
		} finally {
			Locale.setDefault(saved);
		}
	}

	public void testARelativeSpan() {
		Locale saved = Locale.getDefault();
		Locale.setDefault(Locale.US);
		try {
			long now = System.currentTimeMillis();
			assertEquals("2 hours ago", DateUtils.getRelativeTimeSpanString(now - 2 * DateUtils.HOUR_IN_MILLIS, now, DateUtils.MINUTE_IN_MILLIS).toString());
		} finally {
			Locale.setDefault(saved);
		}
	}

	public void testElapsedTime() {
		assertEquals("01:05", DateUtils.formatElapsedTime(65));
		assertEquals("1:01:01", DateUtils.formatElapsedTime(3661));
	}

	public void testToday() {
		assertTrue(DateUtils.isToday(System.currentTimeMillis()));
		assertFalse(DateUtils.isToday(System.currentTimeMillis() - 3 * DateUtils.DAY_IN_MILLIS));
	}
}

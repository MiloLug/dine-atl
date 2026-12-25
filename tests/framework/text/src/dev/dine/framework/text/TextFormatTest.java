// SPDX-License-Identifier: MIT
package dev.dine.framework.text;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Parcel;
import android.text.Editable;
import android.text.Selection;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.format.DateFormat;
import android.text.format.Formatter;
import android.text.format.Time;
import android.text.method.PasswordTransformationMethod;
import android.text.method.TextKeyListener;
import android.text.style.LeadingMarginSpan;
import android.text.style.TypefaceSpan;
import android.text.style.URLSpan;
import android.text.util.Linkify;
import android.view.KeyEvent;
import android.view.View;
import java.util.Locale;

public class TextFormatTest extends android.test.InstrumentationTestCase {
	private static final String HOST = "android.googlesource.com";

	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	public void testFileSizesGoInThousands() {
		assertEquals("900 B", Formatter.formatFileSize(context(), 900));
		assertEquals("1.50 kB", Formatter.formatFileSize(context(), 1500));
		assertEquals("2.0 MB", Formatter.formatShortFileSize(context(), 2000000));
		assertEquals("5.00 PB", Formatter.formatFileSize(context(), 5000000000000000L));
	}

	public void testAnAddressHasItsFirstByteLowest() {
		assertEquals("4.3.2.1", Formatter.formatIpAddress(0x01020304));
		assertEquals("0.0.0.255", Formatter.formatIpAddress(0xff000000));
	}

	public void testTheLocaleDecidesTheClock() {
		assertFalse(DateFormat.is24HourLocale(Locale.US));
		assertTrue(DateFormat.is24HourLocale(Locale.GERMANY));
		boolean day = DateFormat.is24HourLocale(context().getResources().getConfiguration().locale);
		assertEquals(day, DateFormat.is24HourFormat(context()));
		assertEquals(day, DateFormat.getTimeFormatString(context()).indexOf('H') >= 0);
	}

	public void testTimeParsesAndFormats() {
		Time time = new Time("UTC");
		assertTrue(time.parse("20200229T123456Z"));
		assertEquals(1582979696000L, time.toMillis(true));
		assertEquals("2020-02-29 12:34", time.format("%Y-%m-%d %H:%M"));
		time.monthDay += 1;
		time.normalize(true);
		assertEquals("20200301T123456Z", time.format2445());
	}

	public void testTimeFollowsItsZonesClock() {
		Time time = new Time("GMT+02:00");
		time.set(0, 0, 12, 1, 6, 2020);
		assertEquals(1593597600000L, time.toMillis(true));
		time.switchTimezone("UTC");
		assertEquals(10, time.hour);
	}

	public void testAPasswordHidesEachUnitAsItChanges() {
		SpannableStringBuilder source = new SpannableStringBuilder("ab");
		PasswordTransformationMethod method = PasswordTransformationMethod.getInstance();
		assertSame(method, PasswordTransformationMethod.getInstance());
		CharSequence shown = method.getTransformation(source, null);
		assertEquals("\u2022\u2022", shown.toString());
		source.append("cd");
		assertEquals("\u2022\u2022\u2022\u2022", shown.toString());
		method.afterTextChanged(source);
	}

	public void testLinksAreFound() {
		SpannableString text = new SpannableString("see " + HOST + " or a@" + HOST);
		assertTrue(Linkify.addLinks(text, Linkify.ALL));
		URLSpan[] links = text.getSpans(0, text.length(), URLSpan.class);
		assertEquals(2, links.length);
		assertEquals("http://" + HOST, links[0].getURL());
		assertEquals("mailto:a@" + HOST, links[1].getURL());
		assertFalse(Linkify.addLinks(new SpannableString("no link"), Linkify.ALL));
	}

	public void testTheKeyListenerEditsTheText() {
		final Editable content = Editable.Factory.getInstance().newEditable("ab");
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				TextKeyListener listener = TextKeyListener.getInstance();
				View view = new View(context());
				Selection.setSelection(content, 2);
				listener.onKeyDown(view, content, KeyEvent.KEYCODE_DEL, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL));
				listener.onKeyOther(view, content, new KeyEvent(0, "cd", 0, 0));
			}
		});
		assertEquals("acd", content.toString());
	}

	public void testAMarginSpanOfOneLine() {
		LeadingMarginSpan span = new LeadingMarginSpan.LeadingMarginSpan2.Standard(10, 4);
		assertEquals(10, span.getLeadingMargin(true));
		assertEquals(4, span.getLeadingMargin(false));
	}

	public void testATypefaceSpanCrossesAParcel() {
		Typeface face = Typeface.create("serif", Typeface.NORMAL);
		Parcel parcel = Parcel.obtain();
		new TypefaceSpan(face).writeToParcel(parcel, 0);
		parcel.setDataPosition(0);
		assertSame(face, new TypefaceSpan(parcel).getTypeface());
		parcel.recycle();
	}
}

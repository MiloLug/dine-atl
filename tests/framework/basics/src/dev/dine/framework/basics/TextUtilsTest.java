// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import java.util.Arrays;
import java.util.Locale;

public class TextUtilsTest extends android.test.InstrumentationTestCase {
	public void testTheDirectionOfALocale() {
		assertEquals(View.LAYOUT_DIRECTION_RTL, TextUtils.getLayoutDirectionFromLocale(new Locale("ar")));
		assertEquals(View.LAYOUT_DIRECTION_RTL, TextUtils.getLayoutDirectionFromLocale(new Locale("he")));
		assertEquals(View.LAYOUT_DIRECTION_LTR, TextUtils.getLayoutDirectionFromLocale(Locale.US));
	}

	public void testSplitJoinAndTemplates() {
		assertEquals("[a, b, ]", Arrays.toString(TextUtils.split("a,b,", ",")));
		assertEquals("a-b", TextUtils.join("-", Arrays.asList("a", "b")));
		assertEquals("b then a^", TextUtils.expandTemplate("^2 then ^1^^", "a", "b").toString());
		StringBuilder parts = new StringBuilder();
		TextUtils.SimpleStringSplitter splitter = new TextUtils.SimpleStringSplitter(',');
		splitter.setString("a,b,");
		for (String part : splitter)
			parts.append('<').append(part).append('>');
		assertEquals("<a><b>", parts.toString());
		assertEquals("&lt;a&gt;", TextUtils.htmlEncode("<a>"));
	}

	public void testEllipsizeFitsTheWidth() {
		TextPaint paint = new TextPaint();
		paint.setTextSize(20);
		String text = "a text that is longer than its room";
		float room = paint.measureText(text) / 2;
		String end = TextUtils.ellipsize(text, paint, room, TextUtils.TruncateAt.END).toString();
		assertTrue(end, end.startsWith("a text") && end.endsWith("\u2026"));
		assertTrue(end, paint.measureText(end) <= room);
		String start = TextUtils.ellipsize(text, paint, room, TextUtils.TruncateAt.START).toString();
		assertTrue(start, start.startsWith("\u2026") && start.endsWith("room"));
		assertSame(text, TextUtils.ellipsize(text, paint, room * 3, TextUtils.TruncateAt.END));
	}
}

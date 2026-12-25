// SPDX-License-Identifier: MIT
package dev.dine.framework.system;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.Spanned;
import android.text.style.StyleSpan;
import java.util.Arrays;

// AOSP's ClipData, ClipDescription and the Intent parts they use, in one app: no clipboard.
public class ClipDataTest extends android.test.InstrumentationTestCase {
	private Context context;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
	}

	public void testFactoriesSetTheirTypes() {
		assertEquals(ClipDescription.MIMETYPE_TEXT_PLAIN, ClipData.newPlainText("l", "t").getDescription().getMimeType(0));
		ClipData html = ClipData.newHtmlText("l", "t", "<b>t</b>");
		assertEquals(ClipDescription.MIMETYPE_TEXT_HTML, html.getDescription().getMimeType(0));
		assertEquals("<b>t</b>", html.getItemAt(0).getHtmlText());
		assertEquals(ClipDescription.MIMETYPE_TEXT_INTENT, ClipData.newIntent("l", new Intent("a.b")).getDescription().getMimeType(0));
		assertEquals(ClipDescription.MIMETYPE_TEXT_URILIST, ClipData.newRawUri("l", Uri.parse("https://example.com")).getDescription().getMimeType(0));
		ClipData noProvider = ClipData.newUri(context.getContentResolver(), "l", Uri.parse("content://dev.dine.framework.system.none/a"));
		assertEquals(Arrays.asList(ClipDescription.MIMETYPE_TEXT_URILIST),
		             Arrays.asList(noProvider.getDescription().filterMimeTypes("*/*")));
	}

	public void testItemsCoerceToText() {
		assertEquals("t", new ClipData.Item("t").coerceToText(context).toString());
		assertEquals("https://example.com/a", new ClipData.Item(Uri.parse("https://example.com/a")).coerceToText(context).toString());
		assertEquals("a content URI no provider opens has no text", "",
		             new ClipData.Item(Uri.parse("content://dev.dine.framework.system.none/a")).coerceToText(context).toString());
		assertEquals("intent:#Intent;action=a.b;end", new ClipData.Item(new Intent("a.b")).coerceToText(context).toString());
	}

	public void testItemsCoerceToHtmlAndStyledText() {
		assertEquals("a &lt; b", new ClipData.Item("a < b").coerceToHtmlText(context));
		assertEquals("<b>x</b>", new ClipData.Item("x", "<b>x</b>").coerceToHtmlText(context));
		CharSequence styled = new ClipData.Item("x", "<b>x</b>").coerceToStyledText(context);
		assertEquals("x", styled.toString());
		assertTrue(styled instanceof Spanned);
		assertEquals(1, ((Spanned)styled).getSpans(0, 1, StyleSpan.class).length);
	}

	public void testDescriptionsMatchTypes() {
		assertTrue(ClipDescription.compareMimeTypes("text/plain", "text/*"));
		assertTrue(ClipDescription.compareMimeTypes("text/plain", "*/*"));
		assertFalse(ClipDescription.compareMimeTypes("text/plain", "image/*"));
		ClipDescription description = new ClipDescription("l", new String[] {"text/plain", "text/html"});
		assertTrue(description.hasMimeType("text/*"));
		assertFalse(description.hasMimeType("image/*"));
		assertEquals(Arrays.asList("text/html"), Arrays.asList(description.filterMimeTypes("text/html")));
		assertNull(description.filterMimeTypes("image/*"));
		assertEquals(0, description.getTimestamp());
	}

	public void testAnIntentKeepsItsClip() {
		Intent intent = new Intent("a.b");
		ClipData clip = ClipData.newPlainText("l", "t");
		intent.setClipData(clip);
		assertSame(clip, intent.getClipData());
		ClipData copied = new Intent(intent).getClipData();
		assertNotSame(clip, copied);
		assertEquals("t", copied.getItemAt(0).getText());
	}

	public void testIntentsWriteTheirUris() {
		Intent view = new Intent("a.b", Uri.parse("http://example.com/p"));
		view.addCategory("c.d");
		view.putExtra("s", "v w");
		assertEquals("http://example.com/p#Intent;action=a.b;category=c.d;S.s=v%20w;end", view.toUri(0));
		assertEquals("intent://example.com/p#Intent;scheme=http;action=a.b;category=c.d;S.s=v%20w;end",
		             view.toUri(Intent.URI_INTENT_SCHEME));
		Intent app = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/p?q#f")).setPackage("dev.dine.app");
		assertEquals("android-app://dev.dine.app/https/example.com/p?q#f", app.toUri(Intent.URI_ANDROID_APP_SCHEME));
		try {
			new Intent("a.b").toUri(Intent.URI_ANDROID_APP_SCHEME);
			fail("no IllegalArgumentException without a package");
		} catch (IllegalArgumentException e) {
		}
	}
}

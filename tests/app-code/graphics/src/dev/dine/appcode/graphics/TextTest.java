// SPDX-License-Identifier: MIT
package dev.dine.appcode.graphics;

import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.BoringLayout;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils.TruncateAt;
import android.text.style.AlignmentSpan;
import android.text.style.BackgroundColorSpan;
import android.text.style.LineBackgroundSpan;
import android.text.style.LineHeightSpan;
import android.text.style.ReplacementSpan;
import android.text.style.TextAppearanceSpan;
import junit.framework.TestCase;

/* Relations only: each build has its own fonts (headless: fixed metrics). */
public class TextTest extends TestCase {
	private static TextPaint paint(float size) {
		TextPaint paint = new TextPaint();
		paint.setTextSize(size);
		return paint;
	}

	private static StaticLayout layout(String text, TextPaint paint, int width) {
		return new StaticLayout(text, paint, width, Layout.Alignment.ALIGN_NORMAL, 1, 0, false);
	}

	public void testWidthGrowsWithLengthAndSize() {
		Paint small = paint(20), big = paint(40);
		assertEquals(0f, small.measureText(""));
		assertTrue(small.measureText("aa") > small.measureText("a"));
		assertTrue(big.measureText("abc") > small.measureText("abc"));
		assertEquals(small.measureText("abc"), small.measureText("xabcx", 1, 4));
		assertEquals(small.measureText("abc"), small.measureText(new char[] {'x', 'a', 'b', 'c'}, 1, 3));
	}

	/* Paint.measureText and Canvas.drawText treat a line separator as a character of one line:
	 * Layout splits paragraphs before it asks for widths. Android's advance for the separator itself
	 * is unverified; the test only needs the two halves side by side. */
	public void testLineSeparatorsStayOnOneLine() {
		Paint paint = paint(20);
		float halves = paint.measureText("ab") + paint.measureText("cd");
		for (String separator : new String[] {"\n", "\r", "\r\n", "\u2028", "\u2029"})
			assertTrue(separator.length() + " units: " + paint.measureText("ab" + separator + "cd"), paint.measureText("ab" + separator + "cd") >= halves);
	}

	public void testDefaultSizeIsTwelve() {
		Paint paint = new Paint();
		assertEquals(12f, paint.getTextSize());
		assertTrue(paint.measureText("a") > 0);
	}

	public void testFontMetrics() {
		Paint paint = paint(30);
		Paint.FontMetrics metrics = paint.getFontMetrics();
		assertTrue(metrics.ascent < 0);
		assertTrue(metrics.descent > 0);
		assertTrue(metrics.top <= metrics.ascent);
		assertTrue(metrics.descent <= metrics.bottom);
		assertEquals(metrics.descent - metrics.ascent + metrics.leading, paint.getFontMetrics(null));
		assertEquals(metrics.ascent, paint.ascent());
		assertEquals(metrics.descent, paint.descent());
	}

	public void testFontMetricsIntRoundsAsSkia() {
		Paint paint = paint(30);
		Paint.FontMetrics metrics = paint.getFontMetrics();
		Paint.FontMetricsInt ints = paint.getFontMetricsInt();
		assertEquals((int)Math.floor(metrics.top), ints.top);
		assertEquals(Math.round(metrics.ascent), ints.ascent);
		assertEquals(Math.round(metrics.descent), ints.descent);
		assertEquals((int)Math.ceil(metrics.bottom), ints.bottom);
		assertEquals(Math.round(metrics.leading), ints.leading);
		assertEquals(ints.descent - ints.ascent + ints.leading, paint.getFontMetricsInt(null));
	}

	public void testWidthsSumToTheMeasure() {
		Paint paint = paint(30);
		String text = "Hello, world";
		float[] widths = new float[text.length()];
		assertEquals(text.length(), paint.getTextWidths(text, widths));
		float sum = 0;
		for (float width : widths)
			sum += width;
		assertEquals(paint.measureText(text), sum, 0.01f);
	}

	public void testBoundsAroundTheBaseline() {
		Paint paint = paint(30);
		Rect bounds = new Rect();
		paint.getTextBounds("Ag", 0, 2, bounds);
		assertTrue(bounds.left >= -1);
		assertTrue(bounds.right <= Math.ceil(paint.measureText("Ag")) + 1);
		assertTrue(bounds.top < 0);
		assertTrue(bounds.bottom > 0);
		paint.getTextBounds("", 0, 0, bounds);
		assertTrue(bounds.isEmpty());
	}

	public void testBreakText() {
		Paint paint = paint(30);
		float three = paint.measureText("abc") + 0.5f;
		float[] measured = new float[1];
		assertEquals(3, paint.breakText("abcdef", true, three, measured));
		assertTrue(measured[0] <= three);
		assertEquals(3, paint.breakText("abcdef", false, three, null));
		assertEquals(6, paint.breakText("abcdef", true, 10000, null));
	}

	public void testBoldIsNotNarrower() {
		Paint regular = paint(30), bold = paint(30);
		bold.setTypeface(Typeface.DEFAULT_BOLD);
		assertTrue(bold.measureText("Hello") >= regular.measureText("Hello"));
	}

	public void testMonospace() {
		Paint mono = paint(30);
		mono.setTypeface(Typeface.MONOSPACE);
		assertEquals(mono.measureText("WWW"), mono.measureText("iii"), 0.01f);
	}

	public void testTypefaceKeepsStyle() {
		Typeface typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC);
		assertTrue(typeface.isBold());
		assertTrue(typeface.isItalic());
		assertEquals(Typeface.BOLD_ITALIC, typeface.getStyle());
		Paint paint = new Paint();
		assertNull(paint.getTypeface());
		paint.setTypeface(typeface);
		assertSame(typeface, paint.getTypeface());
		assertSame(typeface, new Paint(paint).getTypeface());
		paint.reset();
		assertNull(paint.getTypeface());
	}

	public void testTypefacesAreShared() {
		assertSame(Typeface.DEFAULT_BOLD, Typeface.create((String)null, Typeface.BOLD));
		assertSame(Typeface.SERIF, Typeface.create("serif", Typeface.NORMAL));
		assertSame(Typeface.create(Typeface.MONOSPACE, Typeface.ITALIC), Typeface.create("monospace", Typeface.ITALIC));
	}

	public void testLayoutLines() {
		StaticLayout layout = layout("a\nb", paint(30), 1000);
		assertEquals(2, layout.getLineCount());
		assertEquals(0, layout.getLineStart(0));
		assertEquals(2, layout.getLineEnd(0));
		assertEquals(2, layout.getLineStart(1));
		assertEquals(3, layout.getLineEnd(1));
		assertEquals(layout.getLineBottom(0), layout.getLineTop(1));
		assertTrue(layout.getLineBaseline(0) > 0);
		assertEquals(2 * layout.getLineBottom(0), layout.getHeight());
		assertEquals(1, layout.getLineForOffset(2));
		assertEquals(1, layout.getLineForVertical(layout.getLineTop(1) + 1));
	}

	public void testLayoutWrapsAtSpaces() {
		TextPaint paint = paint(30);
		assertEquals(1, layout("one two three", paint, 10000).getLineCount());
		StaticLayout narrow = layout("one two three", paint, (int)Math.ceil(paint.measureText("one two")));
		assertEquals(2, narrow.getLineCount());
		assertEquals(8, narrow.getLineStart(1));
		assertEquals(0f, narrow.getPrimaryHorizontal(0));
		assertEquals(paint.measureText("one"), narrow.getPrimaryHorizontal(3), 0.5f);
		assertEquals(3, narrow.getOffsetForHorizontal(0, paint.measureText("one")));
	}

	// Layout's line widths are floats end to end: the line's own width is the paint's, with its fraction
	public void testLineWidthKeepsItsFraction() {
		TextPaint paint = paint(13.37f);
		StaticLayout layout = layout("hello", paint, 500);
		assertEquals(Layout.getDesiredWidth("hello", paint), layout.getLineWidth(0), 0.001f);
		assertEquals(layout.getLineWidth(0), layout.getLineRight(0) - layout.getLineLeft(0), 0.001f);
	}

	public void testCenteredLineLeftKeepsItsFraction() {
		TextPaint paint = paint(13.37f);
		float width = Layout.getDesiredWidth("hello", paint);
		StaticLayout layout = new StaticLayout("hello", paint, 101, Layout.Alignment.ALIGN_CENTER, 1, 0, false);
		assertEquals((101 - width) / 2, layout.getLineLeft(0), 0.001f);
	}

	private static StaticLayout ellipsized(String text, TextPaint paint, int room) {
		return new StaticLayout(text, 0, text.length(), paint, room, Layout.Alignment.ALIGN_NORMAL, 1, 0, false, android.text.TextUtils.TruncateAt.END, room);
	}

	// the cut falls on a cluster's edge: a combining mark stays with its letter or goes with it
	public void testEllipsisCutsAtAClusterEdge() {
		TextPaint paint = paint(20);
		if (paint.measureText("e\u0301") > paint.measureText("e") + 0.01f)
			return; // the build's carets treat each unit as a cluster (headless): no cluster to cut
		String text = "cafe\u0301 au lait";
		float room = paint.measureText("caf") + (paint.measureText("e\u0301") + paint.measureText("\u2026")) * 0.9f;
		StaticLayout layout = ellipsized(text, paint, (int)room);
		int start = layout.getEllipsisStart(0);
		assertTrue("the ellipsis starts at " + start, start == 3 || start == 5);
		assertTrue("the ellipsized line is " + layout.getLineWidth(0) + " wide in " + (int)room, layout.getLineWidth(0) <= (int)room + 1);
	}

	public void testLayoutKeepsTheOffsetsOfARange() {
		StaticLayout layout = StaticLayout.Builder.obtain("xx\r\nab\n", 2, 7, paint(20), 500).build();
		assertEquals(3, layout.getLineCount());
		assertEquals(2, layout.getLineStart(0));
		assertEquals(4, layout.getLineStart(1));
		assertEquals(6, layout.getLineVisibleEnd(1));
		assertEquals(7, layout.getLineEnd(2));
	}

	public void testLayoutClampsOrThrows() {
		StaticLayout layout = layout("a\nb", paint(20), 500);
		assertEquals(0, layout.getLineForOffset(-5));
		assertEquals(1, layout.getLineForOffset(50));
		assertEquals(0, layout.getLineForVertical(-5));
		assertEquals(1, layout.getLineForVertical(10000));
		assertEquals(layout.getHeight(), layout.getLineTop(2));
		assertEquals(3, layout.getLineStart(2));
		for (int line : new int[] {-1, 2}) {
			try {
				layout.getLineWidth(line);
			} catch (IndexOutOfBoundsException expected) {
				continue;
			}
			fail("line " + line);
		}
	}

	public void testLayoutOfNoWidthOrNoText() {
		assertEquals(1, layout(null, paint(20), 0).getLineCount());
		assertEquals(1, layout("", paint(20), 0).getLineCount());
		assertEquals(3, layout("abc", paint(20), 0).getLineCount());
	}

	private static StaticLayout limited(CharSequence text, TextPaint paint, int width, int lines, TruncateAt where) {
		return StaticLayout.Builder.obtain(text, 0, text.length(), paint, width).setMaxLines(lines).setEllipsize(where).setEllipsizedWidth(width).build();
	}

	public void testAnEllipsisEndsTheLastLineAllowed() {
		TextPaint paint = paint(20);
		int width = (int)Math.ceil(paint.measureText("one two"));
		StaticLayout layout = limited("one two one two one two", paint, width, 2, TruncateAt.END);
		assertEquals(2, layout.getLineCount());
		assertEquals(0, layout.getEllipsisCount(0));
		assertTrue(layout.getEllipsisCount(1) > 0);
		assertEquals(23, layout.getLineEnd(1));
		assertTrue(layout.getLineWidth(1) <= width);
		assertEquals('\u2026', layout.getText().charAt(8 + layout.getEllipsisStart(1)));
		assertEquals(3, limited("one two one two one two", paint, width, 2, null).getLineCount());
	}

	public void testAStartEllipsisKeepsTheEnd() {
		TextPaint paint = paint(20);
		StaticLayout layout = limited("abcdefgh", paint, (int)Math.ceil(paint.measureText("\u2026fgh")), 1, TruncateAt.START);
		assertEquals(0, layout.getEllipsisStart(0));
		assertEquals(5, layout.getEllipsisCount(0));
		// not the ellipsis alone: a font may kern it with the letter behind it
		assertEquals(paint.measureText("\u2026fgh") - paint.measureText("fgh"), layout.getPrimaryHorizontal(5), 0.5f);
	}

	public void testAnEllipsisOverALineFeedKeepsAParagraphSpan() {
		SpannableString text = new SpannableString("aaa\nbbb");
		Object span = new AlignmentSpan.Standard(Layout.Alignment.ALIGN_OPPOSITE);
		text.setSpan(span, 0, 4, Spanned.SPAN_PARAGRAPH);
		StaticLayout layout = limited(text, paint(20), 500, 1, TruncateAt.END);
		assertEquals(1, layout.getLineCount());
		assertEquals('\u2026', layout.getText().charAt(layout.getEllipsisStart(0)));
		assertEquals(4, ((Spanned)layout.getText()).getSpanEnd(span));
		assertEquals(Layout.Alignment.ALIGN_OPPOSITE, layout.getParagraphAlignment(0));
	}

	public void testAMiddleEllipsisStopsAtItsLine() {
		StaticLayout layout = limited("ab\ncd", paint(20), 500, 1, TruncateAt.MIDDLE);
		assertEquals(1, layout.getLineCount());
		assertEquals(0, layout.getEllipsisCount(0));
	}

	public void testLineSpacingAndPadding() {
		TextPaint paint = paint(30);
		Paint.FontMetricsInt metrics = paint.getFontMetricsInt();
		int line = metrics.descent - metrics.ascent;
		assertEquals(2 * line + 7, new StaticLayout("a\nb", paint, 500, Layout.Alignment.ALIGN_NORMAL, 1, 7, false).getHeight());
		StaticLayout padded = new StaticLayout("a\nb", paint, 500, Layout.Alignment.ALIGN_NORMAL, 1, 0, true);
		assertEquals(metrics.top - metrics.ascent, padded.getTopPadding());
		assertEquals(metrics.bottom - metrics.descent, padded.getBottomPadding());
		assertEquals(2 * line - padded.getTopPadding() + padded.getBottomPadding(), padded.getHeight());
	}

	public void testIndentsNarrowTheirLines() {
		TextPaint paint = paint(20);
		int width = (int)Math.ceil(paint.measureText("one two"));
		int indent = (int)paint.measureText("two");
		StaticLayout layout = StaticLayout.Builder.obtain("one two one two", 0, 15, paint, width).setIndents(new int[] {indent, 0}, null).build();
		assertEquals(4, layout.getLineStart(1));
		assertEquals((float)indent, layout.getLineLeft(0));
		assertEquals(0f, layout.getLineLeft(1));
	}

	public void testEachLineBreaksAtItsOwnIndent() {
		TextPaint paint = paint(20);
		String text = "one two\nthree four five six seven eight nine ten one two\nthree four five six seven eight nine ten";
		int width = (int)Math.ceil(paint.measureText("three four five"));
		int[] left = {width / 2, 0, width / 3}, right = {0, width / 4};
		StaticLayout layout = StaticLayout.Builder.obtain(text, 0, text.length(), paint, width).setIndents(left, right).build();
		assertTrue(layout.getLineCount() + " lines", layout.getLineCount() > 4);
		for (int line = 0; line < layout.getLineCount(); line++) {
			int room = width - left[Math.min(line, 2)] - right[Math.min(line, 1)];
			String rest = text.substring(layout.getLineStart(line));
			assertEquals("line " + line, layout(rest, paint, room).getLineEnd(0), layout.getLineEnd(line) - layout.getLineStart(line));
		}
	}

	public void testALineHeightSpanStartsFromTheFontOnEachLine() {
		SpannableString text = new SpannableString("a\nb\nc");
		text.setSpan(new LineHeightSpan() {
			public void chooseHeight(CharSequence all, int start, int end, int top, int bottom, Paint.FontMetricsInt fm) {
				fm.descent += 10;
				fm.bottom += 10;
			}
		}, 0, 5, 0);
		StaticLayout layout = new StaticLayout(text, paint(20), 100, Layout.Alignment.ALIGN_NORMAL, 1, 0, false);
		int height = layout.getLineBottom(0);
		assertEquals(layout("a", paint(20), 100).getLineBottom(0) + 10, height);
		assertEquals(2 * height, layout.getLineBottom(1));
		assertEquals(3 * height, layout.getLineBottom(2));
	}

	public void testOffsetsStepThroughLines() {
		StaticLayout layout = layout("a\nb", paint(20), 500);
		assertEquals(1, layout.getOffsetToRightOf(0));
		assertEquals(2, layout.getOffsetToRightOf(1));
		assertEquals(3, layout.getOffsetToRightOf(3));
		assertEquals(1, layout.getOffsetToLeftOf(2));
		assertEquals(0, layout.getOffsetToLeftOf(0));
	}

	public void testAReplacementIsAskedForItsSize() {
		final int[] range = new int[2];
		SpannableString text = new SpannableString("ab cd");
		text.setSpan(new ReplacementSpan() {
			@Override
			public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
				range[0] = start;
				range[1] = end;
				return 10;
			}

			@Override
			public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint paint) {}
		}, 1, 4, 0);
		new StaticLayout(text, paint(20), 500, Layout.Alignment.ALIGN_NORMAL, 1, 0, false);
		assertEquals(1, range[0]);
		assertEquals(4, range[1]);
	}

	private static boolean has(Bitmap bitmap, int color) {
		for (int y = 0; y < bitmap.getHeight(); y++)
			for (int x = 0; x < bitmap.getWidth(); x++)
				if (bitmap.getPixel(x, y) == color)
					return true;
		return false;
	}

	public void testLayoutDrawsOnABitmap() {
		SpannableString text = new SpannableString("HH HH");
		text.setSpan(new BackgroundColorSpan(0xff00ff00), 3, 5, 0);
		StaticLayout layout = new StaticLayout(text, paint(40), 200, Layout.Alignment.ALIGN_NORMAL, 1, 0, false);
		Bitmap bitmap = Bitmap.createBitmap(200, 60, Bitmap.Config.ARGB_8888);
		layout.draw(new Canvas(bitmap));
		Bitmap direct = Bitmap.createBitmap(200, 60, Bitmap.Config.ARGB_8888);
		new Canvas(direct).drawText("HH", 0, 50, paint(40));
		assertEquals(has(direct, 0xff000000), has(bitmap, 0xff000000)); // headless draws no text on a bitmap
		assertTrue("no background", has(bitmap, 0xff00ff00));
		assertEquals(0, bitmap.getPixel(1, 1));
	}

	public void testAFontSpansColorIsDrawn() {
		SpannableString text = new SpannableString("HH");
		text.setSpan(new TextAppearanceSpan(null, 0, 0, ColorStateList.valueOf(0xffff0000), null), 0, 2, 0);
		Bitmap bitmap = Bitmap.createBitmap(200, 60, Bitmap.Config.ARGB_8888);
		new StaticLayout(text, paint(40), 200, Layout.Alignment.ALIGN_NORMAL, 1, 0, false).draw(new Canvas(bitmap));
		Bitmap direct = Bitmap.createBitmap(200, 60, Bitmap.Config.ARGB_8888);
		new Canvas(direct).drawText("HH", 0, 50, paint(40));
		assertEquals(has(direct, 0xff000000), has(bitmap, 0xffff0000)); // headless draws no text on a bitmap
		assertFalse("drawn in the paint's color", has(bitmap, 0xff000000));
	}

	public void testALineBackgroundIsDrawnForItsLine() {
		SpannableString text = new SpannableString("a\nb");
		text.setSpan(new LineBackgroundSpan() {
			public void drawBackground(Canvas c, Paint p, int left, int right, int top, int baseline, int bottom, CharSequence all, int start, int end, int line) {
				Paint green = new Paint();
				green.setColor(0xff00ff00);
				c.drawRect(left, top, right, bottom, green);
			}
		}, 2, 3, 0);
		StaticLayout layout = new StaticLayout(text, paint(20), 100, Layout.Alignment.ALIGN_NORMAL, 1, 0, false);
		Bitmap bitmap = Bitmap.createBitmap(100, layout.getHeight(), Bitmap.Config.ARGB_8888);
		layout.draw(new Canvas(bitmap));
		assertEquals(0, bitmap.getPixel(99, layout.getLineTop(1) - 2));
		assertEquals(0xff00ff00, bitmap.getPixel(99, layout.getLineTop(1) + 2));
	}

	public void testASelectionCoversItsLines() {
		StaticLayout layout = layout("aa\nbb", paint(20), 300);
		Path path = new Path();
		RectF bounds = new RectF();
		layout.getSelectionPath(0, 4, path);
		path.computeBounds(bounds, true);
		assertEquals(new RectF(0, 0, 300, layout.getHeight()), bounds);
		layout.getSelectionPath(2, 2, path);
		assertTrue(path.isEmpty());
	}

	public void testBoringTextIsOnePlainLine() {
		TextPaint paint = paint(20);
		assertNull(BoringLayout.isBoring("a\nb", paint));
		BoringLayout.Metrics metrics = BoringLayout.isBoring("abc", paint);
		assertEquals((int)Math.ceil(paint.measureText("abc")), metrics.width);
		assertEquals(paint.getFontMetricsInt().ascent, metrics.ascent);
		Layout layout = new BoringLayout("abc", paint, 200, Layout.Alignment.ALIGN_NORMAL, 1, 0, metrics, false);
		assertEquals(metrics.descent - metrics.ascent, layout.getHeight());
		assertEquals(1, layout.getLineCount());
	}

	private static float[] widths(Paint paint, String text) {
		float[] widths = new float[text.length()];
		paint.getTextWidths(text, widths);
		return widths;
	}

	// the letters one by one, in either direction and where the two meet
	public void testWidthsOfRightToLeftText() {
		Paint paint = paint(30);
		for (String text : new String[] {"\u05d0", "\u05d0\u05d1\u05d2", "a\u05d0", "ab \u05d0\u05d1\u05d2"}) {
			float[] widths = widths(paint, text);
			for (int i = 0; i < widths.length; i++)
				assertEquals(text + " " + i, paint.measureText(text.substring(i, i + 1)), widths[i], 1.5f);
		}
	}

	public void testASeparatorHasNoWidth() {
		Paint paint = paint(30);
		float[] widths = widths(paint, "a\nb");
		assertEquals(paint.measureText("a"), widths[0], 1.5f);
		assertEquals(paint.measureText("b"), widths[2], 1.5f);
	}

	public void testAdvancesInARun() {
		Paint paint = paint(30);
		char[] text = "abcd".toCharArray();
		assertEquals(paint.measureText("ab"), paint.getRunAdvance(text, 0, 4, 0, 4, false, 2), 1.5f);
		assertEquals(paint.measureText("b"), paint.getRunAdvance("abcd", 1, 4, 0, 4, false, 2), 1.5f);
		assertEquals(0, paint.getOffsetForAdvance(text, 0, 4, 0, 4, false, -5));
		assertEquals(2, paint.getOffsetForAdvance(text, 0, 4, 0, 4, false, paint.measureText("ab") + 1));
		assertEquals(4, paint.getOffsetForAdvance("abcd", 1, 4, 0, 4, false, 10000));
	}

	public void testAnAccentIsItsLettersCluster() {
		Paint paint = paint(30);
		float[] widths = widths(paint, "ae\u0301x");
		assertEquals(paint.measureText("e\u0301"), widths[1], 1.5f);
		assertEquals(0f, widths[2]);
		assertEquals(paint.measureText("x"), widths[3], 1.5f);
	}

	// a character with no width is no part of the letter before it: its caret is behind that letter
	public void testACharacterWithNoWidthHasItsOwnCaret() {
		TextPaint paint = paint(30);
		float a = paint.measureText("a"), ab = paint.measureText("ab");
		for (char none : new char[] {'\u061C', '\u200B', '\u200C', '\u200E', '\u2060', '\uFEFF', '\u00AD'}) {
			String name = Integer.toHexString(none);
			StaticLayout middle = layout("a" + none + "b", paint, 500), end = layout("ab" + none, paint, 500);
			assertEquals(name, a, middle.getPrimaryHorizontal(1), 1.5f);
			assertEquals(name, a, middle.getPrimaryHorizontal(2), 1.5f);
			assertEquals(name, a, end.getPrimaryHorizontal(1), 1.5f);
			assertEquals(name, ab, end.getPrimaryHorizontal(2), 1.5f);
		}
	}

	public void testACharacterWithNoWidthInRightToLeftText() {
		TextPaint paint = paint(30);
		float both = paint.measureText("\u05d0\u05d1"), second = paint.measureText("\u05d1");
		float[] front = widths(paint, "\u200F\u05d0\u05d1"), end = widths(paint, "\u05d0\u05d1\u200F");
		assertEquals(0f, front[0]);
		assertEquals(both - second, front[1], 1.5f);
		assertEquals(second, front[2], 1.5f);
		assertEquals(both - second, end[0], 1.5f);
		assertEquals(second, end[1], 1.5f);
		assertEquals(0f, end[2], 1.5f);
	}

	/* A ligature's width is all at its first letter. Which text has one depends on the font: "->" in Adwaita Sans, gtk's
	 * default font, lam and alef in the iPhone's Arabic one. */
	public void testALigatureIsOneCluster() {
		Paint paint = paint(30);
		int found = 0;
		for (String text : new String[] {"a->b", "\u0628\u0644\u0627"}) {
			boolean leftToRight = text.charAt(0) == 'a';
			float[] widths = widths(paint, text);
			if (widths[2] != 0)
				continue; // another font
			found++;
			String ligature = text.substring(1, 3);
			assertEquals(text, paint.measureText(text), sum(widths), 1.5f);
			assertTrue(text, widths[1] > 0);
			if (leftToRight)
				assertEquals(paint.measureText(ligature), widths[1], 1.5f);
			assertEquals("in the middle of it", widths[0] + widths[1] / 2, paint.getRunAdvance(text, 0, text.length(), 0, text.length(), !leftToRight, 2), 0.01f);
			assertEquals(text, widths[0] + widths[1], paint.getRunAdvance(text, 0, text.length(), 0, text.length(), !leftToRight, 3), 0.01f);
		}
		assertTrue("no ligature is one cluster", found > 0);
	}

	private static float sum(float[] widths) {
		float sum = 0;
		for (float width : widths)
			sum += width;
		return sum;
	}

	public void testAPointedLetterIsOneCluster() {
		Paint paint = paint(30);
		float[] widths = widths(paint, "\u05d0\u05d1\u05bc\u05d2");
		assertEquals(paint.measureText("\u05d1"), widths[1], 1.5f);
		assertEquals(0f, widths[2]);
		assertEquals(paint.measureText("\u05d2"), widths[3], 1.5f);
		assertEquals(widths[0] + widths[1], paint.getRunAdvance("\u05d0\u05d1\u05bc\u05d2", 0, 4, 0, 4, true, 2), 0.01f);
	}

	// where the direction turns behind a cluster of two units
	public void testAClusterBeforeATurnIsOneCluster() {
		Paint paint = paint(30);
		for (String text : new String[] {"ab \u05d0\u05d1\u05bc", "\u05d0\u05d1\u05bc ab", "\u05d0 ae\u0301"}) {
			float[] widths = widths(paint, text);
			int mark = Math.max(text.indexOf('\u05bc'), text.indexOf('\u0301'));
			assertEquals(text, paint.measureText(text.substring(mark - 1, mark + 1)), widths[mark - 1], 1.5f);
			assertEquals(text, 0f, widths[mark]);
			assertEquals(text, paint.measureText(text.substring(mark - 2, mark - 1)), widths[mark - 2], 1.5f);
		}
	}

	// Roboto's digits share one width; so do the sans font's that stands in for it
	public void testDigitsShareOneWidth() {
		Paint paint = paint(40);
		assertEquals(paint.measureText("0000"), paint.measureText("1111"));
	}

	// the other sizes outnumber coregraphics/text.c's fonts[64]
	public void testAFontTheCacheDroppedMeasuresTheSame() {
		String text = "The quick brown fox";
		Paint again = paint(33);
		float first = again.measureText(text);
		for (int size = 51; size <= 250; size++)
			paint(size).measureText(text);
		assertEquals(first, again.measureText(text));
	}
}

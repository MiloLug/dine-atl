/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from core/java/android/text/Layout.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md.
 */
package android.text;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.text.style.AlignmentSpan;
import android.text.style.CharacterStyle;
import android.text.style.LineBackgroundSpan;

/**
 * Lines, offsets and drawing of a text. Every paragraph runs left to right, and one paint measures
 * all of it: what a span changes about a measure has no effect.
 */
public abstract class Layout {
	public static final int BREAK_STRATEGY_SIMPLE = 0;
	public static final int BREAK_STRATEGY_HIGH_QUALITY = 1;
	public static final int BREAK_STRATEGY_BALANCED = 2;

	public static final int HYPHENATION_FREQUENCY_NONE = 0;
	public static final int HYPHENATION_FREQUENCY_NORMAL = 1;
	public static final int HYPHENATION_FREQUENCY_FULL = 2;

	public static final int JUSTIFICATION_MODE_NONE = 0;
	public static final int JUSTIFICATION_MODE_INTER_WORD = 1;

	public static final float DEFAULT_LINESPACING_MULTIPLIER = 1.0f;
	public static final float DEFAULT_LINESPACING_ADDITION = 0.0f;

	public static final int DIR_LEFT_TO_RIGHT = 1;
	public static final int DIR_RIGHT_TO_LEFT = -1;

	public static final Directions DIRS_ALL_LEFT_TO_RIGHT = new Directions();

	public enum Alignment {
		ALIGN_NORMAL,
		ALIGN_OPPOSITE,
		ALIGN_CENTER,
		/** @hide */
		ALIGN_LEFT,
		/** @hide */
		ALIGN_RIGHT,
	}

	/** The directional runs of a line: here always one, left to right. */
	public static class Directions {
	}

	private CharSequence mText;
	private boolean mSpannedText;
	private TextPaint mPaint;
	// The caller may change its paint later. The lines are computed once, so what measures them is a copy.
	private TextPaint mMeasurePaint;
	private int mWidth;
	private Alignment mAlignment;
	private float mSpacingMult;
	private float mSpacingAdd;

	protected Layout(CharSequence text, TextPaint paint, int width, Alignment align, float spacingMult, float spacingAdd) {
		if (paint != null) {
			paint.bgColor = 0;
			paint.baselineShift = 0;
		}
		replaceWith(text, paint, width, align, spacingMult, spacingAdd);
	}

	void replaceWith(CharSequence text, TextPaint paint, int width, Alignment align, float spacingMult, float spacingAdd) {
		if (width < 0) {
			throw new IllegalArgumentException("Layout: " + width + " < 0");
		}
		replaceText(text != null ? text : "");
		mPaint = paint;
		mMeasurePaint = new TextPaint();
		if (paint != null) {
			mMeasurePaint.set(paint);
		}
		mWidth = width;
		mAlignment = align;
		mSpacingMult = spacingMult;
		mSpacingAdd = spacingAdd;
	}

	/** For a text of the same length, with its ellipses in place. */
	void replaceText(CharSequence text) {
		mText = text;
		mSpannedText = text instanceof Spanned;
	}

	public abstract int getLineCount();

	/** @param line up to and including {@link #getLineCount}, which gives the bottom of the layout */
	public abstract int getLineTop(int line);

	public abstract int getLineDescent(int line);

	/** @param line up to and including {@link #getLineCount}, which gives the end of the text */
	public abstract int getLineStart(int line);

	public abstract int getParagraphDirection(int line);

	public abstract boolean getLineContainsTab(int line);

	public abstract Directions getLineDirections(int line);

	/** How far the first line's font reaches over its ascent: 0 or less. */
	public abstract int getTopPadding();

	public abstract int getBottomPadding();

	/** Counted from the start of the line; meaningful when {@link #getEllipsisCount} isn't 0. */
	public abstract int getEllipsisStart(int line);

	public abstract int getEllipsisCount(int line);

	public final CharSequence getText() {
		return mText;
	}

	public final TextPaint getPaint() {
		return mPaint;
	}

	/** The paint as it was when the layout was made. */
	final TextPaint getMeasurePaint() {
		return mMeasurePaint;
	}

	public final int getWidth() {
		return mWidth;
	}

	public int getEllipsizedWidth() {
		return mWidth;
	}

	public final void increaseWidthTo(int wid) {
		if (wid < mWidth) {
			throw new RuntimeException("attempted to reduce Layout width");
		}
		mWidth = wid;
	}

	public int getHeight() {
		return getLineTop(getLineCount());
	}

	public final Alignment getAlignment() {
		return mAlignment;
	}

	public final float getSpacingMultiplier() {
		return mSpacingMult;
	}

	public final float getSpacingAdd() {
		return mSpacingAdd;
	}

	protected final boolean isSpanned() {
		return mSpannedText;
	}

	/** Throws for a line outside 0 to last. */
	static void checkLine(int line, int last) {
		if (line < 0 || line > last) {
			throw new IndexOutOfBoundsException("line " + line + " of 0 to " + last);
		}
	}

	public final int getLineEnd(int line) {
		return getLineStart(line + 1);
	}

	public final int getLineBottom(int line) {
		return getLineTop(line + 1);
	}

	/** The part of the line's height that the line spacing added under its text. */
	int getLineExtra(int line) {
		return 0;
	}

	public final int getLineBaseline(int line) {
		return getLineTop(line + 1) - getLineDescent(line);
	}

	/** Negative, as in {@link Paint.FontMetricsInt}. */
	public final int getLineAscent(int line) {
		return getLineTop(line) - getLineBaseline(line);
	}

	public int getLineBounds(int line, Rect bounds) {
		if (bounds != null) {
			bounds.set(0, getLineTop(line), mWidth, getLineTop(line + 1));
		}
		return getLineBaseline(line);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public int getLineForVertical(int vertical) {
		int high = getLineCount(), low = -1;
		while (high - low > 1) {
			int guess = (high + low) / 2;
			if (getLineTop(guess) > vertical) {
				high = guess;
			} else {
				low = guess;
			}
		}
		return Math.max(low, 0);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public int getLineForOffset(int offset) {
		int high = getLineCount(), low = -1;
		while (high - low > 1) {
			int guess = (high + low) / 2;
			if (getLineStart(guess) > offset) {
				high = guess;
			} else {
				low = guess;
			}
		}
		return Math.max(low, 0);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	/** The offset after the last character that takes room: before spaces and the line's terminator. */
	public int getLineVisibleEnd(int line) {
		int start = getLineStart(line);
		int end = contentEnd(line);
		if (line == getLineCount() - 1 || end < getLineEnd(line)) {
			return end;
		}
		while (end > start && isLineEndSpace(mText.charAt(end - 1))) {
			end--;
		}
		return end;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	static boolean isLineEndSpace(char ch) {
		return ch == ' ' || ch == '\t' || ch == 0x1680 || (0x2000 <= ch && ch <= 0x200A && ch != 0x2007) || ch == 0x205F || ch == 0x3000;
	}

	/** The line's end without the line feed, or the carriage return and line feed, that ends it. */
	private int contentEnd(int line) {
		return trimTerminator(mText, getLineStart(line), getLineEnd(line));
	}

	static int trimTerminator(CharSequence text, int start, int end) {
		if (end > start && text.charAt(end - 1) == '\n') {
			end--;
			if (end > start && text.charAt(end - 1) == '\r') {
				end--;
			}
		}
		return end;
	}

	/** The text from start to end, both in line, with one character for the line's ellipsis. */
	private String shownText(int line, int start, int end) {
		int count = getEllipsisCount(line);
		if (count > 1) {
			int hidden = getLineStart(line) + getEllipsisStart(line) + 1;
			int from = Math.min(Math.max(hidden, start), end);
			int to = Math.min(Math.max(hidden + count - 1, start), end);
			return TextUtils.substring(mText, start, from) + TextUtils.substring(mText, to, end);
		}
		return TextUtils.substring(mText, start, end);
	}

	/** The x of each offset of a line, from the line's left, up to and including contentEnd. */
	private float[] carets(int line) {
		int start = getLineStart(line);
		int length = contentEnd(line) - start;
		String shown = shownText(line, start, start + length);
		float[] x = nativeCarets(mMeasurePaint.paint, shown);
		int hidden = length - shown.length();
		if (hidden == 0) {
			return x;
		}
		int first = getEllipsisStart(line) + 1;
		float[] all = new float[length + 1];
		for (int i = 0; i <= length; i++) {
			all[i] = x[i < first ? i : Math.max(first, i - hidden)];
		}
		return all;
	}

	/** Whether a caret can stand before unit i of a line. */
	private static boolean isCaretStop(float[] carets, int i) {
		return i == 0 || i == carets.length - 1 || carets[i] != carets[i - 1];
	}

	private float getHorizontal(int offset) {
		int line = getLineForOffset(offset);
		float[] carets = carets(line);
		int i = Math.min(Math.max(offset - getLineStart(line), 0), carets.length - 1);
		return getLineLeft(line) + carets[i];
	}

	public float getPrimaryHorizontal(int offset) {
		return getHorizontal(offset);
	}

	public float getSecondaryHorizontal(int offset) {
		return getHorizontal(offset);
	}

	public boolean isRtlCharAt(int offset) {
		return false;
	}

	public int getOffsetForHorizontal(int line, float horiz) {
		int start = getLineStart(line);
		float[] carets = carets(line);
		int last = carets.length - 1;
		// The end of a line that only wraps is an offset of the next line.
		if (line != getLineCount() - 1 && start + last == getLineEnd(line) && last > 0) {
			do {
				last--;
			} while (!isCaretStop(carets, last));
		}
		float x = horiz - getLineLeft(line);
		int best = 0;
		for (int i = 1; i <= last; i++) {
			if (isCaretStop(carets, i) && Math.abs(carets[i] - x) < Math.abs(carets[best] - x)) {
				best = i;
			}
		}
		return start + best;
	}

	public int getOffsetToLeftOf(int offset) {
		int line = getLineForOffset(offset);
		if (offset <= getLineStart(line)) {
			if (line == 0) {
				return offset;
			}
			line--;
		}
		int start = getLineStart(line);
		float[] carets = carets(line);
		if (offset - start > carets.length - 1) {
			return start + carets.length - 1; // over the line's terminator
		}
		int i = offset - start - 1;
		while (i > 0 && !isCaretStop(carets, i)) {
			i--;
		}
		return start + Math.max(i, 0);
	}

	public int getOffsetToRightOf(int offset) {
		int line = getLineForOffset(offset);
		int end = getLineEnd(line);
		if (offset >= end) {
			return offset;
		}
		int start = getLineStart(line);
		float[] carets = carets(line);
		int i = Math.max(offset - start, 0) + 1;
		if (i > carets.length - 1) {
			return end;
		}
		while (!isCaretStop(carets, i)) {
			i++;
		}
		return start + i;
	}

	/** The line's width without the spaces at its end. */
	public float getLineMax(int line) {
		return measure(line, getLineVisibleEnd(line));
	}

	public float getLineWidth(int line) {
		return measure(line, contentEnd(line));
	}

	private float measure(int line, int end) {
		return mMeasurePaint.measureText(shownText(line, getLineStart(line), end));
	}

	/** How much the line's indents move a line of this alignment. */
	int getIndentAdjust(int line, Alignment align) {
		return 0;
	}

	public float getLineLeft(int line) {
		Alignment align = getParagraphAlignment(line);
		switch (align != null ? align : Alignment.ALIGN_NORMAL) {
			case ALIGN_OPPOSITE:
			case ALIGN_RIGHT:
				return mWidth - getLineMax(line) + getIndentAdjust(line, Alignment.ALIGN_RIGHT);
			case ALIGN_CENTER:
				return (mWidth - getLineMax(line)) / 2 + getIndentAdjust(line, Alignment.ALIGN_CENTER);
			default:
				return getIndentAdjust(line, Alignment.ALIGN_LEFT);
		}
	}

	public float getLineRight(int line) {
		return getLineLeft(line) + getLineMax(line);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public final Alignment getParagraphAlignment(int line) {
		int start = getLineStart(line), end = getLineEnd(line);
		if (mSpannedText && start < end) {
			AlignmentSpan[] spans = ((Spanned)mText).getSpans(start, end, AlignmentSpan.class);
			if (spans.length > 0) {
				return spans[spans.length - 1].getAlignment();
			}
		}
		return mAlignment;
	}

	public final int getParagraphLeft(int line) {
		return 0;
	}

	public final int getParagraphRight(int line) {
		return mWidth;
	}

	public void getSelectionPath(int start, int end, Path dest) {
		dest.reset();
		if (start == end) {
			return;
		}
		int from = Math.min(start, end), to = Math.max(start, end);
		int first = getLineForOffset(from), last = getLineForOffset(to);
		int bottom = getLineBottom(last) - getLineExtra(last);
		if (first == last) {
			addSelection(dest, getHorizontal(from), getLineTop(first), getHorizontal(to), bottom);
			return;
		}
		// The first line's end belongs to the next line, so its x comes from the line's own width.
		addSelection(dest, getHorizontal(from), getLineTop(first), Math.max(getLineLeft(first) + getLineWidth(first), mWidth), getLineBottom(first));
		for (int line = first + 1; line < last; line++) {
			addSelection(dest, 0, getLineTop(line), mWidth, getLineBottom(line));
		}
		addSelection(dest, 0, getLineTop(last), getHorizontal(to), bottom);
	}

	private static void addSelection(Path dest, float left, float top, float right, float bottom) {
		if (left != right) {
			dest.addRect(Math.min(left, right), top, Math.max(left, right), bottom, Path.Direction.CW);
		}
	}

	public void draw(Canvas c) {
		draw(c, null, null, 0);
	}

	public void draw(Canvas canvas, Path highlight, Paint highlightPaint, int cursorOffsetVertical) {
		Rect clip = new Rect();
		if (!canvas.getClipBounds(clip)) {
			return;
		}
		int top = Math.max(clip.top, 0);
		int bottom = Math.min(clip.bottom, getHeight());
		if (top >= bottom) {
			return;
		}
		int first = getLineForVertical(top), last = getLineForVertical(bottom);
		if (mSpannedText) {
			for (int line = first; line <= last; line++) {
				drawLineBackground(canvas, line);
			}
		}
		if (highlight != null) {
			canvas.translate(0, cursorOffsetVertical);
			canvas.drawPath(highlight, highlightPaint);
			canvas.translate(0, -cursorOffsetVertical);
		}
		for (int line = first; line <= last; line++) {
			drawLine(canvas, line);
		}
	}

	private void drawLineBackground(Canvas canvas, int line) {
		int start = getLineStart(line), end = getLineEnd(line);
		if (start == end) {
			return;
		}
		for (LineBackgroundSpan span : ((Spanned)mText).getSpans(start, end, LineBackgroundSpan.class)) {
			span.drawBackground(canvas, mPaint, 0, mWidth, getLineTop(line), getLineBaseline(line), getLineBottom(line), mText, start, end, line);
		}
	}

	private void drawLine(Canvas canvas, int line) {
		int start = getLineStart(line), end = contentEnd(line);
		if (start == end) {
			return;
		}
		float x = getLineLeft(line);
		int baseline = getLineBaseline(line);
		if (!mSpannedText || ((Spanned)mText).getSpans(start, end, CharacterStyle.class).length == 0) {
			canvas.drawText(shownText(line, start, end), x, baseline, mPaint);
			return;
		}

		Spanned spanned = (Spanned)mText;
		float[] carets = carets(line);
		TextPaint paint = new TextPaint();
		int next;
		for (int run = start; run < end; run = next) {
			next = spanned.nextSpanTransition(run, end, CharacterStyle.class);
			paint.set(mPaint);
			for (CharacterStyle style : spanned.getSpans(run, next, CharacterStyle.class)) {
				style.updateDrawState(paint);
			}
			keepMeasures(paint);
			float left = x + carets[run - start];
			if (paint.bgColor != 0) {
				Paint background = new Paint();
				background.setColor(paint.bgColor);
				canvas.drawRect(left, getLineTop(line), x + carets[next - start], getLineBottom(line) - getLineExtra(line), background);
			}
			String text = shownText(line, run, next);
			if (!text.isEmpty()) {
				canvas.drawText(text, left, baseline, paint);
			}
		}
	}

	/** A span may set a color along with a font: only the color shows, so the text stays on its carets. */
	private void keepMeasures(TextPaint paint) {
		paint.setTypeface(mPaint.getTypeface());
		paint.setTextSize(mPaint.getTextSize());
		paint.setTextScaleX(mPaint.getTextScaleX());
		paint.setTextSkewX(mPaint.getTextSkewX());
		paint.setLetterSpacing(mPaint.getLetterSpacing());
		paint.setFakeBoldText(mPaint.isFakeBoldText());
	}

	public static float getDesiredWidth(CharSequence source, TextPaint paint) {
		return getDesiredWidth(source, 0, source.length(), paint);
	}

	/** The width of the widest paragraph from start to end. */
	public static float getDesiredWidth(CharSequence source, int start, int end, TextPaint paint) {
		float widest = 0;
		int next;
		for (int paragraph = start; paragraph < end; paragraph = next) {
			next = paragraphEnd(source, paragraph, end);
			String text = TextUtils.substring(source, paragraph, trimTerminator(source, paragraph, next));
			widest = Math.max(widest, paint.measureText(text));
		}
		return widest;
	}

	/** The offset after the line feed that ends the paragraph of start, or end. */
	static int paragraphEnd(CharSequence text, int start, int end) {
		int feed = TextUtils.indexOf(text, '\n', start, end);
		return feed < 0 ? end : feed + 1;
	}

	/** The x before each unit of text and, last, its advance. Units inside a cluster have its start's. */
	private static native float[] nativeCarets(long paint, String text);

	/** The ends of the lines of one paragraph, without its line feed. At least one line. */
	static native int[] nativeLineEnds(long paint, String text, float width);
}

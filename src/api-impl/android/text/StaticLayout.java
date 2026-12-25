/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from core/java/android/text/StaticLayout.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md.
 */
package android.text;

import android.graphics.Paint;
import android.text.style.LineHeightSpan;
import android.text.style.ReplacementSpan;
import java.util.Arrays;

/** The lines of a text that doesn't change. */
public class StaticLayout extends Layout {
	/**
	 * Break strategy, hyphenation, justification, text direction and fallback line spacing are taken
	 * and have no effect: the toolkit's line breaker offers none of them.
	 */
	public static final class Builder {
		private CharSequence mText;
		private int mStart, mEnd;
		private TextPaint mPaint;
		private int mWidth;
		private Alignment mAlignment = Alignment.ALIGN_NORMAL;
		private float mSpacingAdd = DEFAULT_LINESPACING_ADDITION;
		private float mSpacingMult = DEFAULT_LINESPACING_MULTIPLIER;
		private boolean mIncludePad = true;
		private int mEllipsizedWidth;
		private TextUtils.TruncateAt mEllipsize;
		private int mMaxLines = Integer.MAX_VALUE;
		private boolean mParagraphsStayOnOneLine;
		private int[] mLeftIndents, mRightIndents;

		private Builder() {}

		public static Builder obtain(CharSequence source, int start, int end, TextPaint paint, int width) {
			return new Builder().setText(source, start, end).setPaint(paint).setWidth(width);
		}

		public Builder setText(CharSequence source) {
			return setText(source, 0, source.length());
		}

		/** @hide */
		public Builder setText(CharSequence source, int start, int end) {
			mText = source;
			mStart = start;
			mEnd = end;
			return this;
		}

		/** @hide */
		public Builder setPaint(TextPaint paint) {
			mPaint = paint;
			return this;
		}

		/** @hide */
		public Builder setWidth(int width) {
			mWidth = width;
			if (mEllipsize == null) {
				mEllipsizedWidth = width;
			}
			return this;
		}

		public Builder setAlignment(Alignment alignment) {
			mAlignment = alignment;
			return this;
		}

		public Builder setTextDirection(TextDirectionHeuristic textDir) {
			return this;
		}

		public Builder setLineSpacing(float spacingAdd, float spacingMult) {
			mSpacingAdd = spacingAdd;
			mSpacingMult = spacingMult;
			return this;
		}

		public Builder setIncludePad(boolean includePad) {
			mIncludePad = includePad;
			return this;
		}

		public Builder setUseLineSpacingFromFallbacks(boolean useLineSpacingFromFallbacks) {
			return this;
		}

		public Builder setEllipsizedWidth(int ellipsizedWidth) {
			mEllipsizedWidth = ellipsizedWidth;
			return this;
		}

		public Builder setEllipsize(TextUtils.TruncateAt ellipsize) {
			mEllipsize = ellipsize;
			return this;
		}

		/** Without an ellipsis the lines past the maximum stay, as in Android. */
		public Builder setMaxLines(int maxLines) {
			mMaxLines = maxLines;
			return this;
		}

		public Builder setBreakStrategy(int breakStrategy) {
			return this;
		}

		public Builder setHyphenationFrequency(int hyphenationFrequency) {
			return this;
		}

		/** The last indent of each array holds for all lines after it. */
		public Builder setIndents(int[] leftIndents, int[] rightIndents) {
			mLeftIndents = leftIndents;
			mRightIndents = rightIndents;
			return this;
		}

		public Builder setJustificationMode(int justificationMode) {
			return this;
		}

		public StaticLayout build() {
			return new StaticLayout(this);
		}
	}

	private int mLineCount;
	// one more entry than lines: the layout's bottom and the text's end
	private int[] mTops = new int[4];
	private int[] mStarts = new int[4];
	private int[] mDescents = new int[4];
	private int[] mExtras = new int[4];
	private int[] mEllipsisStarts = new int[4];
	private int[] mEllipsisCounts = new int[4];
	private boolean[] mTabs = new boolean[4];
	private int mTopPadding, mBottomPadding;
	private boolean mEllipsized;
	private final int mEllipsizedWidth;
	private int mMaxLineHeight = -1;
	private final int[] mLeftIndents, mRightIndents;

	public StaticLayout(CharSequence source, TextPaint paint, int width, Alignment align, float spacingmult, float spacingadd, boolean includepad) {
		this(source, 0, source != null ? source.length() : 0, paint, width, align, spacingmult, spacingadd, includepad);
	}

	public StaticLayout(CharSequence source, int bufstart, int bufend, TextPaint paint, int outerwidth, Alignment align, float spacingmult, float spacingadd, boolean includepad) {
		this(source, bufstart, bufend, paint, outerwidth, align, spacingmult, spacingadd, includepad, null, 0);
	}

	/** An ellipsis without a limit of lines: each paragraph stays on one line, which is cut where it is too long. */
	public StaticLayout(CharSequence source, int bufstart, int bufend, TextPaint paint, int outerwidth, Alignment align, float spacingmult, float spacingadd, boolean includepad, TextUtils.TruncateAt ellipsize, int ellipsizedWidth) {
		this(builder(source, bufstart, bufend, paint, outerwidth, align, spacingmult, spacingadd, includepad, ellipsize, ellipsizedWidth, Integer.MAX_VALUE));
	}

	/** @hide */
	public StaticLayout(CharSequence source, int bufstart, int bufend, TextPaint paint, int outerwidth, Alignment align, TextDirectionHeuristic textDir, float spacingmult, float spacingadd, boolean includepad, TextUtils.TruncateAt ellipsize, int ellipsizedWidth, int maxLines) {
		this(builder(source, bufstart, bufend, paint, outerwidth, align, spacingmult, spacingadd, includepad, ellipsize, ellipsizedWidth, maxLines));
	}

	private static Builder builder(CharSequence source, int start, int end, TextPaint paint, int width, Alignment align, float mult, float add, boolean includePad, TextUtils.TruncateAt ellipsize, int ellipsizedWidth, int maxLines) {
		Builder b = Builder.obtain(source, start, end, paint, width)
		                .setAlignment(align)
		                .setLineSpacing(add, mult)
		                .setIncludePad(includePad)
		                .setMaxLines(maxLines);
		if (ellipsize != null) {
			b.setEllipsize(ellipsize).setEllipsizedWidth(ellipsizedWidth);
			b.mParagraphsStayOnOneLine = maxLines == Integer.MAX_VALUE && ellipsize != TextUtils.TruncateAt.MARQUEE;
		}
		return b;
	}

	private StaticLayout(Builder b) {
		super(b.mText, b.mPaint, b.mWidth, b.mAlignment, b.mSpacingMult, b.mSpacingAdd);
		mEllipsizedWidth = b.mEllipsizedWidth;
		mLeftIndents = b.mLeftIndents;
		mRightIndents = b.mRightIndents;
		CharSequence text = getText();
		if (b.mStart < 0 || b.mEnd < b.mStart || b.mEnd > text.length()) {
			throw new IndexOutOfBoundsException(b.mStart + " to " + b.mEnd + " of " + text.length());
		}
		measureReplacements(text, b.mStart, b.mEnd);
		generate(b, text);
		if (mEllipsized) {
			replaceText(withEllipses(text, b.mEllipsize));
		}
	}

	/** Apps rely on the call of getSize. The lines don't have room for its answer. */
	private void measureReplacements(CharSequence text, int start, int end) {
		if (!isSpanned()) {
			return;
		}
		Spanned spanned = (Spanned)text;
		TextPaint paint = new TextPaint();
		for (ReplacementSpan span : spanned.getSpans(start, end, ReplacementSpan.class)) {
			int from = Math.max(spanned.getSpanStart(span), start), to = Math.min(spanned.getSpanEnd(span), end);
			if (from < to) {
				paint.set(getMeasurePaint());
				span.getSize(paint, text, from, to, paint.getFontMetricsInt());
			}
		}
	}

	private void generate(Builder b, CharSequence text) {
		boolean cutsLastLine = b.mEllipsize == TextUtils.TruncateAt.END || (b.mMaxLines == 1 && b.mEllipsize != null && b.mEllipsize != TextUtils.TruncateAt.MARQUEE);
		Paint.FontMetricsInt metrics = getMeasurePaint().getFontMetricsInt();
		int next;
		for (int paragraph = b.mStart; paragraph < b.mEnd; paragraph = next) {
			next = paragraphEnd(text, paragraph, b.mEnd);
			String content = TextUtils.substring(text, paragraph, trimTerminator(text, paragraph, next));
			int[] ends = b.mParagraphsStayOnOneLine ? new int[] {content.length()} : lineEnds(content);
			int count = ends.length;
			int room = b.mMaxLines - mLineCount;
			if (cutsLastLine && 0 < room && room < count) {
				count = room; // the last line gets the rest of the paragraph, for the ellipsis to cut
			}

			LineHeightSpan[] heights = isSpanned() ? ((Spanned)text).getSpans(paragraph, next, LineHeightSpan.class) : new LineHeightSpan[0];
			int[] heightTops = new int[heights.length];
			for (int i = 0; i < heights.length; i++) {
				int start = ((Spanned)text).getSpanStart(heights[i]);
				heightTops[i] = mTops[start < paragraph ? getLineForOffset(start) : mLineCount];
			}

			int start = paragraph;
			for (int i = 0; i < count; i++) {
				int end = i == count - 1 ? next : paragraph + ends[i];
				addLine(b, text, start, end, metrics, heights, heightTops);
				if (mEllipsized && mLineCount >= b.mMaxLines) {
					return;
				}
				start = end;
			}
		}
		if ((b.mStart == b.mEnd || text.charAt(b.mEnd - 1) == '\n') && mLineCount < b.mMaxLines) {
			addLine(b, text, b.mEnd, b.mEnd, metrics, new LineHeightSpan[0], null);
		}
	}

	private int[] lineEnds(String paragraph) {
		long paint = getMeasurePaint().paint;
		int lastIndent = Math.max(mLeftIndents == null ? 0 : mLeftIndents.length, mRightIndents == null ? 0 : mRightIndents.length) - 1;
		int[] ends = new int[0];
		int count = 0, start = 0;
		do {
			int line = mLineCount + count;
			int[] rest = nativeLineEnds(paint, paragraph.substring(start), Math.max(getWidth() - indents(line), 0));
			int taken = line >= lastIndent ? rest.length : 1; // the lines after it may be wider or narrower
			ends = Arrays.copyOf(ends, count + taken);
			for (int i = 0; i < taken; i++) {
				ends[count++] = start + rest[i];
			}
			start = ends[count - 1];
		} while (start < paragraph.length());
		return ends;
	}

	private static int indent(int[] indents, int line) {
		return indents == null || indents.length == 0 ? 0 : indents[Math.min(line, indents.length - 1)];
	}

	private int indents(int line) {
		return indent(mLeftIndents, line) + indent(mRightIndents, line);
	}

	@Override
	int getIndentAdjust(int line, Alignment align) {
		switch (align) {
			case ALIGN_LEFT:
				return indent(mLeftIndents, line);
			case ALIGN_RIGHT:
				return -indent(mRightIndents, line);
			default:
				return (indent(mLeftIndents, line) - indent(mRightIndents, line)) / 2;
		}
	}

	private static Paint.FontMetricsInt copyOf(Paint.FontMetricsInt metrics) {
		Paint.FontMetricsInt copy = new Paint.FontMetricsInt();
		copy.top = metrics.top;
		copy.ascent = metrics.ascent;
		copy.descent = metrics.descent;
		copy.bottom = metrics.bottom;
		copy.leading = metrics.leading;
		return copy;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private void addLine(Builder b, CharSequence text, int start, int end, Paint.FontMetricsInt metrics, LineHeightSpan[] heights, int[] heightTops) {
		int line = mLineCount;
		if (line + 1 == mTops.length) {
			int size = 2 * mTops.length;
			mTops = Arrays.copyOf(mTops, size);
			mStarts = Arrays.copyOf(mStarts, size);
			mDescents = Arrays.copyOf(mDescents, size);
			mExtras = Arrays.copyOf(mExtras, size);
			mEllipsisStarts = Arrays.copyOf(mEllipsisStarts, size);
			mEllipsisCounts = Arrays.copyOf(mEllipsisCounts, size);
			mTabs = Arrays.copyOf(mTabs, size);
		}

		Paint.FontMetricsInt fm = copyOf(metrics); // chooseHeight may change it
		int top = mTops[line];
		for (int i = 0; i < heights.length; i++) {
			if (heights[i] instanceof LineHeightSpan.WithDensity) {
				((LineHeightSpan.WithDensity)heights[i]).chooseHeight(text, start, end, heightTops[i], top, fm, getPaint());
			} else {
				heights[i].chooseHeight(text, start, end, heightTops[i], top, fm);
			}
		}

		boolean more = end < b.mEnd;
		boolean lastVisible = line + 1 == b.mMaxLines;
		if (b.mEllipsize != null && cuts(b, line == 0, lastVisible, more)) {
			ellipsize(b, line, text, start, end, more && lastVisible);
		}

		boolean last = (mEllipsized && lastVisible) || (!more && (start == end || text.charAt(end - 1) != '\n'));
		int above = fm.ascent, below = fm.descent;
		if (b.mIncludePad && line == 0) {
			mTopPadding = fm.top - fm.ascent;
			above = fm.top;
		}
		if (b.mIncludePad && last) {
			mBottomPadding = fm.bottom - fm.descent;
			below = fm.bottom;
		}
		int extra = 0;
		if (!last) {
			float ex = (below - above) * (b.mSpacingMult - 1) + b.mSpacingAdd;
			extra = ex >= 0 ? (int)(ex + 0.5f) : -(int)(-ex + 0.5f);
		}

		if (lastVisible && !mEllipsized) {
			mMaxLineHeight = top + (b.mIncludePad ? fm.bottom : below) - above;
		}
		mStarts[line] = start;
		mStarts[line + 1] = end;
		mTops[line + 1] = top + below - above + extra;
		mDescents[line] = below + extra;
		mExtras[line] = extra;
		mTabs[line] = TextUtils.indexOf(text, '\t', start, end) >= 0;
		mLineCount++;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private static boolean cuts(Builder b, boolean first, boolean lastVisible, boolean more) {
		if (b.mParagraphsStayOnOneLine) {
			return true;
		}
		if (first && (b.mMaxLines == 1 || !more)) {
			return b.mEllipsize != TextUtils.TruncateAt.MARQUEE;
		}
		return !first && (lastVisible || !more) && b.mEllipsize == TextUtils.TruncateAt.END;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	/** @param force the text goes on after the line, so it gets an ellipsis even where all of it fits */
	private void ellipsize(Builder b, int line, CharSequence text, int start, int end, boolean force) {
		TextPaint paint = getMeasurePaint();
		String content = TextUtils.substring(text, start, trimTerminator(text, start, end));
		int visible = content.length();
		while (visible > 0 && isLineEndSpace(content.charAt(visible - 1))) {
			visible--;
		}
		float avail = mEllipsizedWidth - indents(line);
		if (paint.measureText(content, 0, visible) <= avail && !force) {
			return;
		}
		mEllipsized = true;
		avail -= paint.measureText(TextUtils.getEllipsisString(b.mEllipsize));

		// A cluster's width is on its first unit, the others have 0: no cut falls inside one.
		int length = end - start;
		float[] widths = new float[length];
		paint.getTextWidths(content, 0, content.length(), widths);
		int from = 0, to = length;
		boolean oneLine = b.mMaxLines == 1 || b.mParagraphsStayOnOneLine;
		if (b.mEllipsize == TextUtils.TruncateAt.START || b.mEllipsize == TextUtils.TruncateAt.MIDDLE) {
			if (!oneLine) {
				return;
			}
			float room = b.mEllipsize == TextUtils.TruncateAt.START ? avail : avail / 2;
			float sum = 0;
			while (to > 0 && sum + Math.abs(widths[to - 1]) <= room) {
				sum += Math.abs(widths[--to]);
			}
			while (to < length && widths[to] == 0) {
				to++;
			}
			if (b.mEllipsize == TextUtils.TruncateAt.MIDDLE) {
				from = fitting(widths, to, avail - sum);
			}
		} else {
			from = fitting(widths, length, avail);
			if (force && from == length && length > 0) {
				from--;
			}
		}
		if (from < to) {
			mEllipsisStarts[line] = from;
			mEllipsisCounts[line] = to - from;
		}
	}

	/** How many of the first count units fit. */
	private static int fitting(float[] widths, int count, float room) {
		int i = 0;
		for (float sum = 0; i < count; i++) {
			sum += Math.abs(widths[i]);
			if (sum > room) {
				break;
			}
		}
		return i;
	}

	/** The text at its length: an ellipsis and fillers in place of what each cut hides. */
	private CharSequence withEllipses(CharSequence text, TextUtils.TruncateAt where) {
		char[] chars = new char[text.length()];
		TextUtils.getChars(text, 0, chars.length, chars, 0);
		for (int line = 0; line < mLineCount; line++) {
			int start = mStarts[line] + mEllipsisStarts[line];
			for (int i = 0; i < mEllipsisCounts[line]; i++) {
				chars[start + i] = i == 0 ? TextUtils.getEllipsisString(where).charAt(0) : TextUtils.ELLIPSIS_FILLER;
			}
		}
		String result = new String(chars);
		if (!(text instanceof Spanned)) {
			return result;
		}
		return new EllipsizedText(result, (Spanned)text);
	}

	/** The spans stay the source's: a copy of a paragraph span throws once its line feed is cut. */
	private static final class EllipsizedText implements Spanned, GetChars {
		private final String shown;
		private final Spanned source;

		EllipsizedText(String shown, Spanned source) {
			this.shown = shown;
			this.source = source;
		}

		@Override
		public int length() {
			return shown.length();
		}

		@Override
		public char charAt(int index) {
			return shown.charAt(index);
		}

		@Override
		public void getChars(int start, int end, char[] dest, int destoff) {
			shown.getChars(start, end, dest, destoff);
		}

		@Override
		public CharSequence subSequence(int start, int end) {
			SpannableString part = new SpannableString(shown.substring(start, end));
			TextUtils.copySpansFrom(source, start, end, Object.class, part, 0);
			return part;
		}

		@Override
		public String toString() {
			return shown;
		}

		@Override
		public <T> T[] getSpans(int start, int end, Class<T> type) {
			return source.getSpans(start, end, type);
		}

		@Override
		public int getSpanStart(Object tag) {
			return source.getSpanStart(tag);
		}

		@Override
		public int getSpanEnd(Object tag) {
			return source.getSpanEnd(tag);
		}

		@Override
		public int getSpanFlags(Object tag) {
			return source.getSpanFlags(tag);
		}

		@Override
		public int nextSpanTransition(int start, int limit, Class type) {
			return source.nextSpanTransition(start, limit, type);
		}
	}

	@Override
	public int getLineCount() {
		return mLineCount;
	}

	@Override
	public int getLineTop(int line) {
		checkLine(line, mLineCount);
		return mTops[line];
	}

	@Override
	public int getLineStart(int line) {
		checkLine(line, mLineCount);
		return mStarts[line];
	}

	@Override
	public int getLineDescent(int line) {
		checkLine(line, mLineCount - 1);
		return mDescents[line];
	}

	@Override
	int getLineExtra(int line) {
		checkLine(line, mLineCount - 1);
		return mExtras[line];
	}

	@Override
	public int getParagraphDirection(int line) {
		checkLine(line, mLineCount - 1);
		return DIR_LEFT_TO_RIGHT;
	}

	@Override
	public boolean getLineContainsTab(int line) {
		checkLine(line, mLineCount - 1);
		return mTabs[line];
	}

	@Override
	public final Directions getLineDirections(int line) {
		checkLine(line, mLineCount - 1);
		return DIRS_ALL_LEFT_TO_RIGHT;
	}

	@Override
	public int getTopPadding() {
		return mTopPadding;
	}

	@Override
	public int getBottomPadding() {
		return mBottomPadding;
	}

	@Override
	public int getEllipsisStart(int line) {
		checkLine(line, mLineCount - 1);
		return mEllipsisStarts[line];
	}

	@Override
	public int getEllipsisCount(int line) {
		checkLine(line, mLineCount - 1);
		return mEllipsisCounts[line];
	}

	@Override
	public int getEllipsizedWidth() {
		return mEllipsizedWidth;
	}

	/** @hide with cap, the height of the lines up to the maximum */
	public int getHeight(boolean cap) {
		return cap && mMaxLineHeight != -1 ? mMaxLineHeight : getHeight();
	}
}

/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * graphics/java/android/graphics/Paint.java at android-security-10.0.0_r75,
 * Apache License 2.0; see doc/AOSP.md.
 */
package android.graphics;

import java.util.Locale;

public class Paint {
	public static final int ANTI_ALIAS_FLAG = (1 << 0);
	public static final int FILTER_BITMAP_FLAG = (1 << 1);
	public static final int DITHER_FLAG = (1 << 2);
	public static final int UNDERLINE_TEXT_FLAG = (1 << 3);
	public static final int STRIKE_THRU_TEXT_FLAG = (1 << 4);
	public static final int FAKE_BOLD_TEXT_FLAG = (1 << 5);
	public static final int LINEAR_TEXT_FLAG = (1 << 6);
	public static final int SUBPIXEL_TEXT_FLAG = (1 << 7);
	public static final int DEV_KERN_TEXT_FLAG = (1 << 8);
	public static final int LCD_RENDER_TEXT_FLAG = (1 << 9);
	public static final int EMBEDDED_BITMAP_TEXT_FLAG = (1 << 10);
	public static final int AUTO_HINTING_TEXT_FLAG = (1 << 11);
	public static final int VERTICAL_TEXT_FLAG = (1 << 12);

	public long paint; // native paint
	private Xfermode xfermode;
	private Shader shader;
	private long native_shader; // the shader's native the native paint holds
	private Align align = Align.LEFT;
	private ColorFilter color_filter;
	private Typeface typeface;

	/* Copyright (C) 2006 The Android Open Source Project */
	// always set on a new or reset Paint, whatever flags it is given
	private static final int HIDDEN_DEFAULT_PAINT_FLAGS = DEV_KERN_TEXT_FLAG | EMBEDDED_BITMAP_TEXT_FLAG | FILTER_BITMAP_FLAG;

	public Paint() {
		this(0);
	}

	public Paint(int flags) {
		paint = native_create();
		setFlags(flags | HIDDEN_DEFAULT_PAINT_FLAGS);
	}

	public Paint(Paint paint) {
		this.paint = native_clone(paint.paint);
		copyJavaState(paint);
	}

	// text styles nothing native draws: TextView sends them as text runs (TextPaint's spans)
	private boolean underline_text;
	private boolean strike_thru_text;
	private boolean fake_bold_text;
	private float text_scale_x = 1;
	private float text_skew_x;
	private float letter_spacing;
	// the flag bits nothing here acts on, reported as set; the ones above and the filter flag are kept apart
	private int passive_flags;
	private static final int ACTIVE_FLAGS = FILTER_BITMAP_FLAG | UNDERLINE_TEXT_FLAG | STRIKE_THRU_TEXT_FLAG | FAKE_BOLD_TEXT_FLAG;

	private void setFlag(int flag, boolean on) {
		passive_flags = on ? passive_flags | flag : passive_flags & ~flag;
	}

	private void copyJavaState(Paint src) {
		underline_text = src.underline_text;
		strike_thru_text = src.strike_thru_text;
		fake_bold_text = src.fake_bold_text;
		text_scale_x = src.text_scale_x;
		text_skew_x = src.text_skew_x;
		letter_spacing = src.letter_spacing;
		passive_flags = src.passive_flags;
		xfermode = src.xfermode;
		shader = src.shader;
		native_shader = src.native_shader;
		align = src.align;
		color_filter = src.color_filter;
		typeface = src.typeface;
	}

	@Override
	protected void finalize() throws Throwable {
		try {
			if (paint != 0) // a constructor that threw
				native_recycle(paint);
		} finally {
			super.finalize();
		}
	}

	public void setColor(int color) {
		native_set_color(paint, color);
	}

	public void setARGB(int a, int r, int g, int b) {
		setColor(Color.argb(a, r, g, b));
	}

	public int getColor() {
		return native_get_color(paint);
	}

	public void setAlpha(int a) {
		native_set_alpha(paint, a);
	}

	public int getAlpha() {
		return native_get_alpha(paint);
	}

	public void setAntiAlias(boolean aa) {
		setFlag(ANTI_ALIAS_FLAG, aa);
	}

	// the flag only: every backend antialiases (:=bug-tracker::ATL-137=:)
	public boolean isAntiAlias() {
		return (passive_flags & ANTI_ALIAS_FLAG) != 0;
	}

	public boolean setFontVariationSettings(String fvs) {
		return true;
	}

	public void setStrokeWidth(float width) {
		native_set_stroke_width(paint, width);
	}
	public void setTextSize(float size) {
		native_set_text_size(paint, size);
	}

	public Typeface setTypeface(Typeface typeface) {
		this.typeface = typeface;
		Typeface font = typeface != null ? typeface : Typeface.DEFAULT;
		native_set_typeface(paint, font.family, font.getStyle());
		return typeface;
	}

	private static void checkRange(int length, int start, int end) {
		if ((start | end | (end - start) | (length - end)) < 0)
			throw new IndexOutOfBoundsException();
	}

	public void getTextBounds(String text, int start, int end, Rect bounds) {
		checkRange(text.length(), start, end);
		native_get_text_bounds(paint, text, start, end, bounds);
	}
	public void getTextBounds(CharSequence text, int start, int end, Rect bounds) {
		getTextBounds(text.toString(), start, end, bounds);
	}
	public void getTextBounds(char[] text, int index, int count, Rect bounds) {
		getTextBounds(new String(text, index, count), 0, count, bounds);
	}

	public int getTextWidths(String text, int start, int end, float[] widths) {
		checkRange(text.length(), start, end);
		if (end - start > widths.length)
			throw new ArrayIndexOutOfBoundsException();
		native_get_text_widths(paint, text, start, end, widths);
		return end - start;
	}
	public int getTextWidths(String text, float[] widths) {
		return getTextWidths(text, 0, text.length(), widths);
	}
	public int getTextWidths(CharSequence text, int start, int end, float[] widths) {
		return getTextWidths(text.toString(), start, end, widths);
	}
	public int getTextWidths(char[] text, int index, int count, float[] widths) {
		return getTextWidths(new String(text, index, count), 0, count, widths);
	}
	public void setFilterBitmap(boolean filter) {
		native_set_filter_bitmap(paint, filter);
	}

	public void setFlags(int flags) {
		passive_flags = flags & ~ACTIVE_FLAGS;
		setFilterBitmap((flags & FILTER_BITMAP_FLAG) != 0);
		underline_text = (flags & UNDERLINE_TEXT_FLAG) != 0;
		strike_thru_text = (flags & STRIKE_THRU_TEXT_FLAG) != 0;
		fake_bold_text = (flags & FAKE_BOLD_TEXT_FLAG) != 0;
	}

	public void setStyle(Style style) {
		native_set_style(paint, style.ordinal());
	}

	public float ascent() {
		return getFontMetrics().ascent;
	}

	public float measureText(char[] text, int index, int count) {
		return measureText(new String(text, index, count));
	}
	public float measureText(String text, int start, int end) {
		checkRange(text.length(), start, end);
		return native_measure_text(paint, text, start, end);
	}
	public float measureText(String text) {
		return measureText(text, 0, text.length());
	}
	public float measureText(CharSequence text, int start, int end) {
		return measureText(text.toString(), start, end);
	}

	public ColorFilter setColorFilter(ColorFilter colorFilter) {
		if (colorFilter != null)
			native_set_color_filter(paint, colorFilter.atlMode(), colorFilter.atlColor(), colorFilter.atlMatrix());
		else
			native_set_color_filter(paint, -1, 0, null);
		color_filter = colorFilter;
		return colorFilter;
	}

	public ColorFilter getColorFilter() {
		return color_filter;
	}

	public Shader setShader(Shader shader) {
		this.shader = shader;
		getNativeInstance();
		return shader;
	}

	/** @hide the native paint, its shader's native up to date (a new local matrix makes a new one) */
	public long getNativeInstance() {
		long native_instance = shader != null ? shader.getNativeInstance() : 0;
		if (native_instance != native_shader) {
			native_set_shader(paint, native_instance);
			native_shader = native_instance;
		}
		return paint;
	}

	public enum Style {
		/**
		 * Geometry and text drawn with this style will be filled, ignoring all
		 * stroke-related settings in the paint.
		 */
		FILL,
		/**
		 * Geometry and text drawn with this style will be stroked, respecting
		 * the stroke-related fields on the paint.
		 */
		STROKE,
		/**
		 * Geometry and text drawn with this style will be both filled and
		 * stroked at the same time, respecting the stroke-related fields on
		 * the paint. This mode can give unexpected results if the geometry
		 * is oriented counter-clockwise. This restriction does not apply to
		 * either FILL or STROKE.
		 */
		FILL_AND_STROKE;

		public static final Style values[] = Style.values();
	}

	public static class FontMetrics {
		/**
		 * The maximum distance above the baseline for the tallest glyph in
		 * the font at a given text size.
		 */
		public float top;
		/**
		 * The recommended distance above the baseline for singled spaced text.
		 */
		public float ascent;
		/**
		 * The recommended distance below the baseline for singled spaced text.
		 */
		public float descent;
		/**
		 * The maximum distance below the baseline for the lowest glyph in
		 * the font at a given text size.
		 */
		public float bottom;
		/**
		 * The recommended additional space to add between lines of text.
		 */
		public float leading;
	}

	public static class FontMetricsInt {
		public int top;
		public int ascent;
		public int descent;
		public int bottom;
		public int leading;

		@Override
		public String toString() {
			return "FontMetricsInt: top=" + top + " ascent=" + ascent + " descent=" + descent + " bottom=" + bottom + " leading=" + leading;
		}
	}

	public int getFlags() {
		return passive_flags | (isFilterBitmap() ? FILTER_BITMAP_FLAG : 0) | (underline_text ? UNDERLINE_TEXT_FLAG : 0) | (strike_thru_text ? STRIKE_THRU_TEXT_FLAG : 0) | (fake_bold_text ? FAKE_BOLD_TEXT_FLAG : 0);
	}

	public /*native*/ int getHinting() { return 0; }
	public /*native*/ void setHinting(int mode) {}

	public void setDither(boolean dither) {
		setFlag(DITHER_FLAG, dither);
	}
	public boolean isDither() {
		return (passive_flags & DITHER_FLAG) != 0;
	}

	public void setLinearText(boolean linearText) {
		setFlag(LINEAR_TEXT_FLAG, linearText);
	}
	public void setSubpixelText(boolean subpixelText) {
		setFlag(SUBPIXEL_TEXT_FLAG, subpixelText);
	}
	public void setUnderlineText(boolean underlineText) {
		underline_text = underlineText;
	}
	public boolean isUnderlineText() {
		return underline_text;
	}
	public void setStrikeThruText(boolean strikeThruText) {
		strike_thru_text = strikeThruText;
	}
	public boolean isStrikeThruText() {
		return strike_thru_text;
	}
	public void setFakeBoldText(boolean fakeBoldText) {
		fake_bold_text = fakeBoldText;
	}

	public float getStrokeWidth() {
		return native_get_stroke_width(paint);
	}

	public /*native*/ float getStrokeMiter() { return 0; }
	public /*native*/ void setStrokeMiter(float miter) {}
	public /*native*/ float getTextSize() {
		return native_get_text_size(paint);
	}

	public float getTextScaleX() {
		return text_scale_x;
	}
	public void setTextScaleX(float scaleX) {
		text_scale_x = scaleX;
	}
	public float getTextSkewX() {
		return text_skew_x;
	}
	public void setTextSkewX(float skewX) {
		text_skew_x = skewX;
	}

	public float descent() {
		return getFontMetrics().descent;
	}
	public float getFontMetrics(FontMetrics metrics) {
		return native_get_font_metrics(paint, metrics);
	}
	public int getFontMetricsInt(FontMetricsInt fmi) {
		return native_get_font_metrics_int(paint, fmi);
	}

	public void setShadowLayer(float radius, float dx, float dy, int color) {}

	public Xfermode setXfermode(Xfermode xfermode) {
		this.xfermode = xfermode;
		native_set_blend(paint, atlBlend());
		return xfermode;
	}

	// its blend mode's number (SkBlendMode's)
	int atlBlend() {
		return xfermode instanceof PorterDuffXfermode ? ((PorterDuffXfermode)xfermode).porterDuffMode : PorterDuffXfermode.DEFAULT;
	}

	public Xfermode getXfermode() {
		return xfermode;
	}

	public void setBlendMode(BlendMode blendmode) {
		setXfermode(blendmode == null ? null : blendmode.getXfermode());
	}

	public BlendMode getBlendMode() {
		if (this.xfermode instanceof PorterDuffXfermode) {
			return BlendMode.fromValue(((PorterDuffXfermode)this.xfermode).porterDuffMode);
		}
		return null;
	}

	public void setLetterSpacing(float spacing) {
		letter_spacing = spacing;
	}

	public enum Cap {
		/**
		 * The stroke ends with the path, and does not project beyond it.
		 */
		BUTT,
		/**
		 * The stroke projects out as a semicircle, with the center at the
		 * end of the path.
		 */
		ROUND,
		/**
		 * The stroke projects out as a square, with the center at the end
		 * of the path.
		 */
		SQUARE;

		public static final Cap values[] = Cap.values();
	}

	public enum Join {
		/**
		 * The outer edges of a join meet at a sharp angle
		 */
		MITER,
		/**
		 * The outer edges of a join meet in a circular arc.
		 */
		ROUND,
		/**
		 * The outer edges of a join meet with a straight line
		 */
		BEVEL;

		public static final Join values[] = Join.values();
	}

	public enum Align {
		LEFT,
		CENTER,
		RIGHT,
	}

	public void setStrokeCap(Cap cap) {
		native_set_stroke_cap(paint, cap.ordinal());
	}

	public void setStrokeJoin(Join join) {
		native_set_stroke_join(paint, join.ordinal());
	}

	public Typeface getTypeface() {
		return typeface;
	}

	public void setTextAlign(Align align) {
		this.align = align;
		native_set_text_align(paint, align.ordinal());
	}

	public Shader getShader() {
		return shader;
	}

	public PathEffect getPathEffect() {
		return new PathEffect();
	}

	public PathEffect setPathEffect(PathEffect effect) {
		return effect;
	}

	// count < 0: backwards from the end of [index, index - count)
	public int breakText(char[] text, int index, int count, float maxWidth, float[] measuredWidth) {
		if (index < 0 || text.length - index < Math.abs(count))
			throw new ArrayIndexOutOfBoundsException();
		return breakText(new String(text, index, Math.abs(count)), count >= 0, maxWidth, measuredWidth);
	}
	public int breakText(String text, boolean measureForwards, float maxWidth, float[] measuredWidth) {
		return breakText(text, 0, text.length(), measureForwards, maxWidth, measuredWidth);
	}
	public int breakText(CharSequence text, int start, int end, boolean measureForwards, float maxWidth, float[] measuredWidth) {
		int count = end - start;
		float[] widths = new float[count];
		getTextWidths(text, start, end, widths);
		float width = 0;
		int n = 0;
		for (; n < count; n++) {
			int i = measureForwards ? n : count - 1 - n;
			if (width + widths[i] > maxWidth)
				break;
			width += widths[i];
		}
		// a pair whose low surrogate (width 0) fit without its high one
		if (!measureForwards && n > 0 && n < count && Character.isLowSurrogate(text.charAt(start + count - n)))
			n--;
		if (measuredWidth != null && measuredWidth.length > 0)
			measuredWidth[0] = width;
		return n;
	}

	public void clearShadowLayer() {}

	public boolean hasShadowLayer() {
		return false;
	}

	public FontMetrics getFontMetrics() {
		FontMetrics metrics = new FontMetrics();
		native_get_font_metrics(paint, metrics);
		return metrics;
	}

	public void setFontMetricsInt(FontMetricsInt fmi) {}

	public FontMetricsInt getFontMetricsInt() {
		FontMetricsInt fmi = new FontMetricsInt();
		native_get_font_metrics_int(paint, fmi);
		return fmi;
	}

	public void set(Paint paint) {
		if (paint == this)
			return;
		native_recycle(this.paint);
		this.paint = native_clone(paint.paint);
		copyJavaState(paint);
	}

	public boolean isFilterBitmap() {
		return native_get_filter_bitmap(paint);
	}

	public Cap getStrokeCap() {
		return Cap.values[native_get_stroke_cap(paint)];
	}

	public Join getStrokeJoin() {
		return Join.values[native_get_stroke_join(paint)];
	}

	public Locale getTextLocale() { return Locale.getDefault(); }

	public float getLetterSpacing() {
		return letter_spacing;
	}

	public Style getStyle() {
		return Style.values[native_get_style(paint)];
	}

	public Align getTextAlign() {
		return align;
	}

	public boolean hasGlyph(String text) { return false; }

	public MaskFilter setMaskFilter(MaskFilter filter) { return filter; }

	public boolean isFakeBoldText() {
		return fake_bold_text;
	}

	public void setFontFeatureSettings(String settings) {}

	public boolean getFillPath(Path src, Path dst) {
		return false;
	}

	public void reset() {
		native_recycle(paint);
		paint = native_create();
		setFlags(HIDDEN_DEFAULT_PAINT_FLAGS);
		xfermode = null;
		shader = null;
		native_shader = 0;
		align = Align.LEFT;
		color_filter = null;
		typeface = null;
		underline_text = strike_thru_text = fake_bold_text = false;
		text_scale_x = 1;
		text_skew_x = 0;
		letter_spacing = 0;
	}

	private static native long native_create();
	private static native long native_clone(long paint);
	private static native void native_recycle(long paint);
	private static native void native_set_color(long paint, int color);
	private static native void native_set_blend(long paint, int mode);
	private static native int native_get_color(long paint);
	private static native void native_set_alpha(long paint, int alpha);
	private static native int native_get_alpha(long paint);
	private static native void native_set_style(long paint, int style);
	private static native int native_get_style(long paint);
	private static native void native_set_stroke_width(long paint, float width);
	private static native float native_get_stroke_width(long paint);
	private static native void native_set_stroke_cap(long paint, int cap);
	private static native int native_get_stroke_cap(long paint);
	private static native void native_set_stroke_join(long paint, int join);
	private static native int native_get_stroke_join(long paint);
	private static native void native_set_text_size(long paint, float size);
	private static native float native_get_text_size(long paint);
	private static native void native_set_color_filter(long paint, int mode, int color, float[] matrix);
	private static native void native_set_shader(long paint, long shader);
	private static native void native_set_typeface(long paint, int family, int style);
	private static native float native_measure_text(long paint, String text, int start, int end);
	private static native void native_get_text_widths(long paint, String text, int start, int end, float[] widths);
	private static native void native_get_text_bounds(long paint, String text, int start, int end, Rect bounds);
	private static native void native_set_text_align(long paint, int align);
	private static native void native_set_filter_bitmap(long paint, boolean filter);
	private static native boolean native_get_filter_bitmap(long paint);
	private static native float native_get_font_metrics(long paint, FontMetrics metrics);
	private static native int native_get_font_metrics_int(long paint, FontMetricsInt metrics);
}

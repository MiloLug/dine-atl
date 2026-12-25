/* Portions Copyright (C) 2006 The Android Open Source Project, from graphics/java/android/graphics/Paint.java
 * at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.graphics;

import android.graphics.fonts.FontVariationAxis;
import android.os.LocaleList;
import android.text.TextUtils;
import java.text.BreakIterator;
import java.util.Locale;

/**
 * Drawing state. What the gfx slot draws with is in the native paint; the settings it has no call
 * for (path effects, shadow layers, mask filters, hinting, text scale and skew, letter spacing, font
 * features, the miter limit) are kept here and only read back.
 */
public class Paint {
	public static final int ANTI_ALIAS_FLAG = 0x01;
	public static final int FILTER_BITMAP_FLAG = 0x02;
	public static final int DITHER_FLAG = 0x04;
	public static final int UNDERLINE_TEXT_FLAG = 0x08;
	public static final int STRIKE_THRU_TEXT_FLAG = 0x10;
	public static final int FAKE_BOLD_TEXT_FLAG = 0x20;
	public static final int LINEAR_TEXT_FLAG = 0x40;
	public static final int SUBPIXEL_TEXT_FLAG = 0x80;
	/** @hide */
	public static final int DEV_KERN_TEXT_FLAG = 0x100;
	/** @hide */
	public static final int LCD_RENDER_TEXT_FLAG = 0x200;
	public static final int EMBEDDED_BITMAP_TEXT_FLAG = 0x400;
	/** @hide */
	public static final int AUTO_HINTING_TEXT_FLAG = 0x800;
	/** @hide */
	public static final int VERTICAL_TEXT_FLAG = 0x1000;

	/* Copyright (C) 2006 The Android Open Source Project */
	// These flags are always set on a new/reset paint, even if flags 0 is passed.
	static final int HIDDEN_DEFAULT_PAINT_FLAGS = DEV_KERN_TEXT_FLAG | EMBEDDED_BITMAP_TEXT_FLAG
	                                              | FILTER_BITMAP_FLAG;

	public static final int HINTING_OFF = 0x0;
	public static final int HINTING_ON = 0x1;

	private static final float DEFAULT_MITER = 4; // Skia's

	public enum Style {
		FILL,
		STROKE,
		FILL_AND_STROKE;

		/** @hide by ordinal */
		public static final Style[] values = values();
	}

	public enum Cap {
		BUTT,
		ROUND,
		SQUARE;

		/** @hide by ordinal */
		public static final Cap[] values = values();
	}

	public enum Join {
		MITER,
		ROUND,
		BEVEL;

		/** @hide by ordinal */
		public static final Join[] values = values();
	}

	public enum Align {
		LEFT,
		CENTER,
		RIGHT
	}

	/** @hide the struct gfx_paint; its shader is as of the last setShader or getNativeInstance */
	public long paint;

	private int flags;
	private Shader shader;
	private long native_shader; // paint's; its reference keeps the address from being used again
	private ColorFilter color_filter;
	private Xfermode xfermode;
	private Typeface typeface;
	private Align align = Align.LEFT;
	private PathEffect path_effect;
	private MaskFilter mask_filter;
	private float miter = DEFAULT_MITER;
	private int hinting = HINTING_ON;
	private float text_scale = 1;
	private float text_skew;
	private float letter_spacing;
	private float word_spacing;
	private boolean elegant_text_height;
	private LocaleList locales = LocaleList.getAdjustedDefault();
	private String font_features;
	private float shadow_radius, shadow_dx, shadow_dy;
	private int shadow_color;

	public Paint() {
		this(0);
	}

	public Paint(int flags) {
		paint = nativeCreate();
		setFlags(flags | HIDDEN_DEFAULT_PAINT_FLAGS);
	}

	public Paint(Paint paint) {
		this.paint = nativeClone(paint.getNativeInstance());
		copyFields(paint);
	}

	@Override
	protected void finalize() throws Throwable {
		try {
			nativeFree(paint);
			paint = 0;
		} finally {
			super.finalize();
		}
	}

	private void replaceNative(long replacement) {
		long old = paint;
		paint = replacement;
		nativeFree(old);
	}

	public void reset() {
		replaceNative(nativeCreate());
		setFlags(HIDDEN_DEFAULT_PAINT_FLAGS);
		shader = null;
		native_shader = 0;
		color_filter = null;
		xfermode = null;
		typeface = null;
		align = Align.LEFT;
		path_effect = null;
		mask_filter = null;
		miter = DEFAULT_MITER;
		hinting = HINTING_ON;
		text_scale = 1;
		text_skew = 0;
		letter_spacing = 0;
		word_spacing = 0;
		elegant_text_height = false;
		locales = LocaleList.getAdjustedDefault();
		font_features = null;
		clearShadowLayer();
	}

	public void set(Paint src) {
		if (this == src)
			return;
		replaceNative(nativeClone(src.getNativeInstance()));
		copyFields(src);
	}

	private void copyFields(Paint src) {
		flags = src.flags;
		shader = src.shader;
		native_shader = src.native_shader;
		color_filter = src.color_filter;
		xfermode = src.xfermode;
		typeface = src.typeface;
		align = src.align;
		path_effect = src.path_effect;
		mask_filter = src.mask_filter;
		miter = src.miter;
		hinting = src.hinting;
		text_scale = src.text_scale;
		text_skew = src.text_skew;
		letter_spacing = src.letter_spacing;
		word_spacing = src.word_spacing;
		elegant_text_height = src.elegant_text_height;
		locales = src.locales;
		font_features = src.font_features;
		shadow_radius = src.shadow_radius;
		shadow_dx = src.shadow_dx;
		shadow_dy = src.shadow_dy;
		shadow_color = src.shadow_color;
	}

	/** @hide the native paint, with a local matrix that the shader got since */
	public long getNativeInstance() {
		long current = shader != null ? shader.getNativeInstance() : 0;
		if (current != native_shader) {
			nativeSetShader(paint, current);
			native_shader = current;
		}
		return paint;
	}

	/** Picture's copy: it keeps the shader's local matrix of now, and has no Shader to show. */
	static Paint atlSnapshot(Paint src) {
		if (src == null)
			return null;
		Paint copy = new Paint(src);
		copy.shader = null;
		copy.native_shader = 0; // so that getNativeInstance leaves the native's
		return copy;
	}

	public int getFlags() {
		return flags;
	}

	public void setFlags(int flags) {
		this.flags = flags;
		nativeSetFilterBitmap(paint, (flags & FILTER_BITMAP_FLAG) != 0);
	}

	private boolean hasFlag(int flag) {
		return (flags & flag) != 0;
	}

	private void setFlag(int flag, boolean on) {
		setFlags(on ? flags | flag : flags & ~flag);
	}

	public int getHinting() {
		return hinting;
	}

	public void setHinting(int mode) {
		hinting = mode;
	}

	public boolean isAntiAlias() {
		return hasFlag(ANTI_ALIAS_FLAG);
	}

	public void setAntiAlias(boolean aa) {
		setFlag(ANTI_ALIAS_FLAG, aa);
	}

	public boolean isDither() {
		return hasFlag(DITHER_FLAG);
	}

	public void setDither(boolean dither) {
		setFlag(DITHER_FLAG, dither);
	}

	public boolean isLinearText() {
		return hasFlag(LINEAR_TEXT_FLAG);
	}

	public void setLinearText(boolean linearText) {
		setFlag(LINEAR_TEXT_FLAG, linearText);
	}

	public boolean isSubpixelText() {
		return hasFlag(SUBPIXEL_TEXT_FLAG);
	}

	public void setSubpixelText(boolean subpixelText) {
		setFlag(SUBPIXEL_TEXT_FLAG, subpixelText);
	}

	public boolean isUnderlineText() {
		return hasFlag(UNDERLINE_TEXT_FLAG);
	}

	public void setUnderlineText(boolean underlineText) {
		setFlag(UNDERLINE_TEXT_FLAG, underlineText);
	}

	public boolean isStrikeThruText() {
		return hasFlag(STRIKE_THRU_TEXT_FLAG);
	}

	public void setStrikeThruText(boolean strikeThruText) {
		setFlag(STRIKE_THRU_TEXT_FLAG, strikeThruText);
	}

	public boolean isFakeBoldText() {
		return hasFlag(FAKE_BOLD_TEXT_FLAG);
	}

	public void setFakeBoldText(boolean fakeBoldText) {
		setFlag(FAKE_BOLD_TEXT_FLAG, fakeBoldText);
	}

	public boolean isFilterBitmap() {
		return hasFlag(FILTER_BITMAP_FLAG);
	}

	public void setFilterBitmap(boolean filter) {
		setFlag(FILTER_BITMAP_FLAG, filter);
	}

	public Style getStyle() {
		return Style.values[nativeGetStyle(paint)];
	}

	public void setStyle(Style style) {
		nativeSetStyle(paint, style.ordinal());
	}

	public int getColor() {
		return nativeGetColor(paint);
	}

	public void setColor(int color) {
		nativeSetColor(paint, color);
	}

	/** An sRGB color long. */
	public void setColor(long color) {
		setColor(Color.toArgb(color));
	}

	public int getAlpha() {
		return Color.alpha(getColor());
	}

	public void setAlpha(int a) {
		nativeSetAlpha(paint, Math.max(0, Math.min(255, a)));
	}

	public void setARGB(int a, int r, int g, int b) {
		setColor(Color.argb(a, r, g, b));
	}

	public float getStrokeWidth() {
		return nativeGetStrokeWidth(paint);
	}

	/** 0 is a hairline: 1 wide, before the canvas's matrix (bug-tracker ATL-46). */
	public void setStrokeWidth(float width) {
		if (width >= 0) // SkPaint ignores the others
			nativeSetStrokeWidth(paint, width);
	}

	public float getStrokeMiter() {
		return miter;
	}

	public void setStrokeMiter(float miter) {
		if (miter >= 0)
			this.miter = miter;
	}

	public Cap getStrokeCap() {
		return Cap.values[nativeGetStrokeCap(paint)];
	}

	public void setStrokeCap(Cap cap) {
		nativeSetStrokeCap(paint, cap.ordinal());
	}

	public Join getStrokeJoin() {
		return Join.values[nativeGetStrokeJoin(paint)];
	}

	public void setStrokeJoin(Join join) {
		nativeSetStrokeJoin(paint, join.ordinal());
	}

	/** A stroke's outline can't be computed: dst becomes src, and false says "not to be filled", as for a hairline. */
	public boolean getFillPath(Path src, Path dst) {
		dst.set(src);
		return getStyle() == Style.FILL;
	}

	public Shader getShader() {
		return shader;
	}

	public Shader setShader(Shader shader) {
		long current = shader != null ? shader.getNativeInstance() : 0; // throws for a recycled bitmap
		nativeSetShader(paint, current);
		native_shader = current;
		this.shader = shader;
		return shader;
	}

	public ColorFilter getColorFilter() {
		return color_filter;
	}

	/** Takes the filter as it is now; one that changes later needs another call. */
	public ColorFilter setColorFilter(ColorFilter filter) {
		if (filter != null)
			nativeSetColorFilter(paint, filter.atlMode(), filter.atlColor(), filter.atlMatrix());
		else
			nativeSetColorFilter(paint, -1, 0, null);
		color_filter = filter;
		return filter;
	}

	public Xfermode getXfermode() {
		return xfermode;
	}

	public Xfermode setXfermode(Xfermode xfermode) {
		this.xfermode = xfermode;
		nativeSetBlend(paint, atlBlendMode());
		return xfermode;
	}

	public BlendMode getBlendMode() {
		return xfermode != null ? BlendMode.fromValue(xfermode.porterDuffMode) : null;
	}

	public void setBlendMode(BlendMode blendmode) {
		setXfermode(blendmode != null ? blendmode.getXfermode() : null);
	}

	/** An SkBlendMode number. */
	int atlBlendMode() {
		return xfermode != null ? xfermode.porterDuffMode : Xfermode.DEFAULT;
	}

	public PathEffect getPathEffect() {
		return path_effect;
	}

	public PathEffect setPathEffect(PathEffect effect) {
		path_effect = effect;
		return effect;
	}

	public MaskFilter getMaskFilter() {
		return mask_filter;
	}

	public MaskFilter setMaskFilter(MaskFilter maskfilter) {
		mask_filter = maskfilter;
		return maskfilter;
	}

	public Typeface getTypeface() {
		return typeface;
	}

	/** Null is the default typeface. */
	public Typeface setTypeface(Typeface typeface) {
		Typeface drawn = typeface != null ? typeface : Typeface.DEFAULT;
		nativeSetTypeface(paint, drawn.family, drawn.getStyle());
		this.typeface = typeface;
		return typeface;
	}

	public void setShadowLayer(float radius, float dx, float dy, int shadowColor) {
		shadow_radius = radius;
		shadow_dx = dx;
		shadow_dy = dy;
		shadow_color = shadowColor;
	}

	public void clearShadowLayer() {
		setShadowLayer(0, 0, 0, 0);
	}

	/** @hide */
	public boolean hasShadowLayer() {
		return shadow_radius > 0;
	}

	public float getShadowLayerRadius() {
		return shadow_radius;
	}

	public float getShadowLayerDx() {
		return shadow_dx;
	}

	public float getShadowLayerDy() {
		return shadow_dy;
	}

	public int getShadowLayerColor() {
		return shadow_color;
	}

	public Align getTextAlign() {
		return align;
	}

	public void setTextAlign(Align align) {
		nativeSetTextAlign(paint, align.ordinal());
		this.align = align;
	}

	public Locale getTextLocale() {
		return locales.get(0);
	}

	public LocaleList getTextLocales() {
		return locales;
	}

	public void setTextLocale(Locale locale) {
		if (locale == null)
			throw new IllegalArgumentException("locale cannot be null");
		locales = new LocaleList(locale);
	}

	public void setTextLocales(LocaleList locales) {
		if (locales == null || locales.isEmpty())
			throw new IllegalArgumentException("locales cannot be null or empty");
		this.locales = locales;
	}

	public boolean isElegantTextHeight() {
		return elegant_text_height;
	}

	public void setElegantTextHeight(boolean elegant) {
		elegant_text_height = elegant;
	}

	public float getTextSize() {
		return nativeGetTextSize(paint);
	}

	public void setTextSize(float textSize) {
		if (textSize >= 0) // SkFont ignores the others
			nativeSetTextSize(paint, textSize);
	}

	public float getTextScaleX() {
		return text_scale;
	}

	public void setTextScaleX(float scaleX) {
		text_scale = scaleX;
	}

	public float getTextSkewX() {
		return text_skew;
	}

	public void setTextSkewX(float skewX) {
		text_skew = skewX;
	}

	public float getLetterSpacing() {
		return letter_spacing;
	}

	public void setLetterSpacing(float letterSpacing) {
		letter_spacing = letterSpacing;
	}

	public float getWordSpacing() {
		return word_spacing;
	}

	public void setWordSpacing(float wordSpacing) {
		word_spacing = wordSpacing;
	}

	public String getFontFeatureSettings() {
		return font_features;
	}

	public void setFontFeatureSettings(String settings) {
		font_features = settings != null && settings.isEmpty() ? null : settings;
	}

	/** None is ever in effect. */
	public String getFontVariationSettings() {
		return null;
	}

	/** No typeface here has an axis, so only the empty setting takes effect. */
	public boolean setFontVariationSettings(String settings) {
		if (settings == null || settings.isEmpty())
			return true;
		FontVariationAxis.fromFontVariationSettings(settings); // throws for a malformed one
		return false;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public static class FontMetrics {
		/** The maximum distance above the baseline for the tallest glyph in the font at a given text size. */
		public float top;
		/** The recommended distance above the baseline for singled spaced text. */
		public float ascent;
		/** The recommended distance below the baseline for singled spaced text. */
		public float descent;
		/** The maximum distance below the baseline for the lowest glyph in the font at a given text size. */
		public float bottom;
		/** The recommended additional space to add between lines of text. */
		public float leading;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	/** FontMetrics in ints, for clients that lay text out on whole pixels. */
	public static class FontMetricsInt {
		public int top;
		public int ascent;
		public int descent;
		public int bottom;
		public int leading;

		@Override
		public String toString() {
			return "FontMetricsInt: top=" + top + " ascent=" + ascent +
			       " descent=" + descent + " bottom=" + bottom +
			       " leading=" + leading;
		}
	}

	/** The distance above the baseline, negative. */
	public float ascent() {
		return getFontMetrics().ascent;
	}

	public float descent() {
		return getFontMetrics().descent;
	}

	/** Fills metrics unless it is null, and returns the line spacing. */
	public float getFontMetrics(FontMetrics metrics) {
		return nativeGetFontMetrics(paint, metrics);
	}

	public FontMetrics getFontMetrics() {
		FontMetrics fm = new FontMetrics();
		getFontMetrics(fm);
		return fm;
	}

	/** Fills fmi unless it is null, and returns the line spacing. */
	public int getFontMetricsInt(FontMetricsInt fmi) {
		return nativeGetFontMetricsInt(paint, fmi);
	}

	public FontMetricsInt getFontMetricsInt() {
		FontMetricsInt fm = new FontMetricsInt();
		getFontMetricsInt(fm);
		return fm;
	}

	public float getFontSpacing() {
		return getFontMetrics(null);
	}

	private static void checkText(Object text) {
		if (text == null)
			throw new IllegalArgumentException("text cannot be null");
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private static void checkRange(char[] text, int index, int count) {
		if ((index | count) < 0 || index + count > text.length) {
			throw new ArrayIndexOutOfBoundsException();
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private static void checkRange(CharSequence text, int start, int end) {
		if ((start | end | (end - start) | (text.length() - end)) < 0) {
			throw new IndexOutOfBoundsException();
		}
	}

	private static char[] chars(CharSequence text, int start, int end) {
		char[] chars = new char[end - start];
		TextUtils.getChars(text, start, end, chars, 0);
		return chars;
	}

	/** The advance from start to offset; the context and isRtl don't count. */
	public float getRunAdvance(char[] text, int start, int end, int contextStart, int contextEnd, boolean isRtl, int offset) {
		checkText(text);
		checkRunRange(text.length, start, end, contextStart, contextEnd);
		if (offset < start || offset > end)
			throw new IndexOutOfBoundsException();
		float[] widths = new float[end - start];
		getTextWidths(text, start, end - start, widths);
		float advance = 0;
		int cluster = 0; // the one that holds the offset
		for (int i = 0; i < offset - start; i++) {
			advance += widths[i];
			if (widths[i] != 0)
				cluster = i;
		}
		if (offset == end || widths[offset - start] != 0)
			return advance;
		int next = offset - start + 1;
		while (next < widths.length && widths[next] == 0)
			next++;
		BreakIterator letters = BreakIterator.getCharacterInstance();
		letters.setText(new String(text, start + cluster, next - cluster));
		int all = 0, after = 0; // a ligature's width in even parts, as AOSP's
		for (int at = letters.first(); at < next - cluster; at = letters.next()) {
			all++;
			if (cluster + at >= offset - start)
				after++;
		}
		return advance - widths[cluster] * after / all;
	}

	public float getRunAdvance(CharSequence text, int start, int end, int contextStart, int contextEnd, boolean isRtl, int offset) {
		checkText(text);
		checkRunRange(text.length(), start, end, contextStart, contextEnd);
		return getRunAdvance(chars(text, start, end), 0, end - start, 0, end - start, isRtl, offset - start);
	}

	/** The offset between two clusters whose advance is nearest. */
	public int getOffsetForAdvance(char[] text, int start, int end, int contextStart, int contextEnd, boolean isRtl, float advance) {
		checkText(text);
		checkRunRange(text.length, start, end, contextStart, contextEnd);
		float[] widths = new float[end - start];
		getTextWidths(text, start, end - start, widths);
		int offset = start;
		float before = 0;
		for (int i = 0; i < widths.length; i++) {
			int next = i + 1;
			while (next < widths.length && widths[next] == 0)
				next++;
			if (before + widths[i] / 2 > advance)
				break;
			before += widths[i];
			offset = start + next;
			i = next - 1;
		}
		return offset;
	}

	public int getOffsetForAdvance(CharSequence text, int start, int end, int contextStart, int contextEnd, boolean isRtl, float advance) {
		checkText(text);
		checkRunRange(text.length(), start, end, contextStart, contextEnd);
		return getOffsetForAdvance(chars(text, start, end), 0, end - start, 0, end - start, isRtl, advance) + start;
	}

	private static void checkRunRange(int length, int start, int end, int contextStart, int contextEnd) {
		if ((contextStart | start - contextStart | end - start | contextEnd - end | length - contextEnd) < 0)
			throw new IndexOutOfBoundsException();
	}

	public float measureText(char[] text, int index, int count) {
		checkText(text);
		checkRange(text, index, count);
		return count == 0 ? 0 : nativeMeasureText(paint, text, index, count);
	}

	public float measureText(String text, int start, int end) {
		return measureText((CharSequence)text, start, end);
	}

	public float measureText(String text) {
		checkText(text);
		return measureText(text, 0, text.length());
	}

	public float measureText(CharSequence text, int start, int end) {
		checkText(text);
		checkRange(text, start, end);
		return measureText(chars(text, start, end), 0, end - start);
	}

	/** A negative count measures from the range's end backwards. */
	public int breakText(char[] text, int index, int count, float maxWidth, float[] measuredWidth) {
		checkText(text);
		int length = Math.abs(count);
		if (index < 0 || length < 0 || text.length - index < length)
			throw new ArrayIndexOutOfBoundsException();
		if (count == 0)
			return 0;
		return nativeBreakText(paint, text, index, length, count > 0, maxWidth, measuredWidth);
	}

	public int breakText(CharSequence text, int start, int end, boolean measureForwards, float maxWidth, float[] measuredWidth) {
		checkText(text);
		checkRange(text, start, end);
		int count = end - start;
		return breakText(chars(text, start, end), 0, measureForwards ? count : -count, maxWidth, measuredWidth);
	}

	public int breakText(String text, boolean measureForwards, float maxWidth, float[] measuredWidth) {
		checkText(text);
		return breakText(text, 0, text.length(), measureForwards, maxWidth, measuredWidth);
	}

	/** Each cluster's width at its first unit, and 0 at the others. */
	public int getTextWidths(char[] text, int index, int count, float[] widths) {
		checkText(text);
		checkRange(text, index, count);
		if (count > widths.length)
			throw new ArrayIndexOutOfBoundsException();
		if (count > 0)
			nativeGetTextWidths(paint, text, index, count, widths);
		return count;
	}

	public int getTextWidths(CharSequence text, int start, int end, float[] widths) {
		checkText(text);
		checkRange(text, start, end);
		return getTextWidths(chars(text, start, end), 0, end - start, widths);
	}

	public int getTextWidths(String text, int start, int end, float[] widths) {
		return getTextWidths((CharSequence)text, start, end, widths);
	}

	public int getTextWidths(String text, float[] widths) {
		checkText(text);
		return getTextWidths(text, 0, text.length(), widths);
	}

	/** The ink around the origin of the baseline, rounded outward. */
	public void getTextBounds(char[] text, int index, int count, Rect bounds) {
		checkText(text);
		checkRange(text, index, count);
		if (bounds == null)
			throw new NullPointerException("need bounds Rect");
		nativeGetTextBounds(paint, text, index, count, bounds);
	}

	public void getTextBounds(CharSequence text, int start, int end, Rect bounds) {
		checkText(text);
		checkRange(text, start, end);
		getTextBounds(chars(text, start, end), 0, end - start, bounds);
	}

	public void getTextBounds(String text, int start, int end, Rect bounds) {
		getTextBounds((CharSequence)text, start, end, bounds);
	}

	/**
	 * Whether string is one cluster. The backends draw a character that their font lacks from another
	 * font and don't tell, so every single cluster counts as drawable.
	 */
	public boolean hasGlyph(String string) {
		int length = string.length();
		if (length == 0)
			return false;
		float[] widths = new float[length];
		getTextWidths(string, widths);
		for (int i = 1; i < length; i++)
			if (widths[i] != 0)
				return false;
		return true;
	}

	private static native long nativeCreate();
	private static native long nativeClone(long paint);
	private static native void nativeFree(long paint);
	private static native void nativeSetShader(long paint, long shader);
	private static native void nativeSetColorFilter(long paint, int mode, int color, float[] matrix);
	private static native void nativeSetBlend(long paint, int mode);
	private static native void nativeSetFilterBitmap(long paint, boolean filter);
	private static native int nativeGetColor(long paint);
	private static native void nativeSetColor(long paint, int color);
	private static native void nativeSetAlpha(long paint, int alpha);
	private static native int nativeGetStyle(long paint);
	private static native void nativeSetStyle(long paint, int style);
	private static native float nativeGetStrokeWidth(long paint);
	private static native void nativeSetStrokeWidth(long paint, float width);
	private static native int nativeGetStrokeCap(long paint);
	private static native void nativeSetStrokeCap(long paint, int cap);
	private static native int nativeGetStrokeJoin(long paint);
	private static native void nativeSetStrokeJoin(long paint, int join);
	private static native void nativeSetTypeface(long paint, int family, int style);
	private static native void nativeSetTextAlign(long paint, int align);
	private static native float nativeGetTextSize(long paint);
	private static native void nativeSetTextSize(long paint, float size);
	private static native float nativeGetFontMetrics(long paint, FontMetrics metrics);
	private static native int nativeGetFontMetricsInt(long paint, FontMetricsInt metrics);
	private static native float nativeMeasureText(long paint, char[] text, int start, int count);
	private static native int nativeBreakText(long paint, char[] text, int start, int count, boolean forwards, float max_width, float[] measured_width);
	private static native void nativeGetTextWidths(long paint, char[] text, int start, int count, float[] widths);
	private static native void nativeGetTextBounds(long paint, char[] text, int start, int count, Rect bounds);
}

/*
 * Copyright (C) 2006 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * graphics/java/android/graphics/drawable/Drawable.java at android-security-10.0.0_r75, without its
 * documentation, with the tag table of graphics/java/android/graphics/drawable/DrawableInflater.java
 * at the same tag; modified for ATL: a concrete class whose native paintable the toolkits show.
 */

package android.graphics.drawable;

import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.content.res.Resources.Theme;
import android.content.res.TypedArray;
import android.content.res.XmlResourceParser;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlendMode;
import android.graphics.BlendModeColorFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Insets;
import android.graphics.NinePatch;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuff.Mode;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.Region;
import android.graphics.Xfermode;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.StateSet;
import android.util.TypedValue;
import android.util.Xml;
import android.view.InflateException;

import com.android.internal.R;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.Arrays;

public class Drawable {
	private static final Rect ZERO_BOUNDS_RECT = new Rect();

	static final PorterDuff.Mode DEFAULT_TINT_MODE = PorterDuff.Mode.SRC_IN;

	static final BlendMode DEFAULT_BLEND_MODE = BlendMode.SRC_IN;

	private int[] mStateSet = StateSet.WILD_CARD;
	private int mLevel = 0;
	private int mChangingConfigurations = 0;
	private Rect mBounds = ZERO_BOUNDS_RECT;
	private WeakReference<Callback> mCallback = null;
	private boolean mVisible = true;
	private int mLayoutDirection;
	protected int mSrcDensityOverride = 0;
	private boolean mSetBlendModeInvoked = false;
	private boolean mSetTintModeInvoked = false;

	// the gfx_drawable the toolkits show for this drawable, 0 for none; this object holds one reference
	public long paintable;

	public Drawable() {
		paintable = native_constructor();
	}

	public Drawable(long paintable) {
		this.paintable = paintable;
	}

	protected void setPaintable(long paintable) {
		if (paintable != 0)
			native_ref(paintable);
		adoptPaintable(paintable);
	}

	// takes over the caller's reference
	protected void adoptPaintable(long paintable) {
		long old = this.paintable;
		this.paintable = paintable;
		if (old != 0)
			native_unref(old);
	}

	public void draw(Canvas canvas) {
		if (paintable == 0)
			return;
		Rect bounds = getBounds();
		canvas.save();
		canvas.translate(bounds.left, bounds.top);
		canvas.atlDrawDrawable(this, bounds.width(), bounds.height());
		canvas.restore();
	}

	public void setBounds(int left, int top, int right, int bottom) {
		Rect oldBounds = mBounds;
		if (oldBounds == ZERO_BOUNDS_RECT) {
			oldBounds = mBounds = new Rect();
		}
		if (oldBounds.left != left || oldBounds.top != top || oldBounds.right != right || oldBounds.bottom != bottom) {
			if (!oldBounds.isEmpty()) {
				invalidateSelf();
			}
			mBounds.set(left, top, right, bottom);
			onBoundsChange(mBounds);
		}
	}

	public void setBounds(Rect bounds) {
		setBounds(bounds.left, bounds.top, bounds.right, bounds.bottom);
	}

	public final void copyBounds(Rect bounds) {
		bounds.set(mBounds);
	}

	public final Rect copyBounds() {
		return new Rect(mBounds);
	}

	public final Rect getBounds() {
		if (mBounds == ZERO_BOUNDS_RECT) {
			mBounds = new Rect();
		}
		return mBounds;
	}

	public Rect getDirtyBounds() {
		return getBounds();
	}

	public void setChangingConfigurations(int configs) {
		mChangingConfigurations = configs;
	}

	public int getChangingConfigurations() {
		return mChangingConfigurations;
	}

	@Deprecated
	public void setDither(boolean dither) {}

	public void setFilterBitmap(boolean filter) {}

	public boolean isFilterBitmap() {
		return false;
	}

	public interface Callback {
		void invalidateDrawable(Drawable who);

		void scheduleDrawable(Drawable who, Runnable what, long when);

		void unscheduleDrawable(Drawable who, Runnable what);
	}

	public final void setCallback(Callback cb) {
		mCallback = cb != null ? new WeakReference<>(cb) : null;
	}

	public Callback getCallback() {
		return mCallback != null ? mCallback.get() : null;
	}

	public void invalidateSelf() {
		final Callback callback = getCallback();
		if (callback != null) {
			callback.invalidateDrawable(this);
		}
		if (paintable != 0)
			native_invalidate(paintable);
	}

	public void scheduleSelf(Runnable what, long when) {
		final Callback callback = getCallback();
		if (callback != null) {
			callback.scheduleDrawable(this, what, when);
		}
	}

	public void unscheduleSelf(Runnable what) {
		final Callback callback = getCallback();
		if (callback != null) {
			callback.unscheduleDrawable(this, what);
		}
	}

	public int getLayoutDirection() {
		return mLayoutDirection;
	}

	public final boolean setLayoutDirection(int layoutDirection) {
		if (mLayoutDirection != layoutDirection) {
			mLayoutDirection = layoutDirection;
			return onLayoutDirectionChanged(layoutDirection);
		}
		return false;
	}

	public boolean onLayoutDirectionChanged(int layoutDirection) {
		return false;
	}

	public void setAlpha(int alpha) {}

	public int getAlpha() {
		return 0xFF;
	}

	public void setXfermode(Xfermode mode) {}

	public void setColorFilter(ColorFilter colorFilter) {}

	@Deprecated
	public void setColorFilter(int color, PorterDuff.Mode mode) {
		if (getColorFilter() instanceof PorterDuffColorFilter) {
			PorterDuffColorFilter existing = (PorterDuffColorFilter)getColorFilter();
			if (existing.getColor() == color && existing.getMode() == mode) {
				return;
			}
		}
		setColorFilter(new PorterDuffColorFilter(color, mode));
	}

	public void setTint(int tintColor) {
		setTintList(ColorStateList.valueOf(tintColor));
	}

	public void setTintList(ColorStateList tint) {}

	public void setTintMode(PorterDuff.Mode tintMode) {
		if (!mSetTintModeInvoked) {
			mSetTintModeInvoked = true;
			BlendMode mode = tintMode != null ? BlendMode.fromValue(tintMode.nativeInt) : null;
			setTintBlendMode(mode != null ? mode : Drawable.DEFAULT_BLEND_MODE);
			mSetTintModeInvoked = false;
		}
	}

	public void setTintBlendMode(BlendMode blendMode) {
		if (!mSetBlendModeInvoked) {
			mSetBlendModeInvoked = true;
			PorterDuff.Mode mode = BlendMode.blendModeToPorterDuffMode(blendMode);
			setTintMode(mode != null ? mode : Drawable.DEFAULT_TINT_MODE);
			mSetBlendModeInvoked = false;
		}
	}

	public ColorFilter getColorFilter() {
		return null;
	}

	public void clearColorFilter() {
		setColorFilter(null);
	}

	public void setHotspot(float x, float y) {}

	public void setHotspotBounds(int left, int top, int right, int bottom) {}

	public void getHotspotBounds(Rect outRect) {
		outRect.set(getBounds());
	}

	public boolean isProjected() {
		return false;
	}

	public boolean isStateful() {
		return false;
	}

	public boolean hasFocusStateSpecified() {
		return false;
	}

	public boolean setState(final int[] stateSet) {
		if (!Arrays.equals(mStateSet, stateSet)) {
			mStateSet = stateSet;
			return onStateChange(stateSet);
		}
		return false;
	}

	public int[] getState() {
		return mStateSet;
	}

	public void jumpToCurrentState() {}

	public Drawable getCurrent() {
		return this;
	}

	public final boolean setLevel(int level) {
		if (mLevel != level) {
			mLevel = level;
			return onLevelChange(level);
		}
		return false;
	}

	public final int getLevel() {
		return mLevel;
	}

	public boolean setVisible(boolean visible, boolean restart) {
		boolean changed = mVisible != visible;
		if (changed) {
			mVisible = visible;
			invalidateSelf();
		}
		return changed;
	}

	public final boolean isVisible() {
		return mVisible;
	}

	public void setAutoMirrored(boolean mirrored) {}

	public boolean isAutoMirrored() {
		return false;
	}

	public void applyTheme(Theme t) {}

	public boolean canApplyTheme() {
		return false;
	}

	@Deprecated
	public int getOpacity() {
		return PixelFormat.TRANSLUCENT;
	}

	public static int resolveOpacity(int op1, int op2) {
		if (op1 == op2) {
			return op1;
		}
		if (op1 == PixelFormat.UNKNOWN || op2 == PixelFormat.UNKNOWN) {
			return PixelFormat.UNKNOWN;
		}
		if (op1 == PixelFormat.TRANSLUCENT || op2 == PixelFormat.TRANSLUCENT) {
			return PixelFormat.TRANSLUCENT;
		}
		if (op1 == PixelFormat.TRANSPARENT || op2 == PixelFormat.TRANSPARENT) {
			return PixelFormat.TRANSPARENT;
		}
		return PixelFormat.OPAQUE;
	}

	public Region getTransparentRegion() {
		return null;
	}

	protected boolean onStateChange(int[] state) {
		return false;
	}

	protected boolean onLevelChange(int level) {
		return false;
	}

	protected void onBoundsChange(Rect bounds) {}

	public int getIntrinsicWidth() {
		return -1;
	}

	public int getIntrinsicHeight() {
		return -1;
	}

	public int getMinimumWidth() {
		final int intrinsicWidth = getIntrinsicWidth();
		return intrinsicWidth > 0 ? intrinsicWidth : 0;
	}

	public int getMinimumHeight() {
		final int intrinsicHeight = getIntrinsicHeight();
		return intrinsicHeight > 0 ? intrinsicHeight : 0;
	}

	public boolean getPadding(Rect padding) {
		padding.set(0, 0, 0, 0);
		return false;
	}

	public Insets getOpticalInsets() {
		return Insets.NONE;
	}

	public void getOutline(Outline outline) {
		outline.setRect(getBounds());
		outline.setAlpha(0);
	}

	public Drawable mutate() {
		return this;
	}

	public void clearMutated() {}

	public static Drawable createFromStream(InputStream is, String srcName) {
		return createFromResourceStream(null, null, is, srcName);
	}

	public static Drawable createFromResourceStream(Resources res, TypedValue value, InputStream is, String srcName) {
		return createFromResourceStream(res, value, is, srcName, null);
	}

	// opts: a BitmapFactory.Options, or null
	public static Drawable createFromResourceStream(Resources res, TypedValue value, InputStream is, String srcName, Object opts) {
		if (is == null) {
			return null;
		}
		BitmapFactory.Options options = opts instanceof BitmapFactory.Options ? (BitmapFactory.Options)opts : new BitmapFactory.Options();
		Rect pad = new Rect();
		options.inScreenDensity = Drawable.resolveDensity(res, 0);
		Bitmap bm = BitmapFactory.decodeResourceStream(res, value, is, pad, options);
		if (bm == null) {
			return null;
		}
		byte[] np = bm.getNinePatchChunk();
		if (np != null && NinePatch.isNinePatchChunk(np)) {
			return new NinePatchDrawable(res, bm, np, pad, srcName);
		}
		return new BitmapDrawable(res, bm);
	}

	public static Drawable createFromXml(Resources r, XmlResourceParser parser) throws XmlPullParserException, IOException {
		return createFromXml(r, parser, null);
	}

	public static Drawable createFromXml(Resources r, XmlResourceParser parser, Theme theme) throws XmlPullParserException, IOException {
		return createFromXmlForDensity(r, parser, 0, theme);
	}

	public static Drawable createFromXmlForDensity(Resources r, XmlPullParser parser, int density, Theme theme) throws XmlPullParserException, IOException {
		AttributeSet attrs = Xml.asAttributeSet(parser);
		int type;
		do {
			type = parser.next();
		} while (type != XmlPullParser.START_TAG && type != XmlPullParser.END_DOCUMENT);
		if (type != XmlPullParser.START_TAG) {
			throw new XmlPullParserException("No start tag found");
		}
		Drawable drawable = createFromXmlInnerForDensity(r, parser, attrs, density, theme);
		if (drawable == null) {
			throw new RuntimeException("Unknown initial tag: " + parser.getName());
		}
		return drawable;
	}

	public static Drawable createFromXmlInner(Resources r, XmlPullParser parser, AttributeSet attrs) throws XmlPullParserException, IOException {
		return createFromXmlInner(r, parser, attrs, null);
	}

	public static Drawable createFromXmlInner(Resources r, XmlPullParser parser, AttributeSet attrs, Theme theme) throws XmlPullParserException, IOException {
		return createFromXmlInnerForDensity(r, parser, attrs, 0, theme);
	}

	static Drawable createFromXmlInnerForDensity(Resources r, XmlPullParser parser, AttributeSet attrs, int density, Theme theme) throws XmlPullParserException, IOException {
		String name = parser.getName();
		if ("drawable".equals(name)) {
			name = attrs.getAttributeValue(null, "class");
			if (name == null) {
				throw new InflateException("<drawable> tag must specify class attribute");
			}
		}
		Drawable drawable = inflateFromTag(name);
		if (drawable == null) {
			drawable = inflateFromClass(name);
		}
		drawable.setSrcDensityOverride(density);
		drawable.inflate(r, parser, attrs, theme);
		return drawable;
	}

	private static Drawable inflateFromTag(String name) {
		switch (name) {
			case "selector":
				return new StateListDrawable();
			case "animated-selector":
				return new AnimatedStateListDrawable();
			case "level-list":
				return new LevelListDrawable();
			case "layer-list":
				return new LayerDrawable();
			case "transition":
				return new TransitionDrawable();
			case "ripple":
				return new RippleDrawable();
			case "adaptive-icon":
				return new AdaptiveIconDrawable();
			case "color":
				return new ColorDrawable();
			case "shape":
				return new GradientDrawable();
			case "vector":
				return new VectorDrawable();
			case "animated-vector":
				return new AnimatedVectorDrawable();
			case "scale":
				return new ScaleDrawable();
			case "clip":
				return new ClipDrawable();
			case "rotate":
				return new RotateDrawable();
			case "animated-rotate":
				return new AnimatedRotateDrawable();
			case "animation-list":
				return new AnimationDrawable();
			case "inset":
				return new InsetDrawable();
			case "bitmap":
				return new BitmapDrawable();
			case "nine-patch":
				return new NinePatchDrawable();
			default:
				return null;
		}
	}

	private static Drawable inflateFromClass(String className) {
		try {
			ClassLoader loader = Thread.currentThread().getContextClassLoader();
			Class<? extends Drawable> clazz = Class.forName(className, true, loader != null ? loader : Drawable.class.getClassLoader()).asSubclass(Drawable.class);
			return clazz.newInstance();
		} catch (ClassCastException e) {
			final InflateException ie = new InflateException("Class is not a Drawable " + className);
			ie.initCause(e);
			throw ie;
		} catch (ClassNotFoundException e) {
			final InflateException ie = new InflateException("Class not found " + className);
			ie.initCause(e);
			throw ie;
		} catch (Exception e) {
			final InflateException ie = new InflateException("Error inflating class " + className);
			ie.initCause(e);
			throw ie;
		}
	}

	public static Drawable createFromPath(String pathName) {
		if (pathName == null) {
			return null;
		}
		try (FileInputStream stream = new FileInputStream(pathName)) {
			return createFromResourceStream(null, null, stream, pathName, null);
		} catch (IOException e) {
			Log.e("Drawable", "Unable to decode " + pathName + ": " + e);
		}
		return null;
	}

	public void inflate(Resources r, XmlPullParser parser, AttributeSet attrs) throws XmlPullParserException, IOException {
		inflate(r, parser, attrs, null);
	}

	public void inflate(Resources r, XmlPullParser parser, AttributeSet attrs, Theme theme) throws XmlPullParserException, IOException {
		final TypedArray a = obtainAttributes(r, theme, attrs, R.styleable.Drawable);
		mVisible = a.getBoolean(R.styleable.Drawable_visible, mVisible);
		a.recycle();
	}

	void inflateWithAttributes(Resources r, XmlPullParser parser, TypedArray attrs, int visibleAttr) throws XmlPullParserException, IOException {
		mVisible = attrs.getBoolean(visibleAttr, mVisible);
	}

	final void setSrcDensityOverride(int density) {
		mSrcDensityOverride = density;
	}

	public static abstract class ConstantState {
		public abstract Drawable newDrawable();

		public Drawable newDrawable(Resources res) {
			return newDrawable();
		}

		public Drawable newDrawable(Resources res, Theme theme) {
			return newDrawable(res);
		}

		public abstract int getChangingConfigurations();

		public boolean canApplyTheme() {
			return false;
		}
	}

	public ConstantState getConstantState() {
		return null;
	}

	PorterDuffColorFilter updateTintFilter(PorterDuffColorFilter tintFilter, ColorStateList tint, PorterDuff.Mode tintMode) {
		if (tint == null || tintMode == null) {
			return null;
		}
		final int color = tint.getColorForState(getState(), Color.TRANSPARENT);
		if (tintFilter == null || tintFilter.getColor() != color || tintFilter.getMode() != tintMode) {
			return new PorterDuffColorFilter(color, tintMode);
		}
		return tintFilter;
	}

	BlendModeColorFilter updateBlendModeFilter(BlendModeColorFilter blendFilter, ColorStateList tint, BlendMode blendMode) {
		if (tint == null || blendMode == null) {
			return null;
		}
		final int color = tint.getColorForState(getState(), Color.TRANSPARENT);
		if (blendFilter == null || blendFilter.getColor() != color || blendFilter.getMode() != blendMode) {
			return new BlendModeColorFilter(color, blendMode);
		}
		return blendFilter;
	}

	protected static TypedArray obtainAttributes(Resources res, Theme theme, AttributeSet set, int[] attrs) {
		if (theme == null) {
			return res.obtainAttributes(set, attrs);
		}
		return theme.obtainStyledAttributes(set, attrs, 0, 0);
	}

	static float scaleFromDensity(float pixels, int sourceDensity, int targetDensity) {
		return pixels * targetDensity / sourceDensity;
	}

	static int scaleFromDensity(int pixels, int sourceDensity, int targetDensity, boolean isSize) {
		if (pixels == 0 || sourceDensity == targetDensity) {
			return pixels;
		}
		final float result = pixels * targetDensity / (float)sourceDensity;
		if (!isSize) {
			return (int)result;
		}
		final int rounded = Math.round(result);
		if (rounded != 0) {
			return rounded;
		} else if (pixels > 0) {
			return 1;
		} else {
			return -1;
		}
	}

	// the density r's display has, else parentDensity; 0 counts as the default
	static int resolveDensity(Resources r, int parentDensity) {
		final int densityDpi = r == null ? parentDensity : r.getDisplayMetrics().densityDpi;
		return densityDpi == 0 ? DisplayMetrics.DENSITY_DEFAULT : densityDpi;
	}

	static void rethrowAsRuntimeException(Exception cause) throws RuntimeException {
		final RuntimeException e = new RuntimeException(cause);
		e.setStackTrace(new StackTraceElement[0]);
		throw e;
	}

	public static PorterDuff.Mode parseTintMode(int value, Mode defaultMode) {
		switch (value) {
			case 3: return Mode.SRC_OVER;
			case 5: return Mode.SRC_IN;
			case 9: return Mode.SRC_ATOP;
			case 14: return Mode.MULTIPLY;
			case 15: return Mode.SCREEN;
			case 16: return Mode.ADD;
			default: return defaultMode;
		}
	}

	public static BlendMode parseBlendMode(int value, BlendMode defaultMode) {
		switch (value) {
			case 3: return BlendMode.SRC_OVER;
			case 5: return BlendMode.SRC_IN;
			case 9: return BlendMode.SRC_ATOP;
			case 14: return BlendMode.MODULATE;
			case 15: return BlendMode.SCREEN;
			case 16: return BlendMode.PLUS;
			default: return defaultMode;
		}
	}

	@Override
	protected void finalize() {
		if (paintable != 0)
			native_unref(paintable);
		paintable = 0;
	}

	static native void native_setColorFilter(long paintable, int mode, int color, float[] matrix);
	static native void native_setFilterBitmap(long paintable, boolean filter);
	protected native long native_constructor();
	protected native void native_invalidate(long paintable);
	protected native void native_ref(long paintable);
	protected native void native_unref(long paintable);
}

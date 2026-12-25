/* Portions Copyright (C) 2006 The Android Open Source Project, from graphics/java/android/graphics/drawable/BitmapDrawable.java
 * at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.graphics.drawable;

import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.content.res.Resources.Theme;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.util.LayoutDirection;
import android.util.Log;
import android.view.Gravity;
import com.android.internal.R;
import java.io.IOException;
import java.io.InputStream;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

/* Two ways to show it: draw(Canvas) draws through the paint as AOSP's does, and the toolkit shows
 * the gfx slot's bitmap drawable for a live bitmap, which gets the filter flag, colour filter and
 * tint but not alpha, gravity or tiling (general-todo ATL-298). The size is the bitmap's pixel
 * size: there is no density scaling (ATL-298). */
public class BitmapDrawable extends Drawable {
	private static final String TAG = "BitmapDrawable";

	private static final int DEFAULT_PAINT_FLAGS = Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG;

	// R.styleable.BitmapDrawable_tileMode values
	private static final int TILE_MODE_UNDEFINED = -2;
	private static final int TILE_MODE_DISABLED = -1;
	private static final int TILE_MODE_CLAMP = 0;
	private static final int TILE_MODE_REPEAT = 1;
	private static final int TILE_MODE_MIRROR = 2;

	private final Rect dstRect = new Rect();
	private final Rect drawRect = new Rect();
	private BitmapState bitmapState;
	private PorterDuffColorFilter tintFilter;
	private int targetDensity = DisplayMetrics.DENSITY_DEFAULT;
	private boolean dstRectDirty = true;
	private boolean mutated;
	private int bitmapWidth;
	private int bitmapHeight;
	private Matrix mirrorMatrix;

	// The bitmap whose gfx drawable this one adopted, null while it shows the base's paintable.
	private Bitmap shownBitmap;
	private final PaintableFilter paintableFilter = new PaintableFilter();

	@Deprecated
	public BitmapDrawable() {
		init(new BitmapState((Bitmap)null), null);
	}

	@Deprecated
	public BitmapDrawable(Resources res) {
		init(new BitmapState((Bitmap)null), res);
	}

	@Deprecated
	public BitmapDrawable(Bitmap bitmap) {
		init(new BitmapState(bitmap), null);
	}

	public BitmapDrawable(Resources res, Bitmap bitmap) {
		init(new BitmapState(bitmap), res);
	}

	@Deprecated
	public BitmapDrawable(String filepath) {
		this(null, filepath);
	}

	/* A file that doesn't decode leaves no bitmap, as BitmapFactory.decodeFile does. */
	public BitmapDrawable(Resources res, String filepath) {
		Bitmap bitmap = BitmapFactory.decodeFile(filepath);
		init(new BitmapState(bitmap), res);
		if (bitmap == null)
			Log.w(TAG, "BitmapDrawable cannot decode " + filepath);
	}

	@Deprecated
	public BitmapDrawable(InputStream is) {
		this(null, is);
	}

	public BitmapDrawable(Resources res, InputStream is) {
		Bitmap bitmap = BitmapFactory.decodeStream(is);
		init(new BitmapState(bitmap), res);
		if (bitmap == null)
			Log.w(TAG, "BitmapDrawable cannot decode " + is);
	}

	public final Paint getPaint() {
		return bitmapState.paint;
	}

	public final Bitmap getBitmap() {
		return bitmapState.bitmap;
	}

	private void computeBitmapSize() {
		final Bitmap bitmap = bitmapState.bitmap;
		if (bitmap != null) {
			bitmapWidth = bitmap.getWidth();
			bitmapHeight = bitmap.getHeight();
		} else {
			bitmapWidth = bitmapHeight = -1;
		}
	}

	public void setBitmap(Bitmap bitmap) {
		if (bitmapState.bitmap != bitmap) {
			bitmapState.bitmap = bitmap;
			computeBitmapSize();
			showBitmap();
			invalidateSelf();
		}
	}

	/* A null or recycled bitmap gets the base's kind of paintable, which draws through
	 * draw(Canvas). */
	private void showBitmap() {
		final Bitmap bitmap = bitmapState.bitmap;
		if (bitmap == null || bitmap.isRecycled()) {
			if (shownBitmap != null) {
				adoptPaintable(native_constructor());
				shownBitmap = null;
			}
			return;
		}
		if (bitmap == shownBitmap)
			return;
		adoptPaintable(native_paintable(bitmap.getNativeInstance()));
		shownBitmap = bitmap;
		pushFilterBitmap();
		pushColorFilter();
	}

	private void pushFilterBitmap() {
		if (shownBitmap != null)
			Drawable.native_setFilterBitmap(paintable, bitmapState.paint.isFilterBitmap());
	}

	private void pushColorFilter() {
		if (shownBitmap == null)
			return;
		paintableFilter.colorFilter = bitmapState.paint.getColorFilter();
		paintableFilter.tint = bitmapState.tint;
		paintableFilter.tintMode = bitmapState.tintMode;
		paintableFilter.apply(this);
	}

	public void setTargetDensity(DisplayMetrics metrics) {
		setTargetDensity(metrics.densityDpi);
	}

	public void setTargetDensity(int density) {
		if (targetDensity != density) {
			targetDensity = density == 0 ? DisplayMetrics.DENSITY_DEFAULT : density;
			invalidateSelf();
		}
	}

	public int getGravity() {
		return bitmapState.gravity;
	}

	public void setGravity(int gravity) {
		if (bitmapState.gravity != gravity) {
			bitmapState.gravity = gravity;
			dstRectDirty = true;
			invalidateSelf();
		}
	}

	public void setAntiAlias(boolean aa) {
		bitmapState.paint.setAntiAlias(aa);
		invalidateSelf();
	}

	public boolean hasAntiAlias() {
		return bitmapState.paint.isAntiAlias();
	}

	@Override
	public void setFilterBitmap(boolean filter) {
		bitmapState.paint.setFilterBitmap(filter);
		pushFilterBitmap();
		invalidateSelf();
	}

	@Override
	public boolean isFilterBitmap() {
		return bitmapState.paint.isFilterBitmap();
	}

	@Override
	public void setDither(boolean dither) {
		bitmapState.paint.setDither(dither);
		invalidateSelf();
	}

	public Shader.TileMode getTileModeX() {
		return bitmapState.tileModeX;
	}

	public Shader.TileMode getTileModeY() {
		return bitmapState.tileModeY;
	}

	public void setTileModeX(Shader.TileMode mode) {
		setTileModeXY(mode, bitmapState.tileModeY);
	}

	public final void setTileModeY(Shader.TileMode mode) {
		setTileModeXY(bitmapState.tileModeX, mode);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void setTileModeXY(Shader.TileMode xmode, Shader.TileMode ymode) {
		final BitmapState state = bitmapState;
		if (state.tileModeX != xmode || state.tileModeY != ymode) {
			state.tileModeX = xmode;
			state.tileModeY = ymode;
			state.rebuildShader = true;
			dstRectDirty = true;
			invalidateSelf();
		}
	}

	@Override
	public void setAutoMirrored(boolean mirrored) {
		if (bitmapState.autoMirrored != mirrored) {
			bitmapState.autoMirrored = mirrored;
			invalidateSelf();
		}
	}

	public final boolean isAutoMirrored() {
		return bitmapState.autoMirrored;
	}

	@Override
	public int getChangingConfigurations() {
		return super.getChangingConfigurations() | bitmapState.getChangingConfigurations();
	}

	private boolean needMirroring() {
		return isAutoMirrored() && getLayoutDirection() == LayoutDirection.RTL;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	@Override
	protected void onBoundsChange(Rect bounds) {
		dstRectDirty = true;
		final Bitmap bitmap = bitmapState.bitmap;
		final Shader shader = bitmapState.paint.getShader();
		if (bitmap != null && shader != null) {
			updateShaderMatrix(bitmap, bitmapState.paint, shader, needMirroring());
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	@Override
	public void draw(Canvas canvas) {
		final Bitmap bitmap = bitmapState.bitmap;
		if (bitmap == null) {
			return;
		}

		// getPaint() hands the paint out, so its flag may have changed since the last push.
		pushFilterBitmap();

		final BitmapState state = bitmapState;
		final Paint paint = state.paint;
		if (state.rebuildShader) {
			final Shader.TileMode tmx = state.tileModeX;
			final Shader.TileMode tmy = state.tileModeY;
			if (tmx == null && tmy == null) {
				paint.setShader(null);
			} else {
				paint.setShader(new BitmapShader(bitmap,
				                                 tmx == null ? Shader.TileMode.CLAMP : tmx,
				                                 tmy == null ? Shader.TileMode.CLAMP : tmy));
			}

			state.rebuildShader = false;
		}

		final int restoreAlpha;
		if (state.baseAlpha != 1.0f) {
			final Paint p = getPaint();
			restoreAlpha = p.getAlpha();
			p.setAlpha((int)(restoreAlpha * state.baseAlpha + 0.5f));
		} else {
			restoreAlpha = -1;
		}

		final boolean clearColorFilter;
		if (tintFilter != null && paint.getColorFilter() == null) {
			paint.setColorFilter(tintFilter);
			clearColorFilter = true;
		} else {
			clearColorFilter = false;
		}

		updateDstRectIfDirty();
		final Shader shader = paint.getShader();
		final boolean needMirroring = needMirroring();
		if (shader == null) {
			// At the origin under a translation: the shape the draw golden
			// (tests/interpreter/goldens/draw.displaylist) records.
			canvas.save();
			canvas.translate(dstRect.left, dstRect.top);
			if (needMirroring) {
				canvas.translate(dstRect.right - dstRect.left, 0);
				canvas.scale(-1.0f, 1.0f);
			}
			drawRect.set(0, 0, dstRect.width(), dstRect.height());
			canvas.drawBitmap(bitmap, null, drawRect, paint);
			canvas.restore();
		} else {
			updateShaderMatrix(bitmap, paint, shader, needMirroring);
			canvas.drawRect(dstRect, paint);
		}

		if (clearColorFilter) {
			paint.setColorFilter(null);
		}

		if (restoreAlpha >= 0) {
			paint.setAlpha(restoreAlpha);
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project; no density scaling here (ATL-298) */
	private void updateShaderMatrix(Bitmap bitmap, Paint paint, Shader shader, boolean needMirroring) {
		if (needMirroring) {
			final Matrix matrix = getOrCreateMirrorMatrix();
			matrix.reset();
			final int dx = dstRect.right - dstRect.left;
			matrix.setTranslate(dx, 0);
			matrix.setScale(-1, 1);
			shader.setLocalMatrix(matrix);
		} else {
			mirrorMatrix = null;
			shader.setLocalMatrix(Matrix.IDENTITY_MATRIX);
		}

		paint.setShader(shader);
	}

	private Matrix getOrCreateMirrorMatrix() {
		if (mirrorMatrix == null) {
			mirrorMatrix = new Matrix();
		}
		return mirrorMatrix;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private void updateDstRectIfDirty() {
		if (dstRectDirty) {
			if (bitmapState.tileModeX == null && bitmapState.tileModeY == null) {
				final Rect bounds = getBounds();
				final int layoutDirection = getLayoutDirection();
				Gravity.apply(bitmapState.gravity, bitmapWidth, bitmapHeight,
				              bounds, dstRect, layoutDirection);
			} else {
				copyBounds(dstRect);
			}
		}
		dstRectDirty = false;
	}

	@Override
	public void setAlpha(int alpha) {
		final int oldAlpha = bitmapState.paint.getAlpha();
		if (alpha != oldAlpha) {
			bitmapState.paint.setAlpha(alpha);
			invalidateSelf();
		}
	}

	@Override
	public int getAlpha() {
		return bitmapState.paint.getAlpha();
	}

	@Override
	public void setColorFilter(ColorFilter colorFilter) {
		bitmapState.paint.setColorFilter(colorFilter);
		pushColorFilter();
		invalidateSelf();
	}

	@Override
	public ColorFilter getColorFilter() {
		return bitmapState.paint.getColorFilter();
	}

	@Override
	public void setTintList(ColorStateList tint) {
		final BitmapState state = bitmapState;
		if (state.tint != tint) {
			state.tint = tint;
			tintFilter = updateTintFilter(tintFilter, tint, state.tintMode);
			pushColorFilter();
			invalidateSelf();
		}
	}

	@Override
	public void setTintMode(PorterDuff.Mode tintMode) {
		final BitmapState state = bitmapState;
		if (state.tintMode != tintMode) {
			state.tintMode = tintMode;
			tintFilter = updateTintFilter(tintFilter, state.tint, tintMode);
			pushColorFilter();
			invalidateSelf();
		}
	}

	public ColorStateList getTint() {
		return bitmapState.tint;
	}

	public PorterDuff.Mode getTintMode() {
		return bitmapState.tintMode;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	@Override
	public Drawable mutate() {
		if (!mutated && super.mutate() == this) {
			bitmapState = new BitmapState(bitmapState);
			mutated = true;
		}
		return this;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	@Override
	protected boolean onStateChange(int[] stateSet) {
		final BitmapState state = bitmapState;
		if (state.tint != null && state.tintMode != null) {
			tintFilter = updateTintFilter(tintFilter, state.tint, state.tintMode);
			pushColorFilter();
			return true;
		}
		return false;
	}

	@Override
	public boolean isStateful() {
		return (bitmapState.tint != null && bitmapState.tint.isStateful()) || super.isStateful();
	}

	public void inflate(Resources r, XmlPullParser parser, AttributeSet attrs, Theme theme)
	    throws XmlPullParserException, IOException {
		final TypedArray a = obtainAttributes(r, theme, attrs, R.styleable.BitmapDrawable);
		updateStateFromTypedArray(a, parser);
		a.recycle();

		updateLocalState(r);
	}

	/* Copyright (C) 2006 The Android Open Source Project; the src bitmap is the one Resources
	 * decodes for that drawable, so every load of a resource shares one bitmap. */
	private void updateStateFromTypedArray(TypedArray a, XmlPullParser parser) throws XmlPullParserException {
		final BitmapState state = bitmapState;

		state.changingConfigurations |= a.getChangingConfigurations();

		if (a.getResourceId(R.styleable.BitmapDrawable_src, 0) != 0) {
			final Drawable src = a.getDrawable(R.styleable.BitmapDrawable_src);
			if (src instanceof BitmapDrawable)
				state.bitmap = ((BitmapDrawable)src).getBitmap();
		}
		if (state.bitmap == null) {
			throw new XmlPullParserException(parser.getPositionDescription() +
			                                 ": <bitmap> requires a valid 'src' attribute");
		}

		state.autoMirrored = a.getBoolean(
		    R.styleable.BitmapDrawable_autoMirrored, state.autoMirrored);
		state.baseAlpha = a.getFloat(R.styleable.BitmapDrawable_alpha, state.baseAlpha);

		final int tintMode = a.getInt(R.styleable.BitmapDrawable_tintMode, -1);
		if (tintMode != -1) {
			state.tintMode = Drawable.parseTintMode(tintMode, PorterDuff.Mode.SRC_IN);
		}

		final ColorStateList tint = a.getColorStateList(R.styleable.BitmapDrawable_tint);
		if (tint != null) {
			state.tint = tint;
		}

		final Paint paint = bitmapState.paint;
		paint.setAntiAlias(a.getBoolean(
		    R.styleable.BitmapDrawable_antialias, paint.isAntiAlias()));
		paint.setFilterBitmap(a.getBoolean(
		    R.styleable.BitmapDrawable_filter, paint.isFilterBitmap()));
		paint.setDither(a.getBoolean(R.styleable.BitmapDrawable_dither, paint.isDither()));

		setGravity(a.getInt(R.styleable.BitmapDrawable_gravity, state.gravity));

		final int tileMode = a.getInt(R.styleable.BitmapDrawable_tileMode, TILE_MODE_UNDEFINED);
		if (tileMode != TILE_MODE_UNDEFINED) {
			final Shader.TileMode mode = parseTileMode(tileMode);
			setTileModeXY(mode, mode);
		}

		final int tileModeX = a.getInt(R.styleable.BitmapDrawable_tileModeX, TILE_MODE_UNDEFINED);
		if (tileModeX != TILE_MODE_UNDEFINED) {
			setTileModeX(parseTileMode(tileModeX));
		}

		final int tileModeY = a.getInt(R.styleable.BitmapDrawable_tileModeY, TILE_MODE_UNDEFINED);
		if (tileModeY != TILE_MODE_UNDEFINED) {
			setTileModeY(parseTileMode(tileModeY));
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private static Shader.TileMode parseTileMode(int tileMode) {
		switch (tileMode) {
			case TILE_MODE_CLAMP:
				return Shader.TileMode.CLAMP;
			case TILE_MODE_REPEAT:
				return Shader.TileMode.REPEAT;
			case TILE_MODE_MIRROR:
				return Shader.TileMode.MIRROR;
			default:
				return null;
		}
	}

	@Override
	public int getIntrinsicWidth() {
		return bitmapWidth;
	}

	@Override
	public int getIntrinsicHeight() {
		return bitmapHeight;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public int getOpacity() {
		if (bitmapState.gravity != Gravity.FILL) {
			return PixelFormat.TRANSLUCENT;
		}

		final Bitmap bitmap = bitmapState.bitmap;
		return (bitmap == null || bitmap.hasAlpha() || bitmapState.paint.getAlpha() < 255) ? PixelFormat.TRANSLUCENT : PixelFormat.OPAQUE;
	}

	@Override
	public final ConstantState getConstantState() {
		bitmapState.changingConfigurations |= getChangingConfigurations();
		return bitmapState;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	final static class BitmapState extends ConstantState {
		final Paint paint;

		Bitmap bitmap = null;
		ColorStateList tint = null;
		PorterDuff.Mode tintMode = DEFAULT_TINT_MODE;

		int gravity = Gravity.FILL;
		float baseAlpha = 1.0f;
		Shader.TileMode tileModeX = null;
		Shader.TileMode tileModeY = null;

		int targetDensity = DisplayMetrics.DENSITY_DEFAULT;

		boolean autoMirrored = false;

		int changingConfigurations;
		boolean rebuildShader;

		BitmapState(Bitmap bitmap) {
			this.bitmap = bitmap;
			paint = new Paint(DEFAULT_PAINT_FLAGS);
		}

		BitmapState(BitmapState bitmapState) {
			bitmap = bitmapState.bitmap;
			tint = bitmapState.tint;
			tintMode = bitmapState.tintMode;
			changingConfigurations = bitmapState.changingConfigurations;
			gravity = bitmapState.gravity;
			tileModeX = bitmapState.tileModeX;
			tileModeY = bitmapState.tileModeY;
			targetDensity = bitmapState.targetDensity;
			baseAlpha = bitmapState.baseAlpha;
			paint = new Paint(bitmapState.paint);
			rebuildShader = bitmapState.rebuildShader;
			autoMirrored = bitmapState.autoMirrored;
		}

		@Override
		public Drawable newDrawable() {
			return new BitmapDrawable(this, null);
		}

		@Override
		public Drawable newDrawable(Resources res) {
			return new BitmapDrawable(this, res);
		}

		@Override
		public int getChangingConfigurations() {
			return changingConfigurations | (tint != null ? tint.getChangingConfigurations() : 0);
		}
	}

	private BitmapDrawable(BitmapState state, Resources res) {
		init(state, res);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private void init(BitmapState state, Resources res) {
		bitmapState = state;
		updateLocalState(res);

		if (bitmapState != null && res != null) {
			bitmapState.targetDensity = targetDensity;
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private void updateLocalState(Resources res) {
		targetDensity = resolveDensity(res, bitmapState.targetDensity);
		tintFilter = updateTintFilter(tintFilter, bitmapState.tint, bitmapState.tintMode);
		computeBitmapSize();
		showBitmap();
	}

	private static native long native_paintable(long bitmap);
}

/* Portions Copyright (C) 2006 The Android Open Source Project, from graphics/java/android/graphics/Bitmap.java
 * at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md.
 * Portions Copyright 2010 Google Inc., from Skia's src/core/SkImageInfo.cpp at the same tag, BSD 3-Clause License
 * (licensing/LICENSE-SKIA.txt). */
package android.graphics;

import android.os.Parcelable;
import android.util.DisplayMetrics;
import android.util.Log;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.ref.AppStatic;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

/**
 * Pixels in a gfx slot bitmap (src/slots/gfx.h), which canvases draw into in place. libandroid
 * reads width, height, stride, config and bytes through jni_calls.list.
 */
public final class Bitmap implements Parcelable {
	private static final String TAG = "Bitmap";

	public static final int DENSITY_NONE = 0;

	private int width;
	private int height;
	private int stride;
	private Config config;
	private long native_bitmap; // 0 once recycled
	long bytes; // libandroid's: AndroidBitmap_lockPixels' buffer, 0 when unlocked

	boolean mutable;
	private boolean recycled;
	private int recycled_generation;
	private int allocation_byte_count;
	private boolean has_alpha = true;
	private boolean premultiplied = true;
	private boolean has_mipmap;
	private byte[] nine_patch_chunk;

	public int mDensity = getDefaultDensity();

	@AppStatic private static volatile int sDefaultDensity = -1;

	/** @hide */
	public static void setDefaultDensity(int density) {
		sDefaultDensity = density;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	static int getDefaultDensity() {
		int density = sDefaultDensity;
		return density >= 0 ? density : DisplayMetrics.DENSITY_DEVICE;
	}

	private Bitmap(long native_bitmap, Config config, boolean mutable) {
		if (native_bitmap == 0)
			throw new RuntimeException("internal error: native bitmap is 0");
		adopt(native_bitmap, config);
		this.mutable = mutable;
		has_alpha = config != Config.RGB_565;
	}

	/** BitmapFactory's: a decoded ARGB_8888 bitmap */
	Bitmap(long native_bitmap) {
		this(native_bitmap, Config.ARGB_8888, true);
	}

	private void adopt(long native_bitmap, Config config) {
		this.native_bitmap = native_bitmap;
		this.config = config;
		width = native_get_width(native_bitmap);
		height = native_get_height(native_bitmap);
		stride = width * config.bytes_per_pixel;
		allocation_byte_count = stride * height;
	}

	/** @hide the gfx bitmap, 0 once recycled */
	public long getNativeInstance() {
		return native_bitmap;
	}

	public int getDensity() {
		if (recycled)
			Log.w(TAG, "Called getDensity() on a recycle()'d bitmap! This is undefined behavior!");
		return mDensity;
	}

	public void setDensity(int density) {
		mDensity = density;
	}

	/* Copyright (C) 2006 The Android Open Source Project; the pixels start transparent, AOSP keeps
	 * the old bytes */
	public void reconfigure(int width, int height, Config config) {
		checkRecycled("Can't call reconfigure() on a recycled bitmap");
		if (width <= 0 || height <= 0)
			throw new IllegalArgumentException("width and height must be > 0");
		if (!isMutable())
			throw new IllegalStateException("only mutable bitmaps may be reconfigured");
		if ((long)width * height * config.bytes_per_pixel > allocation_byte_count)
			throw new IllegalArgumentException("Bitmap not large enough to support new configuration");
		int allocation = allocation_byte_count;
		long old = native_bitmap;
		adopt(native_new(width, height, config.nativeInt), config);
		native_recycle(old);
		allocation_byte_count = allocation;
		has_alpha = config != Config.RGB_565;
	}

	public void setWidth(int width) {
		reconfigure(width, getHeight(), getConfig());
	}

	public void setHeight(int height) {
		reconfigure(getWidth(), height, getConfig());
	}

	public void setConfig(Config config) {
		reconfigure(getWidth(), getHeight(), config);
	}

	/** @hide */
	public void setNinePatchChunk(byte[] chunk) {
		nine_patch_chunk = chunk;
	}

	public byte[] getNinePatchChunk() {
		return nine_patch_chunk;
	}

	public void recycle() {
		if (!recycled) {
			recycled_generation = native_get_generation_id(native_bitmap);
			native_recycle(native_bitmap);
			native_bitmap = 0;
			nine_patch_chunk = null;
			recycled = true;
		}
	}

	public final boolean isRecycled() {
		return recycled;
	}

	/** The id of the pixels' current state: another bitmap's, or a change, gives another id. */
	public int getGenerationId() {
		if (recycled) {
			Log.w(TAG, "Called getGenerationId() on a recycle()'d bitmap! This is undefined behavior!");
			return recycled_generation;
		}
		return native_get_generation_id(native_bitmap);
	}

	/** BitmapFactory's, for Options.inBitmap: takes other's pixels and state, other ends recycled. */
	void transferFrom(Bitmap other) {
		if (native_bitmap != 0)
			native_recycle(native_bitmap);
		native_bitmap = other.native_bitmap;
		config = other.config;
		width = other.width;
		height = other.height;
		stride = other.stride;
		allocation_byte_count = Math.max(allocation_byte_count, other.allocation_byte_count); // a reused one keeps its buffer on Android
		has_alpha = other.has_alpha;
		premultiplied = other.premultiplied;
		mutable = other.mutable;
		nine_patch_chunk = other.nine_patch_chunk;
		recycled = false;
		other.native_bitmap = 0;
		other.nine_patch_chunk = null;
		other.recycled = true;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private void checkRecycled(String errorMessage) {
		if (recycled) {
			throw new IllegalStateException(errorMessage);
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private void checkHardware(String errorMessage) {
		if (getConfig() == Config.HARDWARE) {
			throw new IllegalStateException(errorMessage);
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private static void checkXYSign(int x, int y) {
		if (x < 0) {
			throw new IllegalArgumentException("x must be >= 0");
		}
		if (y < 0) {
			throw new IllegalArgumentException("y must be >= 0");
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private static void checkWidthHeight(int width, int height) {
		if (width <= 0) {
			throw new IllegalArgumentException("width must be > 0");
		}
		if (height <= 0) {
			throw new IllegalArgumentException("height must be > 0");
		}
	}

	public enum Config {
		ALPHA_8(1, 8, 1),
		RGB_565(3, 4, 2),
		@Deprecated
		ARGB_4444(4, 7, 2),
		ARGB_8888(5, 1, 4),
		RGBA_F16(6, 9, 8),
		HARDWARE(7, 1, 4);

		/** AOSP's nativeInt: the gfx slot's enum gfx_bitmap_config */
		final int nativeInt;
		/** the NDK's ANDROID_BITMAP_FORMAT_*, read by libandroid */
		final int android_memory_format;
		final int bytes_per_pixel;

		Config(int nativeInt, int android_memory_format, int bytes_per_pixel) {
			this.nativeInt = nativeInt;
			this.android_memory_format = android_memory_format;
			this.bytes_per_pixel = bytes_per_pixel;
		}
	}

	private static int bufferShift(Buffer buffer) {
		if (buffer instanceof ByteBuffer)
			return 0;
		if (buffer instanceof ShortBuffer)
			return 1;
		if (buffer instanceof IntBuffer)
			return 2;
		throw new RuntimeException("unsupported Buffer subclass");
	}

	/* Copyright (C) 2006 The Android Open Source Project; also refused when recycled */
	public void copyPixelsToBuffer(Buffer dst) {
		checkRecycled("Can't copyPixelsToBuffer, bitmap was recycled");
		checkHardware("unable to copyPixelsToBuffer, "
		              + "pixel access is not supported on Config#HARDWARE bitmaps");
		int shift = bufferShift(dst);
		long bufferSize = (long)dst.remaining() << shift;
		long pixelSize = getByteCount();
		if (bufferSize < pixelSize) {
			throw new RuntimeException("Buffer not large enough for pixels");
		}
		native_copy_to_buffer(native_bitmap, dst, stride);
		dst.position(dst.position() + (int)(pixelSize >> shift));
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void copyPixelsFromBuffer(Buffer src) {
		checkRecycled("copyPixelsFromBuffer called on recycled bitmap");
		checkHardware("unable to copyPixelsFromBuffer, Config#HARDWARE bitmaps are immutable");
		int shift = bufferShift(src);
		long bufferBytes = (long)src.remaining() << shift;
		long bitmapBytes = getByteCount();
		if (bufferBytes < bitmapBytes) {
			throw new RuntimeException("Buffer not large enough for pixels");
		}
		native_copy_from_buffer(native_bitmap, src, stride);
		src.position(src.position() + (int)(bitmapBytes >> shift));
	}

	/* Copyright (C) 2006 The Android Open Source Project; RGB_565 copies opaque, as Skia's */
	public Bitmap copy(Config config, boolean isMutable) {
		checkRecycled("Can't copy a recycled bitmap");
		if (config == Config.HARDWARE && isMutable) {
			throw new IllegalArgumentException("Hardware bitmaps are always immutable");
		}
		Bitmap b = new Bitmap(native_copy(native_bitmap, config.nativeInt), config, isMutable);
		b.has_alpha = config != Config.RGB_565 && has_alpha;
		b.premultiplied = premultiplied;
		b.mDensity = mDensity;
		return b;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public static Bitmap createScaledBitmap(Bitmap src, int dstWidth, int dstHeight, boolean filter) {
		Matrix m = new Matrix();
		final int width = src.getWidth();
		final int height = src.getHeight();
		if (width != dstWidth || height != dstHeight) {
			final float sx = dstWidth / (float)width;
			final float sy = dstHeight / (float)height;
			m.setScale(sx, sy);
		}
		return Bitmap.createBitmap(src, 0, 0, width, height, m, filter);
	}

	public static Bitmap createBitmap(Bitmap src) {
		return createBitmap(src, 0, 0, src.getWidth(), src.getHeight());
	}

	public static Bitmap createBitmap(Bitmap source, int x, int y, int width, int height) {
		return createBitmap(source, x, y, width, height, null, false);
	}

	/* Copyright (C) 2006 The Android Open Source Project; a HARDWARE source draws through an
	 * ARGB_8888 copy */
	public static Bitmap createBitmap(Bitmap source, int x, int y, int width, int height, Matrix m, boolean filter) {
		checkXYSign(x, y);
		checkWidthHeight(width, height);
		if (x + width > source.getWidth()) {
			throw new IllegalArgumentException("x + width must be <= bitmap.width()");
		}
		if (y + height > source.getHeight()) {
			throw new IllegalArgumentException("y + height must be <= bitmap.height()");
		}
		if (source.isRecycled()) {
			throw new IllegalArgumentException("cannot use a recycled source in createBitmap");
		}

		if (!source.isMutable() && x == 0 && y == 0 && width == source.getWidth() &&
		    height == source.getHeight() && (m == null || m.isIdentity())) {
			return source;
		}

		boolean isHardware = source.getConfig() == Config.HARDWARE;
		if (isHardware) {
			source = source.copy(Config.ARGB_8888, false);
		}

		int neww = width;
		int newh = height;
		Bitmap bitmap;
		Paint paint;

		Rect srcR = new Rect(x, y, x + width, y + height);
		RectF dstR = new RectF(0, 0, width, height);
		RectF deviceR = new RectF();

		Config newConfig = Config.ARGB_8888;
		final Config config = source.getConfig();
		if (config != null) {
			switch (config) {
				case RGB_565:
					newConfig = Config.RGB_565;
					break;
				case ALPHA_8:
					newConfig = Config.ALPHA_8;
					break;
				case RGBA_F16:
					newConfig = Config.RGBA_F16;
					break;
				case ARGB_4444:
				case ARGB_8888:
				default:
					newConfig = Config.ARGB_8888;
					break;
			}
		}

		if (m == null || m.isIdentity()) {
			bitmap = createBitmap(neww, newh, newConfig, source.hasAlpha());
			paint = null;
		} else {
			final boolean transformed = !m.rectStaysRect();

			m.mapRect(deviceR, dstR);

			neww = Math.round(deviceR.width());
			newh = Math.round(deviceR.height());

			Config transformedConfig = newConfig;
			if (transformed) {
				if (transformedConfig != Config.ARGB_8888 && transformedConfig != Config.RGBA_F16) {
					transformedConfig = Config.ARGB_8888;
				}
			}

			bitmap = createBitmap(neww, newh, transformedConfig, transformed || source.hasAlpha());

			paint = new Paint();
			paint.setFilterBitmap(filter);
			if (transformed) {
				paint.setAntiAlias(true);
			}
		}

		bitmap.mDensity = source.mDensity;
		bitmap.setHasAlpha(source.hasAlpha());
		bitmap.setPremultiplied(source.premultiplied);

		Canvas canvas = new Canvas(bitmap);
		canvas.translate(-deviceR.left, -deviceR.top);
		if (m != null)
			canvas.concat(m);
		canvas.drawBitmap(source, srcR, dstR, paint);
		canvas.setBitmap(null);
		if (isHardware) {
			return bitmap.copy(Config.HARDWARE, false);
		}
		return bitmap;
	}

	public static Bitmap createBitmap(int width, int height, Config config) {
		return createBitmap(width, height, config, true);
	}

	public static Bitmap createBitmap(DisplayMetrics display, int width, int height, Config config) {
		return createBitmap(display, width, height, config, true);
	}

	public static Bitmap createBitmap(int width, int height, Config config, boolean hasAlpha) {
		return createBitmap(null, width, height, config, hasAlpha);
	}

	public static Bitmap createBitmap(int width, int height, Config config, boolean hasAlpha, ColorSpace colorSpace) {
		return createBitmap(null, width, height, config, hasAlpha, colorSpace);
	}

	public static Bitmap createBitmap(DisplayMetrics display, int width, int height, Config config, boolean hasAlpha) {
		return createBitmap(display, width, height, config, hasAlpha, ColorSpace.get(ColorSpace.Named.SRGB));
	}

	/* Copyright (C) 2006 The Android Open Source Project; ARGB_4444 is made as ARGB_8888, as
	 * Android 10's nativeCreate does */
	public static Bitmap createBitmap(DisplayMetrics display, int width, int height, Config config, boolean hasAlpha, ColorSpace colorSpace) {
		if (width <= 0 || height <= 0) {
			throw new IllegalArgumentException("width and height must be > 0");
		}
		if (config == Config.HARDWARE) {
			throw new IllegalArgumentException("can't create mutable bitmap with Config.HARDWARE");
		}
		if (colorSpace == null && config != Config.ALPHA_8) {
			throw new IllegalArgumentException("can't create bitmap without a color space");
		}
		if (config == Config.ARGB_4444)
			config = Config.ARGB_8888;
		Bitmap bm = new Bitmap(native_new(width, height, config.nativeInt), config, true);
		if (display != null) {
			bm.mDensity = display.densityDpi;
		}
		bm.setHasAlpha(hasAlpha);
		if ((config == Config.ARGB_8888 || config == Config.RGBA_F16) && !hasAlpha) {
			native_erase(bm.native_bitmap, 0xff000000);
		}
		return bm;
	}

	public static Bitmap createBitmap(int[] colors, int offset, int stride, int width, int height, Config config) {
		return createBitmap(null, colors, offset, stride, width, height, config);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public static Bitmap createBitmap(DisplayMetrics display, int[] colors, int offset, int stride, int width, int height, Config config) {
		checkWidthHeight(width, height);
		if (Math.abs(stride) < width) {
			throw new IllegalArgumentException("abs(stride) must be >= width");
		}
		int lastScanline = offset + (height - 1) * stride;
		int length = colors.length;
		if (offset < 0 || (offset + width > length) || lastScanline < 0 ||
		    (lastScanline + width > length)) {
			throw new ArrayIndexOutOfBoundsException();
		}
		if (config == Config.HARDWARE) {
			throw new IllegalArgumentException("can't create bitmap with Config.HARDWARE from colors");
		}
		if (config == Config.ARGB_4444)
			config = Config.ARGB_8888;
		Bitmap bm = new Bitmap(native_new(width, height, config.nativeInt), config, false);
		native_set_pixels(bm.native_bitmap, colors, offset, stride, 0, 0, width, height);
		if (display != null) {
			bm.mDensity = display.densityDpi;
		}
		return bm;
	}

	public static Bitmap createBitmap(int[] colors, int width, int height, Config config) {
		return createBitmap(null, colors, 0, width, width, height, config);
	}

	public static Bitmap createBitmap(DisplayMetrics display, int[] colors, int width, int height, Config config) {
		return createBitmap(display, colors, 0, width, width, height, config);
	}

	public enum CompressFormat {
		JPEG(0),
		PNG(1),
		@Deprecated
		WEBP(2),
		WEBP_LOSSY(3),
		WEBP_LOSSLESS(4);

		CompressFormat(int nativeInt) {
			this.nativeInt = nativeInt;
		}

		final int nativeInt;
	}

	/* Copyright (C) 2006 The Android Open Source Project; PNG only, other formats answer false */
	public boolean compress(CompressFormat format, int quality, OutputStream stream) {
		checkRecycled("Can't compress a recycled bitmap");
		if (stream == null) {
			throw new NullPointerException();
		}
		if (quality < 0 || quality > 100) {
			throw new IllegalArgumentException("quality must be 0..100");
		}
		if (format != CompressFormat.PNG)
			return false;
		byte[] png = native_save_to_png(native_bitmap);
		if (png == null)
			return false;
		try {
			stream.write(png);
			stream.flush();
		} catch (IOException e) {
			return false;
		}
		return true;
	}

	public final boolean isMutable() {
		return mutable;
	}

	/** @hide */
	public void setImmutable() {
		mutable = false;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public final boolean isPremultiplied() {
		if (recycled) {
			Log.w(TAG, "Called isPremultiplied() on a recycle()'d bitmap! This is undefined behavior!");
		}
		return premultiplied && has_alpha;
	}

	public final void setPremultiplied(boolean premultiplied) {
		checkRecycled("setPremultiplied called on a recycled bitmap");
		this.premultiplied = premultiplied;
	}

	public final int getWidth() {
		if (recycled) {
			Log.w(TAG, "Called getWidth() on a recycle()'d bitmap! This is undefined behavior!");
		}
		return width;
	}

	public final int getHeight() {
		if (recycled) {
			Log.w(TAG, "Called getHeight() on a recycle()'d bitmap! This is undefined behavior!");
		}
		return height;
	}

	public int getScaledWidth(DisplayMetrics metrics) {
		return scaleFromDensity(getWidth(), mDensity, metrics.densityDpi);
	}

	public int getScaledHeight(DisplayMetrics metrics) {
		return scaleFromDensity(getHeight(), mDensity, metrics.densityDpi);
	}

	public int getScaledWidth(int targetDensity) {
		return scaleFromDensity(getWidth(), mDensity, targetDensity);
	}

	public int getScaledHeight(int targetDensity) {
		return scaleFromDensity(getHeight(), mDensity, targetDensity);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	/** @hide */
	public static int scaleFromDensity(int size, int sdensity, int tdensity) {
		if (sdensity == DENSITY_NONE || tdensity == DENSITY_NONE || sdensity == tdensity) {
			return size;
		}

		// Scale by tdensity / sdensity, rounding up.
		return ((size * tdensity) + (sdensity >> 1)) / sdensity;
	}

	public final int getRowBytes() {
		if (recycled) {
			Log.w(TAG, "Called getRowBytes() on a recycle()'d bitmap! This is undefined behavior!");
		}
		return stride;
	}

	public final int getByteCount() {
		if (recycled) {
			Log.w(TAG, "Called getByteCount() on a recycle()'d bitmap! This is undefined behavior!");
			return 0;
		}
		return getRowBytes() * getHeight();
	}

	public final int getAllocationByteCount() {
		if (recycled) {
			Log.w(TAG, "Called getAllocationByteCount() on a recycle()'d bitmap! This is undefined behavior!");
			return 0;
		}
		return allocation_byte_count;
	}

	public final Config getConfig() {
		if (recycled) {
			Log.w(TAG, "Called getConfig() on a recycle()'d bitmap! This is undefined behavior!");
		}
		return config;
	}

	public final boolean hasAlpha() {
		if (recycled) {
			Log.w(TAG, "Called hasAlpha() on a recycle()'d bitmap! This is undefined behavior!");
		}
		return has_alpha;
	}

	/** RGB_565 stays opaque, as Skia's SkColorTypeValidateAlphaType keeps it. */
	public void setHasAlpha(boolean hasAlpha) {
		checkRecycled("setHasAlpha called on a recycled bitmap");
		has_alpha = hasAlpha && config != Config.RGB_565;
	}

	public final boolean hasMipMap() {
		if (recycled) {
			Log.w(TAG, "Called hasMipMap() on a recycle()'d bitmap! This is undefined behavior!");
		}
		return has_mipmap;
	}

	public final void setHasMipMap(boolean hasMipMap) {
		checkRecycled("setHasMipMap called on a recycled bitmap");
		has_mipmap = hasMipMap;
	}

	/** sRGB, the only space the pixels are in; null for ALPHA_8, as AOSP. */
	public final ColorSpace getColorSpace() {
		return getConfig() == Config.ALPHA_8 ? null : ColorSpace.get(ColorSpace.Named.SRGB);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void eraseColor(int c) {
		checkRecycled("Can't erase a recycled bitmap");
		if (!isMutable()) {
			throw new IllegalStateException("cannot erase immutable bitmaps");
		}
		native_erase(native_bitmap, c);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public int getPixel(int x, int y) {
		checkRecycled("Can't call getPixel() on a recycled bitmap");
		checkHardware("unable to getPixel(), "
		              + "pixel access is not supported on Config#HARDWARE bitmaps");
		checkPixelAccess(x, y);
		return native_get_pixel(native_bitmap, x, y);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void getPixels(int[] pixels, int offset, int stride, int x, int y, int width, int height) {
		checkRecycled("Can't call getPixels() on a recycled bitmap");
		checkHardware("unable to getPixels(), "
		              + "pixel access is not supported on Config#HARDWARE bitmaps");
		if (width == 0 || height == 0) {
			return; // nothing to do
		}
		checkPixelsAccess(x, y, width, height, offset, stride, pixels);
		native_get_pixels(native_bitmap, pixels, offset, stride, x, y, width, height);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private void checkPixelAccess(int x, int y) {
		checkXYSign(x, y);
		if (x >= getWidth()) {
			throw new IllegalArgumentException("x must be < bitmap.width()");
		}
		if (y >= getHeight()) {
			throw new IllegalArgumentException("y must be < bitmap.height()");
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private void checkPixelsAccess(int x, int y, int width, int height, int offset, int stride, int pixels[]) {
		checkXYSign(x, y);
		if (width < 0) {
			throw new IllegalArgumentException("width must be >= 0");
		}
		if (height < 0) {
			throw new IllegalArgumentException("height must be >= 0");
		}
		if (x + width > getWidth()) {
			throw new IllegalArgumentException("x + width must be <= bitmap.width()");
		}
		if (y + height > getHeight()) {
			throw new IllegalArgumentException("y + height must be <= bitmap.height()");
		}
		if (Math.abs(stride) < width) {
			throw new IllegalArgumentException("abs(stride) must be >= width");
		}
		int lastScanline = offset + (height - 1) * stride;
		int length = pixels.length;
		if (offset < 0 || (offset + width > length) || lastScanline < 0 || (lastScanline + width > length)) {
			throw new ArrayIndexOutOfBoundsException();
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void setPixel(int x, int y, int color) {
		checkRecycled("Can't call setPixel() on a recycled bitmap");
		if (!isMutable()) {
			throw new IllegalStateException();
		}
		checkPixelAccess(x, y);
		native_set_pixel(native_bitmap, x, y, color);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void setPixels(int[] pixels, int offset, int stride, int x, int y, int width, int height) {
		checkRecycled("Can't call setPixels() on a recycled bitmap");
		if (!isMutable()) {
			throw new IllegalStateException();
		}
		if (width == 0 || height == 0) {
			return; // nothing to do
		}
		checkPixelsAccess(x, y, width, height, offset, stride, pixels);
		native_set_pixels(native_bitmap, pixels, offset, stride, x, y, width, height);
	}

	/** The alpha channel as a mutable ALPHA_8 bitmap. */
	public Bitmap extractAlpha() {
		checkRecycled("Can't extractAlpha on a recycled bitmap");
		Bitmap bm = copy(Config.ALPHA_8, true);
		bm.has_alpha = true;
		return bm;
	}

	/* Copyright (C) 2006 The Android Open Source Project; Bitmap_sameAs' size, config and alpha
	 * type checks before the pixels */
	public boolean sameAs(Bitmap other) {
		checkRecycled("Can't call sameAs on a recycled bitmap!");
		if (this == other)
			return true;
		if (other == null)
			return false;
		if (other.isRecycled()) {
			throw new IllegalArgumentException("Can't compare to a recycled bitmap!");
		}
		if (width != other.width || height != other.height || config != other.config)
			return false;
		if (has_alpha != other.has_alpha || isPremultiplied() != other.isPremultiplied())
			return false;
		return native_same_pixels(native_bitmap, other.native_bitmap);
	}

	public void prepareToDraw() {
	}

	@SuppressWarnings("deprecation")
	@Override
	protected void finalize() throws Throwable {
		try {
			if (native_bitmap != 0)
				native_recycle(native_bitmap);
			native_bitmap = 0;
		} finally {
			super.finalize();
		}
	}

	private static native long native_new(int width, int height, int config);
	private static native long native_copy(long bitmap, int config);
	static native long native_canvas_new(long bitmap);
	static native void native_canvas_free(long canvas);
	private static native int native_get_width(long bitmap);
	private static native int native_get_height(long bitmap);
	private static native void native_erase(long bitmap, int color);
	private static native void native_recycle(long bitmap);
	private static native int native_get_generation_id(long bitmap);
	private static native void native_get_pixels(long bitmap, int[] pixels, int offset, int stride, int x, int y, int width, int height);
	private static native int native_get_pixel(long bitmap, int x, int y);
	private static native void native_copy_to_buffer(long bitmap, Buffer dst, int row_bytes);
	private static native void native_copy_from_buffer(long bitmap, Buffer src, int row_bytes);
	private static native boolean native_same_pixels(long a, long b);
	private static native byte[] native_save_to_png(long bitmap);
	private static native void native_set_pixels(long bitmap, int[] pixels, int offset, int stride, int x, int y, int width, int height);
	private static native void native_set_pixel(long bitmap, int x, int y, int color);
}

/* Portions Copyright (C) 2006 The Android Open Source Project, from graphics/java/android/graphics/Canvas.java
 * and BaseCanvas.java at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.graphics;

import android.atl.ATLCanvas;
import android.graphics.drawable.Drawable;
import java.util.Arrays;

/**
 * Draws into a Bitmap's pixels at once. The calls that others are made of go to an ATLCanvas over
 * the bitmap; ATLCanvas and Picture's recording canvas override them.
 */
public class Canvas {
	public static final int MATRIX_SAVE_FLAG = 0x01;
	public static final int CLIP_SAVE_FLAG = 0x02;
	public static final int HAS_ALPHA_LAYER_SAVE_FLAG = 0x04;
	public static final int FULL_COLOR_LAYER_SAVE_FLAG = 0x08;
	public static final int CLIP_TO_LAYER_SAVE_FLAG = 0x10;
	public static final int ALL_SAVE_FLAG = 0x1F;

	public enum EdgeType {
		BW,
		AA
	}

	/** Owns its gfx canvas: a draw keeps this object alive, not the Canvas in front of it. */
	private static class BitmapCanvas extends ATLCanvas {
		BitmapCanvas(Bitmap bitmap) {
			super(Bitmap.native_canvas_new(bitmap.getNativeInstance()), bitmap.getWidth(), bitmap.getHeight());
		}

		void free() {
			long canvas = handle;
			handle = 0;
			if (canvas != 0)
				Bitmap.native_canvas_free(canvas);
		}

		@Override
		protected void finalize() throws Throwable {
			try {
				free();
			} finally {
				super.finalize();
			}
		}
	}

	private Bitmap bitmap;
	private int density = Bitmap.DENSITY_NONE;
	/** Where the calls go. Made when first needed, as an ATLCanvas, itself a Canvas, needs none. */
	private ATLCanvas target;

	public Canvas() {
	}

	/** Takes an immutable bitmap too, unlike Android. */
	public Canvas(Bitmap bitmap) {
		throwIfCannotDraw(bitmap);
		attach(bitmap);
	}

	private void attach(Bitmap bitmap) {
		target = new BitmapCanvas(bitmap);
		this.bitmap = bitmap;
		density = bitmap.mDensity;
	}

	private ATLCanvas target() {
		if (target == null)
			target = new ATLCanvas(0, 0, 0);
		return target;
	}

	/** Picture's: only state, for a canvas that keeps its draws itself. */
	void atlKeepState(int width, int height) {
		target = new ATLCanvas(0, width, height);
	}

	public void setBitmap(Bitmap bitmap) {
		if (isHardwareAccelerated())
			throw new RuntimeException("Can't set a bitmap device on a HW accelerated canvas");
		if (bitmap != null) {
			if (!bitmap.isMutable())
				throw new IllegalStateException();
			throwIfCannotDraw(bitmap);
		}
		ATLCanvas old = target;
		if (bitmap != null) {
			attach(bitmap);
		} else {
			target = null;
			this.bitmap = null;
			density = Bitmap.DENSITY_NONE;
		}
		if (old instanceof BitmapCanvas)
			((BitmapCanvas)old).free();
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	protected static void throwIfCannotDraw(Bitmap bitmap) {
		if (bitmap.isRecycled()) {
			throw new RuntimeException("Canvas: trying to use a recycled bitmap " + bitmap);
		}
		if (!bitmap.isPremultiplied() && bitmap.getConfig() == Bitmap.Config.ARGB_8888 &&
		    bitmap.hasAlpha()) {
			throw new RuntimeException("Canvas: trying to use a non-premultiplied bitmap "
			                           + bitmap);
		}
	}

	/** @hide the gfx canvas to draw into, 0 for none */
	public long atlHandle() {
		return target().atlHandle();
	}

	public boolean isHardwareAccelerated() {
		return false;
	}

	public int getWidth() {
		return target().getWidth();
	}

	public int getHeight() {
		return target().getHeight();
	}

	public int getDensity() {
		return density;
	}

	public void setDensity(int density) {
		if (bitmap != null)
			bitmap.setDensity(density);
		this.density = density;
	}

	public int save() {
		return target().save();
	}

	/** Saves the matrix and the clip whatever the flags are. */
	public int save(int saveFlags) {
		return save();
	}

	/** @hide the call of all layers; bounds: null for none, blend_mode: SkBlendMode's number */
	public int atlSaveLayer(RectF bounds, int alpha, int blend_mode) {
		return target().atlSaveLayer(bounds, alpha, blend_mode);
	}

	public int saveLayer(RectF bounds, Paint paint) {
		return paint != null ? atlSaveLayer(bounds, paint.getAlpha(), paint.atlBlendMode())
		                     : atlSaveLayer(bounds, 255, Xfermode.DEFAULT);
	}

	public int saveLayer(RectF bounds, Paint paint, int saveFlags) {
		return saveLayer(bounds, paint);
	}

	public int saveLayer(float left, float top, float right, float bottom, Paint paint) {
		return saveLayer(new RectF(left, top, right, bottom), paint);
	}

	public int saveLayer(float left, float top, float right, float bottom, Paint paint, int saveFlags) {
		return saveLayer(left, top, right, bottom, paint);
	}

	public int saveLayerAlpha(RectF bounds, int alpha) {
		return atlSaveLayer(bounds, Math.min(255, Math.max(0, alpha)), Xfermode.DEFAULT);
	}

	public int saveLayerAlpha(RectF bounds, int alpha, int saveFlags) {
		return saveLayerAlpha(bounds, alpha);
	}

	public int saveLayerAlpha(float left, float top, float right, float bottom, int alpha) {
		return saveLayerAlpha(new RectF(left, top, right, bottom), alpha);
	}

	public int saveLayerAlpha(float left, float top, float right, float bottom, int alpha, int saveFlags) {
		return saveLayerAlpha(left, top, right, bottom, alpha);
	}

	public void restore() {
		target().restore();
	}

	public int getSaveCount() {
		return target().getSaveCount();
	}

	public void restoreToCount(int saveCount) {
		if (saveCount < 1)
			throw new IllegalArgumentException("Underflow in restoreToCount - more restores than saves");
		while (getSaveCount() > saveCount)
			restore();
	}

	public void translate(float dx, float dy) {
		target().translate(dx, dy);
	}

	public void scale(float sx, float sy) {
		target().scale(sx, sy);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public final void scale(float sx, float sy, float px, float py) {
		if (sx == 1.0f && sy == 1.0f) return;
		translate(px, py);
		scale(sx, sy);
		translate(-px, -py);
	}

	public void rotate(float degrees) {
		target().rotate(degrees);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void rotate(float degrees, float px, float py) {
		if (degrees == 0.0f) return;
		translate(px, py);
		rotate(degrees);
		translate(-px, -py);
	}

	public void skew(float sx, float sy) {
		Matrix skew = new Matrix();
		skew.setSkew(sx, sy);
		concat(skew);
	}

	public void concat(Matrix matrix) {
		target().concat(matrix);
	}

	/** Null for identity. A singular matrix can't be left: only a restore ends it. */
	public void setMatrix(Matrix matrix) {
		Matrix change = new Matrix();
		if (!getMatrix().invert(change))
			return;
		if (matrix != null)
			change.preConcat(matrix);
		concat(change);
	}

	public void getMatrix(Matrix matrix) {
		target().getMatrix(matrix);
	}

	public Matrix getMatrix() {
		Matrix matrix = new Matrix();
		getMatrix(matrix);
		return matrix;
	}

	// clip: each call answers whether anything is left of it

	public boolean clipRect(float left, float top, float right, float bottom) {
		return target().clipRect(left, top, right, bottom);
	}

	/** Every op but DIFFERENCE intersects. */
	public boolean clipRect(float left, float top, float right, float bottom, Region.Op op) {
		return target().clipRect(left, top, right, bottom, op);
	}

	public boolean clipRect(int left, int top, int right, int bottom) {
		return clipRect((float)left, (float)top, (float)right, (float)bottom);
	}

	public boolean clipRect(Rect rect) {
		return clipRect((float)rect.left, (float)rect.top, (float)rect.right, (float)rect.bottom);
	}

	public boolean clipRect(Rect rect, Region.Op op) {
		return clipRect(rect.left, rect.top, rect.right, rect.bottom, op);
	}

	public boolean clipRect(RectF rect) {
		return clipRect(rect.left, rect.top, rect.right, rect.bottom);
	}

	public boolean clipRect(RectF rect, Region.Op op) {
		return clipRect(rect.left, rect.top, rect.right, rect.bottom, op);
	}

	public boolean clipOutRect(float left, float top, float right, float bottom) {
		return clipRect(left, top, right, bottom, Region.Op.DIFFERENCE);
	}

	public boolean clipOutRect(int left, int top, int right, int bottom) {
		return clipRect(left, top, right, bottom, Region.Op.DIFFERENCE);
	}

	public boolean clipOutRect(Rect rect) {
		return clipRect(rect, Region.Op.DIFFERENCE);
	}

	public boolean clipOutRect(RectF rect) {
		return clipRect(rect, Region.Op.DIFFERENCE);
	}

	public boolean clipPath(Path path) {
		return target().clipPath(path);
	}

	/** Every op but DIFFERENCE intersects. */
	public boolean clipPath(Path path, Region.Op op) {
		return target().clipPath(path, op);
	}

	public boolean clipOutPath(Path path) {
		return clipPath(path, Region.Op.DIFFERENCE);
	}

	/** The clip's bounds in the current space; false and empty when nothing can be drawn. */
	public boolean getClipBounds(Rect bounds) {
		return target().getClipBounds(bounds);
	}

	public Rect getClipBounds() {
		Rect bounds = new Rect();
		getClipBounds(bounds);
		return bounds;
	}

	public boolean quickReject(float left, float top, float right, float bottom, EdgeType type) {
		return target().quickReject(left, top, right, bottom, type);
	}

	public boolean quickReject(RectF rect, EdgeType type) {
		return quickReject(rect.left, rect.top, rect.right, rect.bottom, type);
	}

	public boolean quickReject(Path path, EdgeType type) {
		if (path.isInverseFillType())
			return !getClipBounds(null);
		RectF bounds = new RectF();
		path.computeBounds(bounds, true);
		return quickReject(bounds, type);
	}

	public void drawPaint(Paint paint) {
		target().drawPaint(paint);
	}

	public void drawColor(int color) {
		drawColor(color, BlendMode.SRC_OVER);
	}

	public void drawColor(int color, BlendMode mode) {
		Paint paint = new Paint();
		paint.setColor(color);
		paint.setBlendMode(mode);
		drawPaint(paint);
	}

	public void drawColor(int color, PorterDuff.Mode mode) {
		drawColor(color, BlendMode.fromValue(mode.nativeInt));
	}

	public void drawARGB(int a, int r, int g, int b) {
		drawColor(Color.argb(a, r, g, b));
	}

	public void drawRGB(int r, int g, int b) {
		drawColor(Color.rgb(r, g, b));
	}

	public void drawPoint(float x, float y, Paint paint) {
		target().drawPoint(x, y, paint);
	}

	public void drawPoints(float[] pts, int offset, int count, Paint paint) {
		target().drawPoints(pts, offset, count, paint);
	}

	public void drawPoints(float[] pts, Paint paint) {
		drawPoints(pts, 0, pts.length, paint);
	}

	public void drawLine(float startX, float startY, float stopX, float stopY, Paint paint) {
		target().drawLine(startX, startY, stopX, stopY, paint);
	}

	public void drawLines(float[] pts, int offset, int count, Paint paint) {
		target().drawLines(pts, offset, count, paint);
	}

	public void drawLines(float[] pts, Paint paint) {
		drawLines(pts, 0, pts.length, paint);
	}

	public void drawRect(float left, float top, float right, float bottom, Paint paint) {
		target().drawRect(left, top, right, bottom, paint);
	}

	public void drawRect(Rect r, Paint paint) {
		drawRect(r.left, r.top, r.right, r.bottom, paint);
	}

	public void drawRect(RectF rect, Paint paint) {
		drawRect(rect.left, rect.top, rect.right, rect.bottom, paint);
	}

	public void drawRoundRect(float left, float top, float right, float bottom, float rx, float ry, Paint paint) {
		target().drawRoundRect(left, top, right, bottom, rx, ry, paint);
	}

	public void drawRoundRect(RectF rect, float rx, float ry, Paint paint) {
		drawRoundRect(rect.left, rect.top, rect.right, rect.bottom, rx, ry, paint);
	}

	public void drawOval(float left, float top, float right, float bottom, Paint paint) {
		target().drawOval(left, top, right, bottom, paint);
	}

	public void drawOval(RectF oval, Paint paint) {
		drawOval(oval.left, oval.top, oval.right, oval.bottom, paint);
	}

	public void drawCircle(float cx, float cy, float radius, Paint paint) {
		target().drawCircle(cx, cy, radius, paint);
	}

	public void drawArc(float left, float top, float right, float bottom, float startAngle, float sweepAngle, boolean useCenter, Paint paint) {
		target().drawArc(left, top, right, bottom, startAngle, sweepAngle, useCenter, paint);
	}

	public void drawArc(RectF oval, float startAngle, float sweepAngle, boolean useCenter, Paint paint) {
		drawArc(oval.left, oval.top, oval.right, oval.bottom, startAngle, sweepAngle, useCenter, paint);
	}

	public void drawPath(Path path, Paint paint) {
		target().drawPath(path, paint);
	}

	public void drawPicture(Picture picture) {
		picture.endRecording();
		int count = save();
		picture.draw(this);
		restoreToCount(count);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void drawPicture(Picture picture, RectF dst) {
		save();
		translate(dst.left, dst.top);
		if (picture.getWidth() > 0 && picture.getHeight() > 0) {
			scale(dst.width() / picture.getWidth(), dst.height() / picture.getHeight());
		}
		drawPicture(picture);
		restore();
	}

	public void drawPicture(Picture picture, Rect dst) {
		drawPicture(picture, new RectF(dst));
	}

	/** @hide the drawable's own native content at 0,0; Drawable.draw's */
	public void atlDrawDrawable(Drawable drawable, int width, int height) {
		target().atlDrawDrawable(drawable, width, height);
	}

	// bitmaps; a null paint is opaque and takes the nearest texel

	public void drawBitmap(Bitmap bitmap, Rect src, RectF dst, Paint paint) {
		target().drawBitmap(bitmap, src, dst, paint);
	}

	public void drawBitmap(Bitmap bitmap, Rect src, Rect dst, Paint paint) {
		target().drawBitmap(bitmap, src, dst, paint);
	}

	public void drawBitmap(Bitmap bitmap, float left, float top, Paint paint) {
		throwIfCannotDraw(bitmap);
		drawBitmap(bitmap, null, new RectF(left, top, left + bitmap.getWidth(), top + bitmap.getHeight()), paint);
	}

	public void drawBitmap(Bitmap bitmap, Matrix matrix, Paint paint) {
		throwIfCannotDraw(bitmap);
		save();
		concat(matrix);
		drawBitmap(bitmap, 0, 0, paint);
		restore();
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void drawBitmap(int[] colors, int offset, int stride, float x, float y, int width, int height, boolean hasAlpha, Paint paint) {
		if (width < 0) {
			throw new IllegalArgumentException("width must be >= 0");
		}
		if (height < 0) {
			throw new IllegalArgumentException("height must be >= 0");
		}
		if (Math.abs(stride) < width) {
			throw new IllegalArgumentException("abs(stride) must be >= width");
		}
		int lastScanline = offset + (height - 1) * stride;
		int length = colors.length;
		if (offset < 0 || (offset + width > length) || lastScanline < 0
		    || (lastScanline + width > length)) {
			throw new ArrayIndexOutOfBoundsException();
		}
		if (width == 0 || height == 0) {
			return;
		}
		if (!hasAlpha) {
			colors = colors.clone();
			for (int i = 0; i < length; i++)
				colors[i] |= 0xff000000;
		}
		drawOwnBitmap(Bitmap.createBitmap(colors, offset, stride, width, height, Bitmap.Config.ARGB_8888), x, y, paint);
	}

	/** Takes the bitmap; Picture's recorder keeps it for its replays. */
	void drawOwnBitmap(Bitmap bitmap, float x, float y, Paint paint) {
		drawBitmap(bitmap, x, y, paint);
		bitmap.recycle();
	}

	public void drawBitmap(int[] colors, int offset, int stride, int x, int y, int width, int height, boolean hasAlpha, Paint paint) {
		drawBitmap(colors, offset, stride, (float)x, (float)y, width, height, hasAlpha, paint);
	}

	public void drawText(String text, float x, float y, Paint paint) {
		target().drawText(text, x, y, paint);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private static void checkText(int length, int start, int end) {
		if ((start | end | (end - start) | (length - end)) < 0) {
			throw new IndexOutOfBoundsException();
		}
	}

	public void drawText(String text, int start, int end, float x, float y, Paint paint) {
		checkText(text.length(), start, end);
		drawText(text.substring(start, end), x, y, paint);
	}

	public void drawText(CharSequence text, int start, int end, float x, float y, Paint paint) {
		checkText(text.length(), start, end);
		drawText(text.subSequence(start, end).toString(), x, y, paint);
	}

	public void drawText(char[] text, int index, int count, float x, float y, Paint paint) {
		checkText(text.length, index, index + count);
		drawText(new String(text, index, count), x, y, paint);
	}

	/** The context's letters don't shape the run's. */
	public void drawTextRun(CharSequence text, int start, int end, int contextStart, int contextEnd, float x, float y, boolean isRtl, Paint paint) {
		if ((start | end | contextStart | contextEnd | start - contextStart | end - start
		     | contextEnd - end | text.length() - contextEnd) < 0) {
			throw new IndexOutOfBoundsException();
		}
		drawText(text, start, end, x, y, paint);
	}

	public void drawTextRun(char[] text, int index, int count, int contextIndex, int contextCount, float x, float y, boolean isRtl, Paint paint) {
		if ((index | count | contextIndex | contextCount | index - contextIndex
		     | (contextIndex + contextCount) - (index + count)
		     | text.length - (contextIndex + contextCount)) < 0) {
			throw new IndexOutOfBoundsException();
		}
		drawText(text, index, count, x, y, paint);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void drawPosText(char[] text, int index, int count, float[] pos, Paint paint) {
		if (index < 0 || index + count > text.length || count * 2 > pos.length) {
			throw new IndexOutOfBoundsException();
		}
		for (int i = 0; i < count; i++) {
			drawText(text, index + i, 1, pos[i * 2], pos[i * 2 + 1], paint);
		}
	}

	public void drawPosText(String text, float[] pos, Paint paint) {
		drawPosText(text.toCharArray(), 0, text.length(), pos, paint);
	}

	public void drawTextOnPath(char[] text, int index, int count, Path path, float hOffset, float vOffset, Paint paint) {
		if (index < 0 || index + count > text.length) {
			throw new ArrayIndexOutOfBoundsException();
		}
		drawTextOnPath(new String(text, index, count), path, hOffset, vOffset, paint);
	}

	/** Each cluster turned with the path's first contour at its middle, as SkiaCanvas::drawLayoutOnPath. */
	public void drawTextOnPath(String text, Path path, float hOffset, float vOffset, Paint paint) {
		float[] points = firstContour(path);
		if (text.isEmpty() || points.length < 4)
			return;
		float length = 0;
		for (int i = 2; i < points.length; i += 2)
			length += segmentLength(points, i);

		float[] widths = new float[text.length()];
		paint.getTextWidths(text, widths);
		float advance = 0;
		for (float width : widths)
			advance += width;
		float x = hOffset;
		if (paint.getTextAlign() == Paint.Align.CENTER)
			x += (length - advance) / 2;
		else if (paint.getTextAlign() == Paint.Align.RIGHT)
			x += length - advance;
		Paint left = new Paint(paint);
		left.setTextAlign(Paint.Align.LEFT);

		for (int start = 0, end; start < widths.length; start = end) {
			for (end = start + 1; end < widths.length && widths[end] == 0; end++)
				; // the units after a cluster's first are 0 wide
			float half = widths[start] / 2;
			save();
			concat(alongPath(points, length, x + half));
			drawText(text.substring(start, end), -half, vOffset, left);
			restore();
			x += widths[start];
		}
	}

	private static float segmentLength(float[] points, int end) {
		return (float)Math.hypot(points[end] - points[end - 2], points[end + 1] - points[end - 1]);
	}

	private static float[] firstContour(Path path) {
		float[] approximation = path.approximate(0.25f); // (fraction of the length, x, y) for each point
		float[] points = new float[approximation.length / 3 * 2];
		int n = 0;
		for (int i = 0; i < approximation.length; i += 3) {
			float x = approximation[i + 1], y = approximation[i + 2];
			// the next contour starts elsewhere at no distance
			if (i > 0 && approximation[i] == approximation[i - 3] && (x != points[n - 2] || y != points[n - 1]))
				break;
			points[n++] = x;
			points[n++] = y;
		}
		return Arrays.copyOf(points, n);
	}

	/** Moves the origin to the point at distance along the lines, with the x axis along the line there. */
	private static Matrix alongPath(float[] points, float length, float distance) {
		distance = Math.max(0, Math.min(length, distance));
		int i = 2;
		float segment = segmentLength(points, i);
		while (i + 2 < points.length && (segment == 0 || distance > segment)) {
			distance -= segment;
			i += 2;
			segment = segmentLength(points, i);
		}
		float cos = 1, sin = 0;
		if (segment > 0) {
			cos = (points[i] - points[i - 2]) / segment;
			sin = (points[i + 1] - points[i - 1]) / segment;
		}
		Matrix matrix = new Matrix();
		matrix.setSinCos(sin, cos);
		matrix.postTranslate(points[i - 2] + cos * distance, points[i - 1] + sin * distance);
		return matrix;
	}
}

/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * graphics/java/android/graphics/Canvas.java and BaseCanvas.java at android-security-10.0.0_r75,
 * Apache License 2.0; see doc/AOSP.md.
 */
package android.graphics;

import android.atl.ATLCanvas;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.util.Log;

public class Canvas {

	public static enum EdgeType {
		BW;
	}
	public static final int HAS_ALPHA_LAYER_SAVE_FLAG = (1 << 2);

	private Bitmap bitmap;
	private long bitmap_canvas; // a Canvas(Bitmap)'s gfx canvas, which atl_canvas draws into
	private ATLCanvas atl_canvas;

	public Canvas() {
		if (!(this instanceof ATLCanvas)) {
			atl_canvas = new ATLCanvas(0, 0, 0);
		}
	}

	public Canvas(Bitmap bmp) {
		atl_canvas = new ATLCanvas(0, 0, 0);
		attach(bmp);
	}

	// a Picture's recording: delegate keeps the calls
	Canvas(ATLCanvas delegate) {
		atl_canvas = delegate;
	}

	/** @hide the gfx canvas the next draw goes into, 0: none */
	public long atlHandle() {
		return atl_canvas.handle;
	}

	/** @hide Drawable.draw's: the drawable's native paintable at 0, 0 in width x height */
	public void atlDrawDrawable(Drawable drawable, int width, int height) {
		atl_canvas.atlDrawDrawable(drawable, width, height);
	}

	@SuppressWarnings("deprecation")
	@Override
	protected void finalize() throws Throwable {
		try {
			if (bitmap_canvas != 0)
				Bitmap.native_canvas_free(bitmap_canvas);
			bitmap_canvas = 0;
		} finally {
			super.finalize();
		}
	}

	public int save() {
		return atl_canvas.save();
	}
	public void restore() {
		atl_canvas.restore();
	}

	public int getSaveCount() {
		return atl_canvas.getSaveCount();
	}

	// ---

	/**
	 * Draw the specified Rect using the specified paint. The rectangle will
	 * be filled or framed based on the Style in the paint.
	 *
	 * @param rect  The rect to be drawn
	 * @param paint The paint used to draw the rect
	 */
	public void drawRect(RectF r, Paint paint) {
		drawRect(r.left, r.top, r.right, r.bottom, paint);
	}

	/**
	 * Draw the specified Rect using the specified Paint. The rectangle
	 * will be filled or framed based on the Style in the paint.
	 *
	 * @param r        The rectangle to be drawn.
	 * @param paint    The paint used to draw the rectangle
	 */
	public void drawRect(Rect r, Paint paint) {
		drawRect(r.left, r.top, r.right, r.bottom, paint);
	}

	/**
	 * Draw the specified Rect using the specified paint. The rectangle will
	 * be filled or framed based on the Style in the paint.
	 *
	 * @param left   The left side of the rectangle to be drawn
	 * @param top    The top side of the rectangle to be drawn
	 * @param right  The right side of the rectangle to be drawn
	 * @param bottom The bottom side of the rectangle to be drawn
	 * @param paint  The paint used to draw the rect
	 */
	public void drawRect(float left, float top, float right, float bottom, Paint paint) {
		atl_canvas.drawRect(left, top, right, bottom, paint);
	}

	// ---
	/**
	 * Preconcat the current matrix with the specified rotation.
	 *
	 * @param degrees The amount to rotate, in degrees
	 */
	public void rotate(float degrees) {
		atl_canvas.rotate(degrees);
	}

	/**
	 * Preconcat the current matrix with the specified rotation.
	 *
	 * @param degrees The amount to rotate, in degrees
	 * @param px The x-coord for the pivot point (unchanged by the rotation)
	 * @param py The y-coord for the pivot point (unchanged by the rotation)
	 */
	public void rotate(float degrees, float px, float py) {
		translate(px, py);
		rotate(degrees);
		translate(-px, -py);
	}
	// ---
	/**
	 * Draw the text, with origin at (x,y), using the specified paint. The
	 * origin is interpreted based on the Align setting in the paint.
	 *
	 * @param text  The text to be drawn
	 * @param x     The x-coordinate of the origin of the text being drawn
	 * @param y     The y-coordinate of the origin of the text being drawn
	 * @param paint The paint used for the text (e.g. color, size, style)
	 */
	public void drawText(String text, float x, float y, Paint paint) {
		atl_canvas.drawText(text, x, y, paint);
	}

	/**
	 * Draw the text, with origin at (x,y), using the specified paint.
	 * The origin is interpreted based on the Align setting in the paint.
	 *
	 * @param text  The text to be drawn
	 * @param start The index of the first character in text to draw
	 * @param end   (end - 1) is the index of the last character in text to draw
	 * @param x     The x-coordinate of the origin of the text being drawn
	 * @param y     The y-coordinate of the origin of the text being drawn
	 * @param paint The paint used for the text (e.g. color, size, style)
	 */
	public void drawText(String text, int start, int end, float x, float y, Paint paint) {
		drawText(text.substring(start, end), x, y, paint);
	}

	/**
	 * Draw the specified range of text, specified by start/end, with its
	 * origin at (x,y), in the specified Paint. The origin is interpreted
	 * based on the Align setting in the Paint.
	 *
	 * @param text     The text to be drawn
	 * @param start    The index of the first character in text to draw
	 * @param end      (end - 1) is the index of the last character in text
	 *                 to draw
	 * @param x        The x-coordinate of origin for where to draw the text
	 * @param y        The y-coordinate of origin for where to draw the text
	 * @param paint The paint used for the text (e.g. color, size, style)
	 */
	public void drawText(CharSequence text, int start, int end, float x, float y, Paint paint) {
		drawText(text.toString().substring(start, end), x, y, paint);
		/*if (text instanceof String || text instanceof SpannedString
		      || text instanceof SpannableString) {
		    native_drawText(mNativeCanvas, text.toString(), start, end, x, y,
			    paint.mBidiFlags, paint.mNativePaint);
		} else if (text instanceof GraphicsOperations) {
		    ((GraphicsOperations) text).drawText(this, start, end, x, y,
			    paint);
		} else {
		    char[] buf = TemporaryBuffer.obtain(end - start);
		    TextUtils.getChars(text, start, end, buf, 0);
		    native_drawText(mNativeCanvas, buf, 0, end - start, x, y,
			    paint.mBidiFlags, paint.mNativePaint);
		    TemporaryBuffer.recycle(buf);
		}*/
	}

	public void drawText(char text[], int index, int count, float x, float y, Paint paint) {
		drawText(new String(text, index, count), x, y, paint);
	}

	public void drawTextOnPath(String text, Path path, float x_offset, float y_offset, Paint paint) {
		Log.w("Canvas", "STUB: drawTextOnPath");
	}

	// ---
	/**
	 * <p>Draw the specified arc, which will be scaled to fit inside the
	 * specified oval.</p>
	 *
	 * <p>If the start angle is negative or >= 360, the start angle is treated
	 * as start angle modulo 360.</p>
	 *
	 * <p>If the sweep angle is >= 360, then the oval is drawn
	 * completely. Note that this differs slightly from SkPath::arcTo, which
	 * treats the sweep angle modulo 360. If the sweep angle is negative,
	 * the sweep angle is treated as sweep angle modulo 360</p>
	 *
	 * <p>The arc is drawn clockwise. An angle of 0 degrees correspond to the
	 * geometric angle of 0 degrees (3 o'clock on a watch.)</p>
	 *
	 * @param oval       The bounds of oval used to define the shape and size
	 *                   of the arc
	 * @param startAngle Starting angle (in degrees) where the arc begins
	 * @param sweepAngle Sweep angle (in degrees) measured clockwise
	 * @param useCenter If true, include the center of the oval in the arc, and
			    close it if it is being stroked. This will draw a wedge
	 * @param paint      The paint used to draw the arc
	 */
	public void drawArc(RectF oval, float startAngle, float sweepAngle, boolean useCenter,
	                    Paint paint) {
		if (oval == null) {
			throw new NullPointerException();
		}
		drawArc(oval.left, oval.top, oval.right, oval.bottom, startAngle, sweepAngle, useCenter, paint);
	}
	// ---
	/**
	 * Preconcat the current matrix with the specified scale.
	 *
	 * @param sx The amount to scale in X
	 * @param sy The amount to scale in Y
	 */
	public /*native*/ void scale(float sx, float sy) {
		atl_canvas.scale(sx, sy);
	}

	/**
	 * Preconcat the current matrix with the specified scale.
	 *
	 * @param sx The amount to scale in X
	 * @param sy The amount to scale in Y
	 * @param px The x-coord for the pivot point (unchanged by the scale)
	 * @param py The y-coord for the pivot point (unchanged by the scale)
	 */
	public final void scale(float sx, float sy, float px, float py) {
		translate(px, py);
		scale(sx, sy);
		translate(-px, -py);
	}
	// ---
	/**
	 * Draw the specified bitmap, with its top/left corner at (x,y), using
	 * the specified paint, transformed by the current matrix.
	 *
	 * <p>Note: if the paint contains a maskfilter that generates a mask which
	 * extends beyond the bitmap's original width/height (e.g. BlurMaskFilter),
	 * then the bitmap will be drawn as if it were in a Shader with CLAMP mode.
	 * Thus the color outside of the original width/height will be the edge
	 * color replicated.
	 *
	 * <p>If the bitmap and canvas have different densities, this function
	 * will take care of automatically scaling the bitmap to draw at the
	 * same density as the canvas.
	 *
	 * @param bitmap The bitmap to be drawn
	 * @param left   The position of the left side of the bitmap being drawn
	 * @param top    The position of the top side of the bitmap being drawn
	 * @param paint  The paint used to draw the bitmap (may be null)
	 */
	public void drawBitmap(Bitmap bitmap, float left, float top, Paint paint) {
		drawBitmap(bitmap, null, new RectF(left, top, left + bitmap.getWidth(), top + bitmap.getHeight()), paint);
	}

	/**
	 * Draw the specified bitmap, scaling/translating automatically to fill
	 * the destination rectangle. If the source rectangle is not null, it
	 * specifies the subset of the bitmap to draw.
	 *
	 * <p>Note: if the paint contains a maskfilter that generates a mask which
	 * extends beyond the bitmap's original width/height (e.g. BlurMaskFilter),
	 * then the bitmap will be drawn as if it were in a Shader with CLAMP mode.
	 * Thus the color outside of the original width/height will be the edge
	 * color replicated.
	 *
	 * <p>This function <em>ignores the density associated with the bitmap</em>.
	 * This is because the source and destination rectangle coordinate
	 * spaces are in their respective densities, so must already have the
	 * appropriate scaling factor applied.
	 *
	 * @param bitmap The bitmap to be drawn
	 * @param src    May be null. The subset of the bitmap to be drawn
	 * @param dst    The rectangle that the bitmap will be scaled/translated
	 *               to fit into
	 * @param paint  May be null. The paint used to draw the bitmap
	 */
	public void drawBitmap(Bitmap bitmap, Rect src, RectF dst, Paint paint) {
		throwIfCannotDraw(bitmap);
		atl_canvas.drawBitmap(bitmap, src, dst, paint);
	}

	/**
	 * Draw the specified bitmap, scaling/translating automatically to fill
	 * the destination rectangle. If the source rectangle is not null, it
	 * specifies the subset of the bitmap to draw.
	 *
	 * <p>Note: if the paint contains a maskfilter that generates a mask which
	 * extends beyond the bitmap's original width/height (e.g. BlurMaskFilter),
	 * then the bitmap will be drawn as if it were in a Shader with CLAMP mode.
	 * Thus the color outside of the original width/height will be the edge
	 * color replicated.
	 *
	 * <p>This function <em>ignores the density associated with the bitmap</em>.
	 * This is because the source and destination rectangle coordinate
	 * spaces are in their respective densities, so must already have the
	 * appropriate scaling factor applied.
	 *
	 * @param bitmap The bitmap to be drawn
	 * @param src    May be null. The subset of the bitmap to be drawn
	 * @param dst    The rectangle that the bitmap will be scaled/translated
	 *               to fit into
	 * @param paint  May be null. The paint used to draw the bitmap
	 */
	public void drawBitmap(Bitmap bitmap, Rect src, Rect dst, Paint paint) {
		throwIfCannotDraw(bitmap);
		atl_canvas.drawBitmap(bitmap, src, dst, paint);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	protected static void throwIfCannotDraw(Bitmap bitmap) {
		if (bitmap.isRecycled()) {
			throw new RuntimeException("Canvas: trying to use a recycled bitmap " + bitmap);
		}
	}

	/**
	 * Treat the specified array of colors as a bitmap, and draw it. This gives
	 * the same result as first creating a bitmap from the array, and then
	 * drawing it, but this method avoids explicitly creating a bitmap object
	 * which can be more efficient if the colors are changing often.
	 *
	 * @param colors Array of colors representing the pixels of the bitmap
	 * @param offset Offset into the array of colors for the first pixel
	 * @param stride The number of colors in the array between rows (must be
	 *               >= width or <= -width).
	 * @param x The X coordinate for where to draw the bitmap
	 * @param y The Y coordinate for where to draw the bitmap
	 * @param width The width of the bitmap
	 * @param height The height of the bitmap
	 * @param hasAlpha True if the alpha channel of the colors contains valid
	 *                 values. If false, the alpha byte is ignored (assumed to
	 *                 be 0xFF for every pixel).
	 * @param paint  May be null. The paint used to draw the bitmap
	 */
	public void drawBitmap(int[] colors, int offset, int stride, float x, float y,
	                       int width, int height, boolean hasAlpha, Paint paint) {
		Log.w("Canvas", "STUB: drawBitmap(colors, offset, ...)");
		/*        // check for valid input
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
			// quick escape if there's nothing to draw
			if (width == 0 || height == 0) {
			    return;
			}
			// punch down to native for the actual draw
			native_drawBitmap(mNativeCanvas, colors, offset, stride, x, y, width, height, hasAlpha,
				paint != null ? paint.mNativePaint : 0);*/
	}

	/**
	 * Legacy version of drawBitmap(int[] colors, ...) that took ints for x,y
	 */
	public void drawBitmap(int[] colors, int offset, int stride, int x, int y,
	                       int width, int height, boolean hasAlpha, Paint paint) {
		// call through to the common float version
		drawBitmap(colors, offset, stride, (float)x, (float)y, width, height,
		           hasAlpha, paint);
	}

	/**
	 * Draw the bitmap using the specified matrix.
	 *
	 * @param bitmap The bitmap to draw
	 * @param matrix The matrix used to transform the bitmap when it is drawn
	 * @param paint  May be null. The paint used to draw the bitmap
	 */
	public void drawBitmap(Bitmap bitmap, Matrix matrix, Paint paint) {
		save();
		concat(matrix);
		drawBitmap(bitmap, 0, 0, paint);
		restore();
	}
	// ---
	/**
	 * Draw a line segment with the specified start and stop x,y coordinates,
	 * using the specified paint.
	 *
	 * <p>Note that since a line is always "framed", the Style is ignored in the paint.</p>
	 *
	 * <p>Degenerate lines (length is 0) will not be drawn.</p>
	 *
	 * @param startX The x-coordinate of the start point of the line
	 * @param startY The y-coordinate of the start point of the line
	 * @param paint  The paint used to draw the line
	 */
	public void drawLine(float startX, float startY, float stopX, float stopY, Paint paint) {
		atl_canvas.drawLine(startX, startY, stopX, stopY, paint);
	}

	public void drawLines(float[] points, Paint paint) {
		drawLines(points, 0, points.length, paint);
	}

	public void drawLines(float[] points, int offset, int count, Paint paint) {
		atl_canvas.drawLines(points, offset, count, paint);
	}

	public void setBitmap(Bitmap bitmap) {
		if (bitmap != null && !bitmap.isMutable()) {
			throw new IllegalStateException("Bitmap must be mutable");
		}
		attach(bitmap);
	}

	private void attach(Bitmap bitmap) {
		if (bitmap != null)
			throwIfCannotDraw(bitmap);
		if (bitmap_canvas != 0)
			Bitmap.native_canvas_free(bitmap_canvas);
		this.bitmap = bitmap;
		bitmap_canvas = bitmap == null ? 0 : Bitmap.native_canvas_new(bitmap.getNativeInstance());
		atl_canvas.handle = bitmap_canvas;
		atl_canvas.atlReset(bitmap == null ? 0 : bitmap.getWidth(), bitmap == null ? 0 : bitmap.getHeight());
	}

	public void drawPath(Path path, Paint paint) {
		atl_canvas.drawPath(path, paint);
	}

	public void restoreToCount(int count) {
		if (count < 1)
			throw new IllegalArgumentException("count must be >= 1");
		while (getSaveCount() > count)
			restore();
	}

	public void drawRoundRect(float left, float top, float right, float bottom, float rx, float ry, Paint paint) {
		atl_canvas.drawRoundRect(left, top, right, bottom, rx, ry, paint);
	}

	public void drawRoundRect(RectF rect, float rx, float ry, Paint paint) {
		drawRoundRect(rect.left, rect.top, rect.right, rect.bottom, rx, ry, paint);
	}

	public void getMatrix(Matrix matrix) {
		atl_canvas.getMatrix(matrix);
	}

	public Matrix getMatrix() {
		Matrix matrix = new Matrix();
		getMatrix(matrix);
		return matrix;
	}

	public void translate(float dx, float dy) {
		atl_canvas.translate(dx, dy);
	}

	public void drawCircle(float cx, float cy, float radius, Paint paint) {
		atl_canvas.drawCircle(cx, cy, radius, paint);
	}

	public void drawOval(float left, float top, float right, float bottom, Paint paint) {
		atl_canvas.drawOval(left, top, right, bottom, paint);
	}

	public Rect getClipBounds() {
		Rect rect = new Rect();
		getClipBounds(rect);
		return rect;
	}

	public void concat(Matrix matrix) {
		atl_canvas.concat(matrix);
	}

	public void setMatrix(Matrix matrix) {
		Matrix transform = getMatrix();
		if (transform.isIdentity()) {
			transform = matrix;
		} else {
			getMatrix().invert(transform); // revert the current matrix
			transform.preConcat(matrix);   // apply the new matrix
		}
		concat(transform);
	}

	public int getWidth() {
		return atl_canvas.getWidth();
	}

	public int getHeight() {
		return atl_canvas.getHeight();
	}

	public void drawColor(int color) {
		Paint paint = new Paint();
		paint.setColor(color);
		drawPaint(paint);
	}

	public void drawARGB(int a, int r, int g, int b) {
		drawColor(Color.argb(a, r, g, b));
	}

	public int saveLayer(RectF bounds, Paint paint, int flags) {
		return saveLayer(bounds, paint);
	}

	public int saveLayer(RectF bounds, Paint paint) {
		return atlSaveLayer(bounds, paint != null ? paint.getAlpha() : 255, paint != null ? paint.atlBlend() : PorterDuffXfermode.DEFAULT);
	}

	public int saveLayer(float left, float top, float right, float bottom, Paint paint, int flags) {
		return saveLayer(new RectF(left, top, right, bottom), paint);
	}

	public int saveLayer(float left, float top, float right, float bottom, Paint paint) {
		return saveLayer(new RectF(left, top, right, bottom), paint);
	}

	public int saveLayerAlpha(RectF bounds, int alpha, int flags) {
		return saveLayerAlpha(bounds, alpha);
	}

	public int saveLayerAlpha(RectF bounds, int alpha) {
		return atlSaveLayer(bounds, Math.min(255, Math.max(0, alpha)), PorterDuffXfermode.DEFAULT);
	}

	public int saveLayerAlpha(float left, float top, float right, float bottom, int alpha, int flags) {
		return saveLayerAlpha(new RectF(left, top, right, bottom), alpha);
	}

	public int saveLayerAlpha(float left, float top, float right, float bottom, int alpha) {
		return saveLayerAlpha(new RectF(left, top, right, bottom), alpha);
	}

	/** @hide every saveLayer's: bounds null for none; mode a BlendMode's number (PorterDuff.Mode's nativeInt) */
	public int atlSaveLayer(RectF bounds, int alpha, int mode) {
		return atl_canvas.atlSaveLayer(bounds, alpha, mode);
	}

	public void drawOval(RectF oval, Paint paint) {
		drawOval(oval.left, oval.top, oval.right, oval.bottom, paint);
	}

	public void drawColor(int color, PorterDuff.Mode mode) {
		Paint paint = new Paint();
		paint.setColor(color);
		paint.setXfermode(new PorterDuffXfermode(mode));
		drawPaint(paint);
	}

	public void drawColor(int color, BlendMode mode) {
		Paint paint = new Paint();
		paint.setColor(color);
		paint.setBlendMode(mode);
		drawPaint(paint);
	}

	public boolean clipRect(int left, int top, int right, int bottom) {
		return clipRect((float)left, top, right, bottom);
	}

	public boolean clipRect(float left, float top, float right, float bottom) {
		return clipRect(left, top, right, bottom, Region.Op.INTERSECT);
	}

	public boolean clipRect(Rect rect) {
		return clipRect((float)rect.left, rect.top, rect.right, rect.bottom);
	}

	public boolean clipRect(Rect rect, Region.Op op) {
		return clipRect((float)rect.left, rect.top, rect.right, rect.bottom, op);
	}

	public boolean clipPath(Path path) {
		return atl_canvas.clipPath(path);
	}

	public boolean clipPath(Path path, Region.Op op) {
		return atl_canvas.clipPath(path, op);
	}

	public boolean clipOutRect(RectF rect) {
		return clipRect(rect, Region.Op.DIFFERENCE);
	}

	public boolean clipOutRect(Rect rect) {
		return clipRect(rect, Region.Op.DIFFERENCE);
	}

	public boolean clipOutRect(float left, float top, float right, float bottom) {
		return clipRect(left, top, right, bottom, Region.Op.DIFFERENCE);
	}

	public boolean clipOutRect(int left, int top, int right, int bottom) {
		return clipRect((float)left, top, right, bottom, Region.Op.DIFFERENCE);
	}

	public boolean clipOutPath(Path path) {
		return clipPath(path, Region.Op.DIFFERENCE);
	}

	public boolean isHardwareAccelerated() {
		return false;
	}

	public boolean clipRect(RectF rect) {
		return clipRect(rect.left, rect.top, rect.right, rect.bottom);
	}

	public boolean clipRect(float left, float top, float right, float bottom, Region.Op op) {
		return atl_canvas.clipRect(left, top, right, bottom, op);
	}

	public boolean clipRect(RectF rect, Region.Op op) {
		return clipRect(rect.left, rect.top, rect.right, rect.bottom, op);
	}

	public void drawArc(float left, float top, float right, float bottom, float startAngle, float sweepAngle, boolean useCenter, Paint paint) {
		atl_canvas.drawArc(left, top, right, bottom, startAngle, sweepAngle, useCenter, paint);
	}

	public boolean getClipBounds(Rect outRect) {
		return atl_canvas.getClipBounds(outRect);
	}

	public void drawPaint(Paint paint) {
		// GskColorNode needs a fixed size. Draw a large rectangle to fill the whole viewport.
		// Values should not be near MAXINT to avoid overflow in the renderer.
		drawRect(-100000, -100000, 100000, 100000, paint);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void drawPicture(Picture picture) {
		picture.endRecording();
		int restoreCount = save();
		picture.draw(this);
		restoreToCount(restoreCount);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void drawPicture(Picture picture, RectF dst) {
		save();
		translate(dst.left, dst.top);
		if (picture.getWidth() > 0 && picture.getHeight() > 0)
			scale(dst.width() / picture.getWidth(), dst.height() / picture.getHeight());
		drawPicture(picture);
		restore();
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void drawPicture(Picture picture, Rect dst) {
		save();
		translate(dst.left, dst.top);
		if (picture.getWidth() > 0 && picture.getHeight() > 0)
			scale((float)dst.width() / picture.getWidth(), (float)dst.height() / picture.getHeight());
		drawPicture(picture);
		restore();
	}

	/* As Skia draws it (SkDraw::drawPoints): a hairline point is one device pixel, a wide one a square
	 * of the stroke width, a circle with a round cap; the paint's style is taken as fill. */
	public void drawPoint(float x, float y, Paint paint) {
		Paint fill = new Paint(paint);
		fill.setStyle(Paint.Style.FILL);
		float width = paint.getStrokeWidth();
		if (width == 0) {
			float[] device = {x, y};
			Matrix matrix = getMatrix(), inverse = new Matrix();
			matrix.mapPoints(device);
			if (!matrix.invert(inverse) || Float.isNaN(device[0]) || Float.isNaN(device[1]))
				return;
			float left = (float)Math.floor(device[0]), top = (float)Math.floor(device[1]);
			int count = save();
			concat(inverse);
			drawRect(left, top, left + 1, top + 1, fill);
			restoreToCount(count);
		} else if (paint.getStrokeCap() == Paint.Cap.ROUND) {
			drawCircle(x, y, width / 2, fill);
		} else {
			drawRect(x - width / 2, y - width / 2, x + width / 2, y + width / 2, fill);
		}
	}

	public void drawPoints(float[] pts, Paint paint) {
		drawPoints(pts, 0, pts.length, paint);
	}

	// count: values, two to a point
	public void drawPoints(float[] pts, int offset, int count, Paint paint) {
		ATLCanvas.atlCheckRange(pts, offset, count);
		for (int i = offset; i + 1 < offset + count; i += 2)
			drawPoint(pts[i], pts[i + 1], paint);
	}

	public boolean quickReject(float left, float top, float right, float bottom, EdgeType edgeType) {
		return false;
	}
}

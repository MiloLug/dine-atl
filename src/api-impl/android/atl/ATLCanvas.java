/* SPDX-License-Identifier: MIT */
package android.atl;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.drawable.Drawable;
import android.view.DisplayListCanvas;
import android.view.RenderNode;
import java.util.ArrayList;
import java.util.Objects;

/**
 * Draws into a gfx canvas that somebody else owns. The gfx canvas can't be asked for its matrix and
 * clip, so both are kept here too, the clip as its bounds.
 */
public class ATLCanvas extends DisplayListCanvas {
	private static class State {
		final Matrix matrix = new Matrix();
		final RectF clip = new RectF(); // in device space

		void set(State src) {
			matrix.set(src.matrix);
			clip.set(src.clip);
		}
	}

	private static Paint default_bitmap_paint;

	/** The struct gfx_canvas, 0 for none; never freed here. */
	public long handle;

	private int width;
	private int height;
	private final ArrayList<State> states = new ArrayList<State>(); // those above depth are spare
	private int depth;
	private State state;

	public ATLCanvas(long handle, int width, int height) {
		this.handle = handle;
		state = new State();
		states.add(state);
		atlReset(width, height);
	}

	/** Starts over on another target, or on the same one for the next draw. */
	public void atlReset(int width, int height) {
		this.width = width;
		this.height = height;
		depth = 0;
		state = states.get(0);
		state.matrix.reset();
		state.clip.set(0, 0, width, height);
	}

	@Override
	public long atlHandle() {
		return handle;
	}

	@Override
	public int getWidth() {
		return width;
	}

	@Override
	public int getHeight() {
		return height;
	}

	@Override
	public int getSaveCount() {
		return depth + 1;
	}

	private int push() {
		State saved = state;
		if (++depth == states.size())
			states.add(new State());
		state = states.get(depth);
		state.set(saved);
		return depth;
	}

	@Override
	public int save() {
		native_save(handle);
		return push();
	}

	@Override
	public int atlSaveLayer(RectF bounds, int alpha, int blend_mode) {
		alpha = Math.max(0, Math.min(255, alpha));
		if (bounds != null)
			native_saveLayer(handle, true, bounds.left, bounds.top, bounds.right, bounds.bottom, alpha, blend_mode);
		else
			native_saveLayer(handle, false, 0, 0, 0, 0, alpha, blend_mode);
		int count = push();
		if (bounds != null)
			intersectClip(bounds);
		return count;
	}

	@Override
	public void restore() {
		if (depth == 0)
			throw new IllegalStateException("Underflow in restore - more restores than saves");
		native_restore(handle);
		state = states.get(--depth);
	}

	@Override
	public void translate(float dx, float dy) {
		native_translate(handle, dx, dy);
		state.matrix.preTranslate(dx, dy);
	}

	@Override
	public void scale(float sx, float sy) {
		native_scale(handle, sx, sy);
		state.matrix.preScale(sx, sy);
	}

	@Override
	public void rotate(float degrees) {
		native_rotate(handle, degrees);
		state.matrix.preRotate(degrees);
	}

	@Override
	public void concat(Matrix matrix) {
		if (matrix == null)
			return;
		native_concat(handle, matrix.native_instance);
		state.matrix.preConcat(matrix);
	}

	@Override
	public void getMatrix(Matrix matrix) {
		matrix.set(state.matrix);
	}

	private void intersectClip(RectF rect) {
		RectF device = new RectF();
		state.matrix.mapRect(device, rect);
		if (!state.clip.intersect(device))
			state.clip.setEmpty();
	}

	// rect: the shape cut out when it is exactly a rectangle, else null
	private void subtractClip(RectF rect) {
		if (rect == null || !state.matrix.rectStaysRect())
			return;
		RectF device = new RectF();
		state.matrix.mapRect(device, rect);
		if (device.contains(state.clip))
			state.clip.setEmpty();
	}

	@Override
	public boolean clipRect(float left, float top, float right, float bottom) {
		return clipRect(left, top, right, bottom, Region.Op.INTERSECT);
	}

	@Override
	public boolean clipRect(float left, float top, float right, float bottom, Region.Op op) {
		if (isFinite(left, top, right, bottom)) { // SkCanvas ignores the others
			RectF rect = new RectF(left, top, right, bottom);
			rect.sort();
			boolean difference = op == Region.Op.DIFFERENCE;
			native_clipRect(handle, rect.left, rect.top, rect.right, rect.bottom, difference);
			if (difference)
				subtractClip(rect);
			else
				intersectClip(rect);
		}
		return !state.clip.isEmpty();
	}

	@Override
	public boolean clipPath(Path path) {
		return clipPath(path, Region.Op.INTERSECT);
	}

	@Override
	public boolean clipPath(Path path, Region.Op op) {
		// the slot takes no inverse fill: what is outside an inverse path is inside the plain one
		boolean difference = (op == Region.Op.DIFFERENCE) != path.isInverseFillType();
		native_clipPath(handle, path.getNativePath(), path.getFillType().even_odd, difference);
		RectF bounds = new RectF();
		if (difference) {
			subtractClip(path.isRect(bounds) ? bounds : null);
		} else {
			path.computeBounds(bounds, true);
			intersectClip(bounds);
		}
		return !state.clip.isEmpty();
	}

	/** Maps device space to the current one; null when nothing can be drawn. */
	private Matrix inverse() {
		Matrix inverse = new Matrix();
		return !state.clip.isEmpty() && state.matrix.invert(inverse) ? inverse : null;
	}

	@Override
	public boolean getClipBounds(Rect bounds) {
		Matrix inverse = inverse();
		if (bounds != null) {
			bounds.setEmpty();
			if (inverse != null) {
				RectF local = new RectF();
				inverse.mapRect(local, state.clip);
				local.round(bounds);
			}
		}
		return inverse != null;
	}

	@Override
	public boolean quickReject(float left, float top, float right, float bottom, EdgeType type) {
		if (state.clip.isEmpty())
			return true;
		RectF device = new RectF();
		state.matrix.mapRect(device, new RectF(left, top, right, bottom));
		return !(device.left < state.clip.right && state.clip.left < device.right
		         && device.top < state.clip.bottom && state.clip.top < device.bottom);
	}

	private static boolean isFinite(float a, float b, float c, float d) {
		return (a - a) + (b - b) + (c - c) + (d - d) == 0; // infinity - infinity is NaN
	}

	private static Paint fillPaint(Paint paint) {
		if (paint.getStyle() == Paint.Style.FILL)
			return paint;
		Paint fill = new Paint(paint);
		fill.setStyle(Paint.Style.FILL);
		return fill;
	}

	@Override
	public void drawPaint(Paint paint) {
		Matrix inverse = inverse();
		if (inverse == null)
			return;
		paint = fillPaint(paint);
		RectF rect = new RectF(state.clip);
		rect.inset(-1, -1); // past the rounding of the two matrices
		if (state.matrix.isAffine()) {
			inverse.mapRect(rect);
			if (isFinite(rect.left, rect.top, rect.right, rect.bottom))
				native_drawRect(handle, rect.left, rect.top, rect.right, rect.bottom, paint.getNativeInstance());
		} else {
			native_save(handle);
			native_concat(handle, inverse.native_instance);
			native_drawRect(handle, rect.left, rect.top, rect.right, rect.bottom, paint.getNativeInstance());
			native_restore(handle);
		}
	}

	@Override
	public void drawRect(float left, float top, float right, float bottom, Paint paint) {
		native_drawRect(handle, left, top, right, bottom, paint.getNativeInstance());
	}

	@Override
	public void drawRoundRect(float left, float top, float right, float bottom, float rx, float ry, Paint paint) {
		native_drawRoundRect(handle, Math.min(left, right), Math.min(top, bottom), Math.max(left, right), Math.max(top, bottom),
		                     rx, ry, paint.getNativeInstance());
	}

	@Override
	public void drawOval(float left, float top, float right, float bottom, Paint paint) {
		drawRoundRect(left, top, right, bottom, Math.abs(right - left) / 2, Math.abs(bottom - top) / 2, paint);
	}

	@Override
	public void drawCircle(float cx, float cy, float radius, Paint paint) {
		if (radius > 0)
			drawRoundRect(cx - radius, cy - radius, cx + radius, cy + radius, radius, radius, paint);
	}

	@Override
	public void drawArc(float left, float top, float right, float bottom, float startAngle, float sweepAngle, boolean useCenter, Paint paint) {
		native_drawArc(handle, left, top, right, bottom, startAngle, sweepAngle, useCenter, paint.getNativeInstance());
	}

	@Override
	public void drawPath(Path path, Paint paint) {
		if (path.isInverseFillType() && paint.getStyle() == Paint.Style.FILL) {
			save();
			clipPath(path);
			drawPaint(paint);
			restore();
		} else {
			native_drawPath(handle, path.getNativePath(), path.getFillType().even_odd, paint.getNativeInstance());
		}
	}

	@Override
	public void drawLine(float startX, float startY, float stopX, float stopY, Paint paint) {
		native_drawLine(handle, startX, startY, stopX, stopY, paint.getNativeInstance());
	}

	/** Checks a range of values; the ranges of drawLines and drawPoints. */
	public static void atlCheckRange(float[] values, int offset, int count) {
		if ((offset | count) < 0 || count > values.length - offset)
			throw new ArrayIndexOutOfBoundsException();
	}

	@Override
	public void drawLines(float[] pts, int offset, int count, Paint paint) {
		atlCheckRange(pts, offset, count);
		native_drawLines(handle, pts, offset, count, paint.getNativeInstance());
	}

	@Override
	public void drawPoint(float x, float y, Paint paint) {
		drawFilledPoint(x, y, paint, fillPaint(paint), inverse());
	}

	@Override
	public void drawPoints(float[] pts, int offset, int count, Paint paint) {
		atlCheckRange(pts, offset, count);
		Paint fill = fillPaint(paint);
		Matrix inverse = inverse();
		for (int i = offset; i + 1 < offset + count; i += 2)
			drawFilledPoint(pts[i], pts[i + 1], paint, fill, inverse);
	}

	private void drawFilledPoint(float x, float y, Paint paint, Paint fill, Matrix inverse) {
		float radius = paint.getStrokeWidth() / 2;
		if (radius == 0)
			drawDevicePixel(x, y, fill, inverse);
		else if (paint.getStrokeCap() == Paint.Cap.ROUND)
			drawCircle(x, y, radius, fill);
		else
			drawRect(x - radius, y - radius, x + radius, y + radius, fill);
	}

	private void drawDevicePixel(float x, float y, Paint fill, Matrix inverse) {
		if (inverse == null)
			return;
		float[] point = {x, y};
		state.matrix.mapPoints(point);
		float left = (float)Math.floor(point[0]), top = (float)Math.floor(point[1]);
		RectF pixel = new RectF(left, top, left + 1, top + 1);
		if (inverse.rectStaysRect()) {
			inverse.mapRect(pixel);
			drawRect(pixel, fill);
		} else {
			Path path = new Path();
			path.addRect(pixel, Path.Direction.CW);
			path.transform(inverse);
			drawPath(path, fill);
		}
	}

	private void drawBitmap(Bitmap bitmap, Rect src, float left, float top, float right, float bottom, Paint paint) {
		throwIfCannotDraw(bitmap);
		if (paint == null) {
			if (default_bitmap_paint == null) {
				Paint nearest = new Paint();
				nearest.setFilterBitmap(false);
				default_bitmap_paint = nearest;
			}
			paint = default_bitmap_paint;
		}
		if (src != null)
			native_drawBitmap(handle, bitmap.getNativeInstance(), left, top, right, bottom,
			                  true, src.left, src.top, src.right, src.bottom, paint.getNativeInstance());
		else
			native_drawBitmap(handle, bitmap.getNativeInstance(), left, top, right, bottom,
			                  false, 0, 0, 0, 0, paint.getNativeInstance());
	}

	@Override
	public void drawBitmap(Bitmap bitmap, Rect src, Rect dst, Paint paint) {
		drawBitmap(bitmap, src, dst.left, dst.top, dst.right, dst.bottom, paint);
	}

	@Override
	public void drawBitmap(Bitmap bitmap, Rect src, RectF dst, Paint paint) {
		drawBitmap(bitmap, src, dst.left, dst.top, dst.right, dst.bottom, paint);
	}

	@Override
	public void drawText(String text, float x, float y, Paint paint) {
		native_drawText(handle, Objects.requireNonNull(text), x, y, paint.getNativeInstance());
	}

	@Override
	public void atlDrawDrawable(Drawable drawable, int width, int height) {
		native_drawDrawable(handle, drawable.paintable, width, height);
	}

	@Override
	public void drawRenderNode(RenderNode node) {
		if (handle == 0)
			return;
		long gsk_node = node.getGskNode();
		if (gsk_node != 0)
			native_drawRenderNode(handle, gsk_node);
	}

	protected native void native_save(long canvas);
	protected native void native_saveLayer(long canvas, boolean has_bounds, float left, float top, float right, float bottom, int alpha, int blend_mode);
	protected native void native_restore(long canvas);
	protected native void native_translate(long canvas, float dx, float dy);
	protected native void native_scale(long canvas, float sx, float sy);
	protected native void native_rotate(long canvas, float degrees);
	protected native void native_concat(long canvas, long matrix);
	protected native void native_clipRect(long canvas, float left, float top, float right, float bottom, boolean difference);
	protected native void native_clipPath(long canvas, long path, boolean even_odd, boolean difference);
	protected native void native_drawRect(long canvas, float left, float top, float right, float bottom, long paint);
	protected native void native_drawRoundRect(long canvas, float left, float top, float right, float bottom, float rx, float ry, long paint);
	protected native void native_drawArc(long canvas, float left, float top, float right, float bottom, float start, float sweep, boolean use_center, long paint);
	protected native void native_drawLine(long canvas, float x0, float y0, float x1, float y1, long paint);
	protected native void native_drawLines(long canvas, float[] pts, int offset, int count, long paint);
	protected native void native_drawPath(long canvas, long path, boolean even_odd, long paint);
	protected native void native_drawBitmap(long canvas, long bitmap, float left, float top, float right, float bottom,
	                                        boolean has_src, int src_left, int src_top, int src_right, int src_bottom, long paint);
	protected native void native_drawText(long canvas, String text, float x, float y, long paint);
	protected native void native_drawDrawable(long canvas, long drawable, int width, int height);
	protected native void native_drawRenderNode(long canvas, long node);
}

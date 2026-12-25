/* Portions Copyright (C) 2007 The Android Open Source Project, from graphics/java/android/graphics/Picture.java
 * at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.graphics;

import android.atl.ATLCanvas;
import android.graphics.drawable.Drawable;
import android.view.DisplayListCanvas;
import android.view.RenderNode;
import java.util.ArrayList;
import java.util.Objects;
import java.util.List;

/** Canvas calls, kept with copies of their arguments and made again on the canvas it is drawn into. */
public class Picture {
	private interface Call {
		void replay(Canvas canvas);
	}

	private List<Call> calls = new ArrayList<Call>(); // never changed once recorded: copies share it
	private int width;
	private int height;
	private Recorder recorder;

	public Picture() {
	}

	public Picture(Picture src) {
		if (src == null)
			return;
		width = src.width;
		height = src.height;
		calls = src.recorder != null ? new ArrayList<Call>(src.calls) : src.calls;
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	public Canvas beginRecording(int width, int height) {
		if (recorder != null) {
			throw new IllegalStateException("Picture already recording, must call #endRecording()");
		}
		calls = new ArrayList<Call>();
		this.width = width;
		this.height = height;
		recorder = new Recorder(calls, width, height);
		return recorder;
	}

	public void endRecording() {
		if (recorder != null) {
			recorder.calls = null;
			recorder = null;
		}
	}

	public int getWidth() {
		return width;
	}

	public int getHeight() {
		return height;
	}

	public boolean requiresHardwareAcceleration() {
		return false;
	}

	public void draw(Canvas canvas) {
		endRecording();
		int count = canvas.save();
		for (Call call : calls)
			call.replay(canvas);
		canvas.restoreToCount(count);
	}

	/**
	 * Its superclass keeps the matrix, the clip and the saves. The calls that Canvas makes others of
	 * are recorded, so what is left to the replay's canvas draws for its matrix and clip.
	 */
	private static class Recorder extends DisplayListCanvas {
		List<Call> calls; // null once the recording has ended

		Recorder(List<Call> calls, int width, int height) {
			this.calls = calls;
			((Canvas)this).atlKeepState(width, height);
		}

		private void record(Call call) {
			if (calls != null)
				calls.add(call);
		}

		@Override
		public boolean isHardwareAccelerated() {
			return false;
		}

		@Override
		public void setBitmap(Bitmap bitmap) {
			throw new RuntimeException("Cannot call setBitmap on a picture canvas");
		}

		@Override
		public int save() {
			record(canvas -> canvas.save());
			return super.save();
		}

		@Override
		public int atlSaveLayer(RectF bounds, int alpha, int blend_mode) {
			RectF copy = bounds != null ? new RectF(bounds) : null;
			record(canvas -> canvas.atlSaveLayer(copy, alpha, blend_mode));
			return super.atlSaveLayer(bounds, alpha, blend_mode);
		}

		@Override
		public void restore() {
			super.restore(); // throws without a save
			record(canvas -> canvas.restore());
		}

		@Override
		public void translate(float dx, float dy) {
			record(canvas -> canvas.translate(dx, dy));
			super.translate(dx, dy);
		}

		@Override
		public void scale(float sx, float sy) {
			record(canvas -> canvas.scale(sx, sy));
			super.scale(sx, sy);
		}

		@Override
		public void rotate(float degrees) {
			record(canvas -> canvas.rotate(degrees));
			super.rotate(degrees);
		}

		@Override
		public void concat(Matrix matrix) {
			if (matrix == null)
				return;
			Matrix copy = new Matrix(matrix);
			record(canvas -> canvas.concat(copy));
			super.concat(matrix);
		}

		@Override
		public boolean clipRect(float left, float top, float right, float bottom) {
			return clipRect(left, top, right, bottom, Region.Op.INTERSECT);
		}

		@Override
		public boolean clipRect(float left, float top, float right, float bottom, Region.Op op) {
			record(canvas -> canvas.clipRect(left, top, right, bottom, op));
			return super.clipRect(left, top, right, bottom, op);
		}

		@Override
		public boolean clipPath(Path path) {
			return clipPath(path, Region.Op.INTERSECT);
		}

		@Override
		public boolean clipPath(Path path, Region.Op op) {
			Path copy = new Path(path);
			record(canvas -> canvas.clipPath(copy, op));
			return super.clipPath(path, op);
		}

		@Override
		public void drawPaint(Paint paint) {
			Paint copy = Paint.atlSnapshot(paint);
			record(canvas -> canvas.drawPaint(copy));
		}

		@Override
		public void drawPoint(float x, float y, Paint paint) {
			Paint copy = Paint.atlSnapshot(paint);
			record(canvas -> canvas.drawPoint(x, y, copy));
		}

		@Override
		public void drawPoints(float[] pts, int offset, int count, Paint paint) {
			float[] points = copyRange(pts, offset, count);
			Paint copy = Paint.atlSnapshot(paint);
			record(canvas -> canvas.drawPoints(points, 0, points.length, copy));
		}

		@Override
		public void drawLine(float startX, float startY, float stopX, float stopY, Paint paint) {
			Paint copy = Paint.atlSnapshot(paint);
			record(canvas -> canvas.drawLine(startX, startY, stopX, stopY, copy));
		}

		@Override
		public void drawLines(float[] pts, int offset, int count, Paint paint) {
			float[] points = copyRange(pts, offset, count);
			Paint copy = Paint.atlSnapshot(paint);
			record(canvas -> canvas.drawLines(points, 0, points.length, copy));
		}

		private static float[] copyRange(float[] pts, int offset, int count) {
			ATLCanvas.atlCheckRange(pts, offset, count);
			float[] points = new float[count];
			System.arraycopy(pts, offset, points, 0, count);
			return points;
		}

		@Override
		public void drawRect(float left, float top, float right, float bottom, Paint paint) {
			Paint copy = Paint.atlSnapshot(paint);
			record(canvas -> canvas.drawRect(left, top, right, bottom, copy));
		}

		@Override
		public void drawRoundRect(float left, float top, float right, float bottom, float rx, float ry, Paint paint) {
			Paint copy = Paint.atlSnapshot(paint);
			record(canvas -> canvas.drawRoundRect(left, top, right, bottom, rx, ry, copy));
		}

		@Override
		public void drawOval(float left, float top, float right, float bottom, Paint paint) {
			Paint copy = Paint.atlSnapshot(paint);
			record(canvas -> canvas.drawOval(left, top, right, bottom, copy));
		}

		@Override
		public void drawCircle(float cx, float cy, float radius, Paint paint) {
			Paint copy = Paint.atlSnapshot(paint);
			record(canvas -> canvas.drawCircle(cx, cy, radius, copy));
		}

		@Override
		public void drawArc(float left, float top, float right, float bottom, float startAngle, float sweepAngle, boolean useCenter, Paint paint) {
			Paint copy = Paint.atlSnapshot(paint);
			record(canvas -> canvas.drawArc(left, top, right, bottom, startAngle, sweepAngle, useCenter, copy));
		}

		@Override
		public void drawPath(Path path, Paint paint) {
			Path path_copy = new Path(path);
			Paint copy = Paint.atlSnapshot(paint);
			record(canvas -> canvas.drawPath(path_copy, copy));
		}

		@Override
		public void drawBitmap(Bitmap bitmap, Rect src, RectF dst, Paint paint) {
			throwIfCannotDraw(bitmap);
			Bitmap pixels = bitmap.isMutable() ? bitmap.copy(bitmap.getConfig(), false) : bitmap;
			Rect src_copy = src != null ? new Rect(src) : null;
			RectF dst_copy = new RectF(dst);
			Paint copy = Paint.atlSnapshot(paint);
			record(canvas -> canvas.drawBitmap(pixels, src_copy, dst_copy, copy));
		}

		@Override
		public void drawBitmap(Bitmap bitmap, Rect src, Rect dst, Paint paint) {
			drawBitmap(bitmap, src, new RectF(dst), paint);
		}

		@Override
		void drawOwnBitmap(Bitmap bitmap, float x, float y, Paint paint) {
			drawBitmap(bitmap, x, y, paint);
		}

		@Override
		public void drawText(String text, float x, float y, Paint paint) {
			Objects.requireNonNull(text);
			Paint copy = Paint.atlSnapshot(paint);
			record(canvas -> canvas.drawText(text, x, y, copy));
		}

		@Override
		public void atlDrawDrawable(Drawable drawable, int width, int height) {
			record(canvas -> canvas.atlDrawDrawable(drawable, width, height));
		}

		@Override
		public void drawRenderNode(RenderNode node) {
			record(canvas -> {
				if (canvas instanceof DisplayListCanvas)
					((DisplayListCanvas)canvas).drawRenderNode(node);
			});
		}
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.appcode.graphics;

import android.atl.ATLCanvas;
import android.atl.ATLTestHooks;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

import junit.framework.Assert;

/* What a view's recording draws, read back: the canvas's px as a layer shows them at `scale` px per point. */
public final class ViewDraw {
	private static final int TOLERANCE = 3; // per channel: gsk renders on the GPU
	private static final int WHITE = 0xffffffff, RED = 0xffff0000;

	public interface Draw {
		void draw(Canvas canvas);
	}

	private ViewDraw() {}

	public static Paint paint(int color) {
		Paint paint = new Paint();
		paint.setColor(color);
		return paint;
	}

	// on the main thread
	public static Bitmap drawn(int width, int height, float scale, Draw draw) {
		ATLCanvas canvas = ATLTestHooks.newViewCanvas(width, height);
		draw.draw(canvas);
		Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
		Assert.assertTrue("the backend draws no view at scale " + scale, ATLTestHooks.drawViewCanvas(canvas, bitmap, scale));
		return bitmap;
	}

	public static void assertPixel(String what, int want, Bitmap bitmap, int x, int y) {
		int got = bitmap.getPixel(x, y);
		for (int shift = 0; shift <= 24; shift += 8) {
			if (Math.abs((got >> shift & 0xff) - (want >> shift & 0xff)) > TOLERANCE)
				Assert.fail(String.format("%s at %d,%d: #%08x, want #%08x", what, x, y, got, want));
		}
	}

	/* A clip's edge, a stroke and a hairline are on whole device pixels at any scale, and a text's ink fills its glyph
	 * box. */
	public static void checkScale(float scale) {
		Paint ink = paint(0xff000000);
		ink.setTextSize(24);
		Rect box = new Rect();
		ink.getTextBounds("Dine", 0, 4, box);
		box.offset(4, 58);
		Bitmap bitmap = drawn(96, 64, scale, canvas -> {
			canvas.drawRect(0, 0, 96, 64, paint(WHITE));
			canvas.save();
			canvas.clipRect(0, 0, 46, 12);
			canvas.drawRect(0, 0, 96, 12, paint(RED));
			canvas.restore();
			Paint stroke = paint(RED);
			stroke.setStrokeWidth(4);
			canvas.drawLine(2, 18, 40, 18, stroke);
			canvas.drawLine(2, 22.5f, 40, 22.5f, paint(RED));
			canvas.drawText("Dine", 4, 58, ink);
		});
		assertPixel("in the clip", RED, bitmap, 45, 6);
		assertPixel("outside the clip", WHITE, bitmap, 46, 6);
		assertPixel("the stroke's top", RED, bitmap, 20, 16);
		assertPixel("the stroke's bottom", RED, bitmap, 20, 19);
		assertPixel("above the stroke", WHITE, bitmap, 20, 15);
		assertPixel("below the stroke", WHITE, bitmap, 20, 20);
		assertPixel("the hairline", RED, bitmap, 20, 22);
		assertPixel("above the hairline", WHITE, bitmap, 20, 21);
		assertPixel("below the hairline", WHITE, bitmap, 20, 23);
		assertPixel("the background", WHITE, bitmap, 92, 62);
		Rect drawn = new Rect(96, 64, -1, -1);
		for (int y = 28; y < 64; y++) {
			for (int x = 0; x < 96; x++) {
				int pixel = bitmap.getPixel(x, y);
				if (pixel != WHITE && pixel >>> 24 != 0)
					drawn.set(Math.min(drawn.left, x), Math.min(drawn.top, y), Math.max(drawn.right, x + 1), Math.max(drawn.bottom, y + 1));
			}
		}
		/* 10 px: a line is laid out in points, so another scale changes its advances (5 px of 50 at scale 1 on the
		 * phone). A text drawn at a third of its size is off by 34 px at the right and 12 at the top. */
		String ends = "ink " + drawn.toShortString() + ", box " + box.toShortString();
		Assert.assertTrue(ends, drawn.right > 0 && Math.abs(drawn.left - box.left) <= 10 && Math.abs(drawn.top - box.top) <= 10
		                            && Math.abs(drawn.right - box.right) <= 10 && Math.abs(drawn.bottom - box.bottom) <= 10);
	}
}

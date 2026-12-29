// SPDX-License-Identifier: MIT
package dev.dine.appcode.graphics;

import android.atl.ATLCanvas;
import android.atl.ATLTestHooks;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Picture;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.Shader;

public class CanvasTest extends android.test.InstrumentationTestCase {
	// AdaptiveIconDrawable makes one: it draws nowhere but keeps its state
	public void testCanvasWithoutBitmap() {
		Canvas canvas = new Canvas();
		assertEquals(1, canvas.save());
		canvas.scale(2, 3);
		canvas.translate(2, 3);
		canvas.drawRect(0, 0, 4, 4, new Paint());
		canvas.drawText("x", 0, 0, new Paint());
		Matrix expected = new Matrix();
		expected.setScale(2, 3);
		expected.preTranslate(2, 3);
		assertEquals(expected, canvas.getMatrix());
		assertEquals(2, canvas.getSaveCount());
		canvas.restore();
		assertEquals(1, canvas.getSaveCount());
	}

	// Android's clipRect: whether any clip is left
	public void testClipRectReturnsWhetherTheClipIsEmpty() {
		ATLCanvas canvas = new ATLCanvas(0, 100, 50); // a view's draw canvas
		assertEquals(new Rect(0, 0, 100, 50), canvas.getClipBounds());
		assertTrue(canvas.clipRect(10, 10, 60, 40));
		assertEquals(new Rect(10, 10, 60, 40), canvas.getClipBounds());
		canvas.save();
		canvas.translate(50, 0);
		assertEquals(new Rect(-40, 10, 10, 40), canvas.getClipBounds());
		assertFalse(canvas.clipRect(20, 0, 30, 50));
		assertTrue(canvas.getClipBounds().isEmpty());
		canvas.restore();
		assertEquals(new Rect(10, 10, 60, 40), canvas.getClipBounds());
		assertFalse(canvas.clipRect(0, 0, 100, 50, Region.Op.DIFFERENCE));
	}

	// AOSP: the size of what the canvas draws into: a view's, a bitmap's, a Picture's
	public void testGetWidthAndHeight() {
		ATLCanvas view = new ATLCanvas(0, 100, 50);
		assertEquals(100, view.getWidth());
		assertEquals(50, view.getHeight());
		view.atlReset(30, 20);
		assertEquals(30, view.getWidth());
		assertEquals(20, view.getHeight());
		Canvas canvas = new Canvas(Bitmap.createBitmap(7, 9, Bitmap.Config.ARGB_8888));
		assertEquals(7, canvas.getWidth());
		assertEquals(9, canvas.getHeight());
		canvas.setBitmap(Bitmap.createBitmap(3, 4, Bitmap.Config.ARGB_8888));
		assertEquals(3, canvas.getWidth());
		assertEquals(4, canvas.getHeight());
		Canvas recording = new Picture().beginRecording(11, 12);
		assertEquals(11, recording.getWidth());
		assertEquals(12, recording.getHeight());
	}

	public void testCanvasWithoutBitmapClipsEverything() {
		Canvas canvas = new Canvas();
		assertFalse(canvas.clipRect(0, 0, 10, 10));
		assertFalse(canvas.getClipBounds(new Rect()));
	}

	// a DIFFERENCE by a shape that isn't exactly a rect leaves the bounds
	public void testDifferenceKeepsTheBounds() {
		ATLCanvas canvas = new ATLCanvas(0, 100, 50);
		Path circle = new Path();
		circle.addCircle(200, 200, 10, Path.Direction.CW);
		assertTrue(canvas.clipPath(circle, Region.Op.DIFFERENCE));
		assertEquals(new Rect(0, 0, 100, 50), canvas.getClipBounds());
	}

	// setBitmap starts over at the new bitmap's size: no saves, no clip, no matrix
	public void testSetBitmapResetsTheState() {
		Canvas canvas = new Canvas(Bitmap.createBitmap(10, 6, Bitmap.Config.ARGB_8888));
		assertEquals(new Rect(0, 0, 10, 6), canvas.getClipBounds());
		canvas.save();
		canvas.translate(3, 2);
		canvas.clipRect(1, 1, 4, 4);
		canvas.save();
		assertEquals(3, canvas.getSaveCount());
		canvas.setBitmap(Bitmap.createBitmap(20, 12, Bitmap.Config.ARGB_8888));
		assertEquals(1, canvas.getSaveCount());
		assertTrue(canvas.getMatrix().isIdentity());
		assertEquals(new Rect(0, 0, 20, 12), canvas.getClipBounds());
		canvas.setBitmap(null);
		assertFalse(canvas.getClipBounds(new Rect()));
	}

	// a DIFFERENCE only empties the bounds when its shape is exactly a rect in device space that covers them
	public void testDifferenceEmptiesTheBoundsOnlyForACoveringRect() {
		ATLCanvas covered = new ATLCanvas(0, 100, 50);
		assertFalse(covered.clipRect(-10, -10, 110, 60, Region.Op.DIFFERENCE));
		assertTrue(covered.getClipBounds().isEmpty());
		ATLCanvas circle = new ATLCanvas(0, 100, 50);
		Path round = new Path();
		round.addCircle(50, 25, 200, Path.Direction.CW); // covers the bounds, but isn't a rect
		assertTrue(circle.clipPath(round, Region.Op.DIFFERENCE));
		assertEquals(new Rect(0, 0, 100, 50), circle.getClipBounds());
		ATLCanvas turned = new ATLCanvas(0, 100, 50);
		turned.rotate(45);
		assertTrue(turned.clipRect(-500, -500, 500, 500, Region.Op.DIFFERENCE)); // a rect, but not under this matrix
		assertFalse(turned.getClipBounds().isEmpty());
	}

	private static int strokedArcPixel(float sweep, int x, int y) {
		Bitmap bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
		Paint stroke = new Paint();
		stroke.setStyle(Paint.Style.STROKE);
		stroke.setStrokeWidth(2);
		stroke.setColor(0xff00ff00);
		new Canvas(bitmap).drawArc(2, 2, 14, 14, 0, sweep, true, stroke);
		return bitmap.getPixel(x, y);
	}

	// SkRRect sorts its rect
	public void testAnInvertedRoundRectDraws() {
		Bitmap bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
		Paint fill = new Paint();
		fill.setColor(0xff00ff00);
		new Canvas(bitmap).drawRoundRect(14, 14, 2, 2, 4, 4, fill);
		assertEquals(0xff00ff00, bitmap.getPixel(8, 8));
		assertEquals("the corner is cut", 0, bitmap.getPixel(2, 2));
	}

	// SkCanvas::drawCircle draws nothing for a radius of 0 or less
	public void testACircleOfNoRadiusDrawsNothing() {
		Paint fill = new Paint();
		fill.setColor(0xff00ff00);
		for (float radius : new float[] {-4, 0}) {
			Bitmap bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
			new Canvas(bitmap).drawCircle(8, 8, radius, fill);
			assertEquals("radius " + radius, 0, bitmap.getPixel(8, 8));
			assertEquals("radius " + radius, 0, bitmap.getPixel(5, 5));
		}
		Bitmap bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
		new Canvas(bitmap).drawCircle(8, 8, 4, fill);
		assertEquals(0xff00ff00, bitmap.getPixel(8, 8));
	}

	// SkCanvas::drawOval sorts its rect, as SkRRect does
	public void testAnInvertedOvalDrawsTheOval() {
		Bitmap bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
		Paint fill = new Paint();
		fill.setColor(0xff00ff00);
		new Canvas(bitmap).drawOval(14, 14, 2, 2, fill);
		assertEquals(0xff00ff00, bitmap.getPixel(8, 8));
		assertEquals("the corner is cut", 0, bitmap.getPixel(2, 2));
	}

	public void testAnInvertedOvalRectFDrawsTheOval() {
		Bitmap bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
		Paint fill = new Paint();
		fill.setColor(0xff00ff00);
		new Canvas(bitmap).drawOval(new RectF(14, 14, 2, 2), fill);
		assertEquals(0xff00ff00, bitmap.getPixel(8, 8));
		assertEquals("the corner is cut", 0, bitmap.getPixel(2, 2));
	}

	public void testDrawARGBFillsTheClip() {
		Bitmap bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		Canvas canvas = new Canvas(bitmap);
		canvas.clipRect(0, 0, 2, 4);
		canvas.drawARGB(255, 10, 20, 30);
		assertEquals(0xff0a141e, bitmap.getPixel(1, 2));
		assertEquals(0, bitmap.getPixel(3, 2));
	}

	private static Paint pointPaint(float width, Paint.Cap cap) {
		Paint paint = new Paint();
		paint.setColor(0xffff0000);
		paint.setStrokeWidth(width);
		paint.setStrokeCap(cap);
		return paint;
	}

	// Skia's point: a hairline is one device pixel, else a square of the stroke width, or a circle with a round cap
	public void testAHairlinePointIsOneDevicePixel() {
		Bitmap bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
		Canvas canvas = new Canvas(bitmap);
		canvas.drawPoint(5.5f, 6.5f, pointPaint(0, Paint.Cap.BUTT));
		assertEquals(0xffff0000, bitmap.getPixel(5, 6));
		for (int[] at : new int[][] {{4, 6}, {6, 6}, {5, 5}, {5, 7}})
			assertEquals(at[0] + "," + at[1], 0, bitmap.getPixel(at[0], at[1]));
		Bitmap scaled = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
		canvas = new Canvas(scaled);
		canvas.scale(3, 3);
		canvas.drawPoint(2, 2, pointPaint(0, Paint.Cap.BUTT)); // device 6, 6
		assertEquals(0xffff0000, scaled.getPixel(6, 6));
		for (int[] at : new int[][] {{5, 6}, {7, 6}, {6, 5}, {6, 7}})
			assertEquals(at[0] + "," + at[1], 0, scaled.getPixel(at[0], at[1]));
	}

	public void testAWidePointIsASquareOrACircle() {
		for (Paint.Cap cap : new Paint.Cap[] {Paint.Cap.BUTT, Paint.Cap.SQUARE}) {
			Bitmap bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
			new Canvas(bitmap).drawPoint(8, 8, pointPaint(4, cap));
			for (int[] at : new int[][] {{6, 6}, {9, 9}, {6, 9}, {9, 6}})
				assertEquals(cap + " " + at[0] + "," + at[1], 0xffff0000, bitmap.getPixel(at[0], at[1]));
			for (int[] at : new int[][] {{5, 8}, {10, 8}, {8, 5}, {8, 10}})
				assertEquals(cap + " " + at[0] + "," + at[1], 0, bitmap.getPixel(at[0], at[1]));
		}
		Bitmap round = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
		new Canvas(round).drawPoint(8, 8, pointPaint(8, Paint.Cap.ROUND));
		assertEquals(0xffff0000, round.getPixel(8, 8));
		assertEquals(0xffff0000, round.getPixel(6, 6));
		assertEquals("a circle has no corner", 0, round.getPixel(4, 4));
	}

	public void testDrawPointsTakesAnOffsetAndACountOfValues() {
		float[] pts = {2.5f, 2.5f, 5.5f, 5.5f, 9.5f, 9.5f, 12.5f, 12.5f};
		Paint paint = pointPaint(0, Paint.Cap.BUTT);
		Bitmap bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
		new Canvas(bitmap).drawPoints(pts, 2, 4, paint);
		assertEquals(0, bitmap.getPixel(2, 2));
		assertEquals(0xffff0000, bitmap.getPixel(5, 5));
		assertEquals(0xffff0000, bitmap.getPixel(9, 9));
		assertEquals(0, bitmap.getPixel(12, 12));
		Bitmap all = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
		new Canvas(all).drawPoints(pts, paint);
		assertEquals(0xffff0000, all.getPixel(2, 2));
		assertEquals(0xffff0000, all.getPixel(12, 12));
		try {
			new Canvas(all).drawPoints(pts, 4, 8, paint);
			fail("past the array");
		} catch (ArrayIndexOutOfBoundsException expected) {
		}
	}

	public void testDrawLinesChecksItsRange() {
		Canvas canvas = new Canvas(Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888));
		Paint paint = new Paint();
		float[] points = new float[8];
		canvas.drawLines(points, 0, 8, paint);
		canvas.drawLines(points, 4, 4, paint);
		canvas.drawLines(points, 8, 0, paint);
		int[][] bad = {{-4, 8}, {0, -4}, {-4, -4}, {4, 8}, {0, 12}, {Integer.MAX_VALUE, 8}};
		for (int[] range : bad) {
			try {
				canvas.drawLines(points, range[0], range[1], paint);
				fail("offset " + range[0] + ", count " + range[1]);
			} catch (ArrayIndexOutOfBoundsException expected) {
			}
		}
		Canvas recording = new Picture().beginRecording(16, 16);
		try {
			recording.drawLines(points, -4, 8, paint);
			fail("a recording's range");
		} catch (ArrayIndexOutOfBoundsException expected) {
		}
	}

	// a sweep of 360 degrees or more is the whole oval: no line to the center, as SkCanvas::drawArc
	public void testFullSweepArcIsTheOval() {
		assertTrue("a wedge strokes its radius", strokedArcPixel(350, 11, 8) != 0);
		for (float sweep : new float[] {360, -360, 400}) {
			assertEquals("radius, sweep " + sweep, 0, strokedArcPixel(sweep, 11, 8));
			assertTrue("rim, sweep " + sweep, strokedArcPixel(sweep, 13, 8) != 0);
		}
	}

	// AOSP's clipOut*: a DIFFERENCE, which keeps the bounds unless its rect covers them
	public void testClipOutRectKeepsTheBounds() {
		Rect full = new Rect(0, 0, 100, 50);
		Canvas ints = new Canvas(Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888));
		assertTrue(ints.clipOutRect(10, 10, 20, 20));
		assertEquals(full, ints.getClipBounds());
		assertFalse(ints.clipOutRect(-10, -10, 110, 60));
		assertTrue(ints.getClipBounds().isEmpty());
		Canvas floats = new Canvas(Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888));
		assertTrue(floats.clipOutRect(10f, 10f, 20f, 20f));
		assertEquals(full, floats.getClipBounds());
		Canvas rect = new Canvas(Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888));
		assertTrue(rect.clipOutRect(new Rect(10, 10, 20, 20)));
		assertEquals(full, rect.getClipBounds());
		Canvas rectF = new Canvas(Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888));
		assertTrue(rectF.clipOutRect(new RectF(10, 10, 20, 20)));
		assertEquals(full, rectF.getClipBounds());
	}

	public void testClipOutPathKeepsTheBounds() {
		Canvas canvas = new Canvas(Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888));
		Path circle = new Path();
		circle.addCircle(50, 25, 5, Path.Direction.CW);
		assertTrue(canvas.clipOutPath(circle));
		assertEquals(new Rect(0, 0, 100, 50), canvas.getClipBounds());
	}

	private static void assertHole(Bitmap bitmap) {
		assertEquals(0, bitmap.getPixel(10, 10));
		assertEquals(0xff0000ff, bitmap.getPixel(1, 1));
		assertEquals(0xff0000ff, bitmap.getPixel(18, 18));
	}

	public void testClipOutRectLeavesAHole() {
		Bitmap bitmap = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888);
		Canvas canvas = new Canvas(bitmap);
		canvas.clipOutRect(5, 5, 15, 15);
		canvas.drawColor(0xff0000ff);
		assertHole(bitmap);
	}

	// Picture's recorder takes them through its clipRect and clipPath with an op
	public void testRecordedClipOutLeavesAHole() {
		Picture picture = new Picture();
		Canvas recording = picture.beginRecording(20, 20);
		Path square = new Path();
		square.addRect(5, 5, 15, 15, Path.Direction.CW);
		recording.clipOutPath(square);
		recording.drawColor(0xff0000ff);
		picture.endRecording();
		Bitmap bitmap = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888);
		picture.draw(new Canvas(bitmap));
		assertHole(bitmap);
	}

	private static Paint color(int color) {
		Paint paint = new Paint();
		paint.setColor(color);
		return paint;
	}

	interface Drawing {
		void draw(Canvas canvas);
	}

	private static Bitmap drawn(int width, int height, Drawing drawing) {
		Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
		drawing.draw(new Canvas(bitmap));
		return bitmap;
	}

	/* As drawn(), but as a view draws, for the backend that can draw one here (gsk); else null. */
	private Bitmap drawnInAView(final int width, final int height, final Drawing drawing) {
		final Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
		final boolean[] works = new boolean[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				ATLCanvas canvas = ATLTestHooks.newViewCanvas(width, height);
				drawing.draw(canvas);
				works[0] = ATLTestHooks.drawViewCanvas(canvas, bitmap);
			}
		});
		return works[0] ? bitmap : null;
	}

	public void testSetMatrixOfNullIsTheIdentity() {
		Canvas canvas = new Canvas(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888));
		canvas.translate(3, 3);
		canvas.setMatrix(null);
		assertTrue(canvas.getMatrix().isIdentity());
	}

	public void testQuickReject() {
		Canvas canvas = new Canvas(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888));
		assertFalse(canvas.quickReject(5, 5, 20, 20, Canvas.EdgeType.BW));
		assertTrue(canvas.quickReject(10, 0, 20, 20, Canvas.EdgeType.BW));
		canvas.translate(-10, 0);
		assertFalse(canvas.quickReject(new RectF(10, 0, 20, 20), Canvas.EdgeType.AA));
		canvas.clipRect(0, 0, 12, 10);
		assertTrue(canvas.quickReject(new RectF(12, 0, 20, 20), Canvas.EdgeType.AA));
		Path path = new Path();
		path.addRect(11, 1, 20, 20, Path.Direction.CW);
		assertFalse(canvas.quickReject(path, Canvas.EdgeType.BW));
	}

	public void testInverseFillsCoverTheOutside() {
		final Path path = new Path();
		path.addRect(2, 2, 6, 6, Path.Direction.CW);
		path.setFillType(Path.FillType.INVERSE_WINDING);
		Bitmap filled = drawn(8, 8, new Drawing() {
			public void draw(Canvas canvas) {
				canvas.drawPath(path, color(0xffff0000));
			}
		});
		Bitmap clipped = drawn(8, 8, new Drawing() {
			public void draw(Canvas canvas) {
				canvas.clipPath(path);
				canvas.drawColor(0xffff0000);
			}
		});
		for (Bitmap bitmap : new Bitmap[] {filled, clipped}) {
			assertEquals(0xffff0000, bitmap.getPixel(1, 1));
			assertEquals(0, bitmap.getPixel(4, 4));
			assertEquals(0xffff0000, bitmap.getPixel(7, 7));
		}
	}

	public void testDrawBitmapOfColors() {
		final int[] colors = {0, 0xffff0000, 0xff00ff00, 0, 0xff0000ff, 0x00123456};
		Drawing drawing = new Drawing() {
			public void draw(Canvas canvas) {
				canvas.drawBitmap(colors, 1, 3, 1f, 0f, 2, 2, true, null);
			}
		};
		Bitmap bitmap = drawn(4, 3, drawing);
		assertEquals(0, bitmap.getPixel(0, 0));
		assertEquals(0xffff0000, bitmap.getPixel(1, 0));
		assertEquals(0xff00ff00, bitmap.getPixel(2, 0));
		assertEquals(0xff0000ff, bitmap.getPixel(1, 1));
		assertEquals(0, bitmap.getPixel(2, 1));
	}

	public void testDrawBitmapFromPartlyOutsideIt() {
		final Bitmap red = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
		red.eraseColor(0xffff0000);
		Drawing drawing = new Drawing() {
			public void draw(Canvas canvas) {
				canvas.drawBitmap(red, new Rect(-1, 0, 3, 2), new Rect(1, 1, 9, 5), null);
				canvas.drawBitmap(red, new Rect(2, 0, 4, 2), new Rect(0, 6, 9, 8), null);
			}
		};
		for (Bitmap bitmap : new Bitmap[] {drawn(10, 8, drawing), drawnInAView(10, 8, drawing)}) {
			if (bitmap == null)
				continue;
			for (int y = 0; y < 8; y++)
				for (int x = 0; x < 10; x++)
					assertEquals(x + "," + y, x >= 3 && x < 7 && y >= 1 && y < 5 ? 0xffff0000 : 0, bitmap.getPixel(x, y));
		}
	}

	public void testDrawBitmapIntoATinyRectLeavesTheCanvasUsable() {
		final Bitmap red = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
		red.eraseColor(0xffff0000);
		Drawing drawing = new Drawing() {
			public void draw(Canvas canvas) {
				canvas.drawBitmap(red, null, new RectF(0, 0, Float.MIN_VALUE, 8), null);
				canvas.drawBitmap(red, null, new RectF(0, 0, 8, Float.MIN_VALUE), null);
				canvas.drawBitmap(red, null, new RectF(2, 2, 6, 6), null);
			}
		};
		for (Bitmap bitmap : new Bitmap[] {drawn(8, 8, drawing), drawnInAView(8, 8, drawing)}) {
			if (bitmap == null)
				continue;
			assertEquals(0xffff0000, bitmap.getPixel(4, 4));
			assertEquals(0, bitmap.getPixel(7, 7));
		}
	}

	// a mode that erases does so only where the bitmap paints
	public void testDrawBitmapInModeSrcFromPartlyOutsideIt() {
		for (final Bitmap.Config config : new Bitmap.Config[] {Bitmap.Config.ARGB_8888, Bitmap.Config.ALPHA_8}) {
			final Bitmap source = Bitmap.createBitmap(2, 2, config);
			source.eraseColor(0xffff0000);
			Drawing drawing = new Drawing() {
				public void draw(Canvas canvas) {
					canvas.drawColor(0xff0000ff);
					Paint paint = new Paint();
					paint.setColor(0xffff0000);
					paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC));
					canvas.drawBitmap(source, new Rect(-1, 0, 3, 2), new Rect(1, 1, 9, 5), paint);
					canvas.drawBitmap(source, new Rect(2, 0, 4, 2), new Rect(0, 6, 9, 8), paint);
				}
			};
			for (Bitmap bitmap : new Bitmap[] {drawn(10, 8, drawing), drawnInAView(10, 8, drawing)}) {
				if (bitmap == null)
					continue;
				for (int y = 0; y < 8; y++)
					for (int x = 0; x < 10; x++)
						assertEquals(config + " " + x + "," + y, x >= 3 && x < 7 && y >= 1 && y < 5 ? 0xffff0000 : 0xff0000ff, bitmap.getPixel(x, y));
			}
		}
	}

	// a filter draws through a group, which must not thin the edges again
	public void testDrawBitmapBetweenPixels() {
		final Bitmap red = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
		red.eraseColor(0xffff0000);
		final Paint filtered = new Paint();
		filtered.setColorFilter(new PorterDuffColorFilter(0xff0000ff, PorterDuff.Mode.SRC_IN));
		for (final Paint paint : new Paint[] {null, filtered}) {
			Bitmap bitmap = drawn(4, 4, new Drawing() {
				public void draw(Canvas canvas) {
					canvas.drawBitmap(red, null, new RectF(0.5f, 0, 3, 4), paint);
				}
			});
			assertEquals(0x80, bitmap.getPixel(0, 1) >>> 24, 2);
			assertEquals(0xff, bitmap.getPixel(1, 1) >>> 24);
			assertEquals(0, bitmap.getPixel(3, 1));
		}
	}

	// ATL-123: SkPaint covers the union of the two once
	public void testFillAndStrokeCoversOnce() {
		Drawing drawing = new Drawing() {
			public void draw(Canvas canvas) {
				Paint paint = new Paint();
				paint.setShader(new LinearGradient(0, 0, 20, 0, 0xffff0000, 0xffff0000, Shader.TileMode.CLAMP));
				paint.setAlpha(0x80);
				paint.setStyle(Paint.Style.FILL_AND_STROKE);
				paint.setStrokeWidth(6);
				canvas.drawRect(5, 5, 15, 15, paint);
			}
		};
		for (Bitmap bitmap : new Bitmap[] {drawn(20, 20, drawing), drawnInAView(20, 20, drawing)}) {
			if (bitmap == null)
				continue;
			assertEquals("fill", 0x80, bitmap.getPixel(10, 10) >>> 24, 2);
			assertEquals("under the stroke", 0x80, bitmap.getPixel(6, 10) >>> 24, 2);
			assertEquals("stroke", 0x80, bitmap.getPixel(3, 10) >>> 24, 2);
			assertEquals(0, bitmap.getPixel(1, 10));
		}
	}

	public void testClipsAndLayersEndWithTheirRestore() {
		Drawing drawing = new Drawing() {
			public void draw(Canvas canvas) {
				Path circle = new Path();
				circle.addCircle(10, 10, 6, Path.Direction.CW);
				canvas.save();
				canvas.clipPath(circle);
				canvas.clipOutRect(8, 8, 12, 12);
				canvas.saveLayerAlpha(null, 0x80);
				canvas.translate(100, 0);
				canvas.drawColor(0xffff0000);
				canvas.restore();
				canvas.restore();
				canvas.drawRect(0, 0, 2, 2, color(0xff0000ff));
			}
		};
		for (Bitmap bitmap : new Bitmap[] {drawn(20, 20, drawing), drawnInAView(20, 20, drawing)}) {
			if (bitmap == null)
				continue;
			assertEquals("in the circle", 0x80, bitmap.getPixel(6, 10) >>> 24, 2);
			assertEquals("cut out", 0, bitmap.getPixel(10, 10));
			assertEquals("outside the circle", 0, bitmap.getPixel(18, 18));
			assertEquals("after the restore", 0xff0000ff, bitmap.getPixel(1, 1));
		}
	}

	public void testClearInsideAPathClipKeepsTheOutside() {
		Drawing drawing = new Drawing() {
			public void draw(Canvas canvas) {
				canvas.drawColor(0xff0000ff);
				Path circle = new Path();
				circle.addCircle(10, 10, 5, Path.Direction.CW);
				canvas.clipPath(circle);
				canvas.drawColor(0, PorterDuff.Mode.CLEAR);
			}
		};
		for (Bitmap bitmap : new Bitmap[] {drawn(20, 20, drawing), drawnInAView(20, 20, drawing)}) {
			if (bitmap == null)
				continue;
			assertEquals(0, bitmap.getPixel(10, 10));
			assertEquals("in the clip's box", 0xff0000ff, bitmap.getPixel(5, 5));
		}
	}

	// headless draws no text into bitmaps
	public void testTextOnAPathFollowsIt() {
		final Path down = new Path();
		down.moveTo(20, 0);
		down.lineTo(20, 100);
		Bitmap bitmap = drawn(60, 100, new Drawing() {
			public void draw(Canvas canvas) {
				Paint paint = color(0xffff0000);
				paint.setTextSize(20);
				canvas.drawTextOnPath("MMMM", down, 0, 0, paint);
			}
		});
		int right = 0, bottom = 0; // the glyphs stand to the right of a path that goes down
		for (int y = 0; y < 100; y++) {
			for (int x = 0; x < 60; x++) {
				if (bitmap.getPixel(x, y) >>> 24 > 0x80) {
					right = Math.max(right, x);
					bottom = Math.max(bottom, y);
				}
			}
		}
		assertTrue("right " + right, right > 28 && right < 45);
		assertTrue("bottom " + bottom, bottom > 50);
	}

	public void testNullTextIsRefused() {
		Canvas bitmap = new Canvas(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888));
		for (Canvas canvas : new Canvas[] {bitmap, new Picture().beginRecording(4, 4)}) {
			try {
				canvas.drawText((String)null, 0, 0, new Paint());
				fail();
			} catch (NullPointerException e) {
			}
		}
	}

	public void testAPathInATranslucentGradient() {
		Drawing drawing = new Drawing() {
			public void draw(Canvas canvas) {
				Paint paint = new Paint();
				paint.setAlpha(0x80);
				paint.setShader(new LinearGradient(0, 0, 40, 0, 0xffff0000, 0x80ff0000, Shader.TileMode.CLAMP));
				Path rings = new Path();
				rings.addCircle(10, 10, 8, Path.Direction.CW);
				rings.addCircle(10, 10, 3, Path.Direction.CW);
				rings.setFillType(Path.FillType.EVEN_ODD);
				canvas.drawPath(rings, paint);
				Path line = new Path();
				line.moveTo(22, 10);
				line.lineTo(38, 10);
				paint.setStyle(Paint.Style.STROKE);
				paint.setStrokeWidth(4);
				canvas.drawPath(line, paint);
			}
		};
		for (Bitmap bitmap : new Bitmap[] {drawn(40, 20, drawing), drawnInAView(40, 20, drawing)}) {
			if (bitmap == null)
				continue;
			assertEquals("in the ring", 0x79, bitmap.getPixel(4, 10) >>> 24, 3);
			assertEquals("in its hole", 0, bitmap.getPixel(10, 10));
			assertEquals("outside", 0, bitmap.getPixel(1, 1));
			assertEquals("on the line", 0x50, bitmap.getPixel(30, 10) >>> 24, 3);
			assertEquals("beside the line", 0, bitmap.getPixel(30, 14));
		}
	}

	public void testColorsDrawAndStayInAPicture() {
		final int[] colors = {0xffff0000, 0xff00ff00, 0xff0000ff, 0xffffffff};
		Drawing drawing = new Drawing() {
			public void draw(Canvas canvas) {
				canvas.drawBitmap(colors, 0, 2, 0f, 0f, 2, 2, true, null);
			}
		};
		final Picture picture = new Picture();
		drawing.draw(picture.beginRecording(2, 2));
		picture.endRecording();
		Drawing replay = new Drawing() {
			public void draw(Canvas canvas) {
				canvas.drawPicture(picture);
			}
		};
		for (Bitmap bitmap : new Bitmap[] {drawn(2, 2, drawing), drawnInAView(2, 2, drawing), drawn(2, 2, replay), drawn(2, 2, replay)}) {
			if (bitmap == null)
				continue;
			assertEquals(0xff00ff00, bitmap.getPixel(1, 0));
			assertEquals(0xff0000ff, bitmap.getPixel(0, 1));
		}
	}

	// SkRRect shrinks a corner's two radii alike: a radius past half the height gives round ends
	public void testARadiusPastHalfTheHeightGivesRoundEnds() {
		Bitmap pill = Bitmap.createBitmap(200, 40, Bitmap.Config.ARGB_8888);
		new Canvas(pill).drawRoundRect(0, 0, 200, 40, 40, 40, color(0xffff0000));
		assertEquals(0xffff0000, pill.getPixel(12, 4));
		assertEquals(0, pill.getPixel(2, 2));
	}
}

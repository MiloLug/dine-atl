// SPDX-License-Identifier: MIT
package dev.dine.framework.graphics;

import android.atl.ATLCanvas;
import android.atl.ATLTestHooks;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.view.DisplayListCanvas;
import android.view.RenderNode;

/** On gtk only: no other build has the natives. */
public class RenderNodeTest extends android.test.InstrumentationTestCase {
	private static final int RED = 0xffff0000, BLUE = 0xff0000ff;

	private static void fill(RenderNode node, int color) {
		DisplayListCanvas canvas = node.start(10, 10);
		Paint paint = new Paint();
		paint.setColor(color);
		canvas.drawRect(-100, -100, 100, 100, paint);
		node.end(canvas);
	}

	private static RenderNode node(int color) {
		RenderNode node = new RenderNode();
		node.setLeftTopRightBottom(0, 0, 10, 10);
		fill(node, color);
		return node;
	}

	private static RenderNode parentOf(RenderNode child) {
		RenderNode parent = new RenderNode();
		parent.setLeftTopRightBottom(0, 0, 40, 40);
		DisplayListCanvas canvas = parent.start(40, 40);
		canvas.save(); // left open: end() ends it
		canvas.translate(20, 0);
		canvas.drawRenderNode(child);
		parent.end(canvas);
		return parent;
	}

	private Bitmap draw(final RenderNode node) {
		final Bitmap bitmap = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888);
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				ATLCanvas canvas = ATLTestHooks.newViewCanvas(40, 40);
				canvas.drawRenderNode(node);
				assertTrue(ATLTestHooks.drawViewCanvas(canvas, bitmap));
			}
		});
		return bitmap;
	}

	public void testContentIsClippedToTheBounds() {
		RenderNode node = node(RED);
		Bitmap bitmap = draw(node);
		assertEquals(RED, bitmap.getPixel(9, 9));
		assertEquals(0, bitmap.getPixel(10, 9));
		assertTrue(node.setClipToBounds(false));
		assertFalse(node.setClipToBounds(false));
		assertEquals(RED, draw(node).getPixel(10, 9));
	}

	public void testValidUntilDiscarded() {
		RenderNode node = new RenderNode();
		assertFalse(node.isValid());
		assertTrue(node.getGskNode() != 0);
		DisplayListCanvas canvas = node.start(10, 10);
		assertTrue(canvas.isHardwareAccelerated());
		node.end(canvas);
		assertEquals(0, canvas.atlHandle());
		assertTrue(node.isValid());
		node.discardDisplayList();
		assertFalse(node.isValid());
		assertTrue(node.getGskNode() != 0);
	}

	public void testChildChangesShowInItsParents() {
		RenderNode child = node(RED);
		RenderNode parent = parentOf(child);
		RenderNode grandparent = parentOf(parent);
		assertEquals(RED, draw(parent).getPixel(25, 5));
		assertEquals(0, draw(parent).getPixel(5, 5));
		assertEquals(0, draw(grandparent).getPixel(25, 5));
		fill(child, BLUE);
		assertEquals(BLUE, draw(parent).getPixel(25, 5));
		child.setTranslationX(-20);
		assertEquals(BLUE, draw(parent).getPixel(5, 5));
		assertEquals(BLUE, draw(grandparent).getPixel(25, 5));
		child.discardDisplayList();
		assertEquals(0, draw(parent).getPixel(5, 5));
	}

	public void testMatrixScalesThenRotatesAboutTheCentre() {
		RenderNode node = new RenderNode();
		node.setLeftTopRightBottom(100, 200, 110, 220);
		assertEquals(5f, node.getPivotX());
		assertEquals(10f, node.getPivotY());
		assertTrue(node.setScaleX(2));
		assertTrue(node.setRotation(90));
		assertTrue(node.setTranslationX(3));
		assertFalse(node.setTranslationX(3));
		Matrix matrix = new Matrix();
		node.getMatrix(matrix);
		float[] point = {10, 10}; // 5 right of the pivot: 10 after the scale, then below it
		matrix.mapPoints(point);
		assertEquals(8f, point[0], 1e-3f);
		assertEquals(20f, point[1], 1e-3f);
		assertTrue(node.setPivotX(0));
		node.setLeftTopRightBottom(0, 0, 50, 50);
		assertEquals(0f, node.getPivotX());
		assertEquals(10f, node.getPivotY());
	}

	public void testPositionIsOutsideTheTransform() {
		RenderNode node = node(RED);
		node.setScaleX(2);
		node.setPivotX(0);
		assertTrue(node.offsetLeftAndRight(10));
		assertFalse(node.offsetLeftAndRight(0));
		assertTrue(node.offsetTopAndBottom(5));
		assertEquals(0f, node.getTranslationX());
		Matrix matrix = new Matrix();
		node.getMatrix(matrix);
		float[] point = {1, 1};
		matrix.mapPoints(point);
		assertEquals(2f, point[0], 1e-3f);
		Bitmap bitmap = draw(node);
		assertEquals(0, bitmap.getPixel(9, 10));
		assertEquals(0, bitmap.getPixel(10, 4));
		assertEquals(RED, bitmap.getPixel(10, 5));
		assertEquals(RED, bitmap.getPixel(29, 14));
		assertEquals(0, bitmap.getPixel(30, 14));
	}

	public void testClipToOutline() {
		RenderNode node = node(RED);
		assertTrue(node.setClipToOutline(true));
		assertEquals(RED, draw(node).getPixel(0, 0)); // no outline yet
		Outline outline = new Outline();
		outline.setRect(2, 2, 8, 8);
		assertTrue(node.setOutline(outline));
		assertFalse(node.setOutline(outline));
		assertEquals(0, draw(node).getPixel(1, 5));
		assertEquals(RED, draw(node).getPixel(2, 2));
		outline.setRoundRect(2, 2, 8, 8, 3);
		assertTrue(node.setOutline(outline)); // the same object, changed
		assertTrue(draw(node).getPixel(2, 2) != RED);
		assertEquals(RED, draw(node).getPixel(5, 5));
		node.setTranslationX(20);
		assertEquals(RED, draw(node).getPixel(25, 5));
		assertTrue(node.setOutline(null));
		assertEquals(RED, draw(node).getPixel(20, 0));
	}

	public void testEndTakesOnlyItsOwnCanvas() {
		RenderNode node = new RenderNode();
		DisplayListCanvas other = new RenderNode().start(1, 1);
		node.start(1, 1);
		try {
			node.end(other);
			fail();
		} catch (IllegalArgumentException e) {
		}
	}

	// cairo draws the recording there, under a matrix that the recording doesn't know
	public void testAScaledLayerInABitmapCanvas() {
		RenderNode child = node(BLUE);
		RenderNode parent = new RenderNode();
		parent.setLeftTopRightBottom(0, 0, 40, 40);
		DisplayListCanvas canvas = parent.start(40, 40);
		Paint paint = new Paint();
		paint.setColor(RED);
		canvas.drawRect(0, 0, 2, 4, paint);
		Paint layer = new Paint();
		layer.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
		canvas.saveLayer(null, layer);
		canvas.drawRenderNode(child);
		canvas.restore();
		parent.end(canvas);
		Bitmap bitmap = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888);
		Canvas target = new Canvas(bitmap);
		target.scale(10, 10);
		new ATLCanvas(target.atlHandle(), 40, 40).drawRenderNode(parent);
		assertEquals(BLUE, bitmap.getPixel(15, 25));
		assertEquals(0, bitmap.getPixel(30, 25));
	}

	// a recording doesn't know that its node lies between pixels: its colors must reach past the edge
	public void testAnEdgeBetweenPixelsIsCoveredOnce() {
		RenderNode child = new RenderNode();
		child.setLeftTopRightBottom(0, 0, 10, 10);
		DisplayListCanvas canvas = child.start(10, 10);
		Paint paint = new Paint();
		paint.setColor(RED);
		paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC));
		canvas.drawRect(2, 2, 8, 8, paint);
		child.end(canvas);
		child.setTranslationX(0.5f);
		RenderNode parent = new RenderNode();
		parent.setLeftTopRightBottom(0, 0, 40, 40);
		canvas = parent.start(40, 40);
		canvas.drawColor(BLUE);
		canvas.drawRenderNode(child);
		parent.end(canvas);
		assertEquals(0xff, draw(parent).getPixel(8, 5) >>> 24, 2);
	}
}

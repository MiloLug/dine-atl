// SPDX-License-Identifier: MIT
package dev.dine.framework.graphics;

import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Region;
import junit.framework.TestCase;

public class PathTest extends TestCase {
	private static final float EPSILON = 1e-3f;

	private static void assertBounds(Path path, float left, float top, float right, float bottom) {
		RectF bounds = new RectF();
		path.computeBounds(bounds, true);
		assertEquals("left", left, bounds.left, EPSILON);
		assertEquals("top", top, bounds.top, EPSILON);
		assertEquals("right", right, bounds.right, EPSILON);
		assertEquals("bottom", bottom, bounds.bottom, EPSILON);
	}

	// Path has no public contains: op() with a point-sized path tests one point under the fill type
	private static boolean contains(Path path, float x, float y) {
		Path point = new Path();
		point.addRect(x - 0.1f, y - 0.1f, x + 0.1f, y + 0.1f, Path.Direction.CW);
		Path copy = new Path(path);
		copy.op(point, Path.Op.INTERSECT);
		return !copy.isEmpty();
	}

	private static Path nestedRects(Path.Direction inner) {
		Path path = new Path();
		path.addRect(0, 0, 30, 30, Path.Direction.CW);
		path.addRect(10, 10, 20, 20, inner);
		return path;
	}

	public void testNewPathIsEmpty() {
		Path path = new Path();
		assertTrue(path.isEmpty());
		assertBounds(path, 0, 0, 0, 0);
		path.moveTo(1, 1);
		assertFalse(path.isEmpty());
	}

	public void testRect() {
		Path path = new Path();
		path.addRect(10, 10, 30, 20, Path.Direction.CCW);
		assertBounds(path, 10, 10, 30, 20);
		RectF rect = new RectF();
		assertTrue(path.isRect(rect));
		assertEquals(new RectF(10, 10, 30, 20), rect);
	}

	public void testOvalCircleAndRoundRectStayInTheirRect() {
		Path oval = new Path();
		oval.addOval(0, 0, 40, 20, Path.Direction.CW);
		assertBounds(oval, 0, 0, 40, 20);
		assertFalse(oval.isRect(null));
		Path circle = new Path();
		circle.addCircle(10, 10, 5, Path.Direction.CCW);
		assertBounds(circle, 5, 5, 15, 15);
		Path round = new Path();
		round.addRoundRect(new RectF(0, 0, 40, 20), 30, 30, Path.Direction.CW); // radii shrink to fit
		assertBounds(round, 0, 0, 40, 20);
	}

	public void testQuarterArc() {
		Path path = new Path();
		path.addArc(0, 0, 20, 20, 0, 90); // from the right to the bottom, clockwise
		assertBounds(path, 10, 10, 20, 20);
	}

	public void testArcToJoinsWithALine() {
		Path path = new Path();
		path.moveTo(0, 0);
		path.arcTo(new RectF(10, 0, 30, 20), 180, 90);
		assertBounds(path, 0, 0, 20, 10);
	}

	public void testWindingAndEvenOdd() {
		Path same = nestedRects(Path.Direction.CW);
		assertTrue(contains(same, 15, 15));
		assertTrue(contains(same, 5, 5));
		same.setFillType(Path.FillType.EVEN_ODD);
		assertFalse(contains(same, 15, 15));
		assertTrue(contains(same, 5, 5));
		Path opposite = nestedRects(Path.Direction.CCW);
		assertFalse(contains(opposite, 15, 15));
		assertFalse(contains(opposite, 40, 40));
	}

	public void testCurvesContain() {
		Path circle = new Path();
		circle.addCircle(50, 50, 10, Path.Direction.CW);
		assertTrue(contains(circle, 50, 59));
		assertFalse(contains(circle, 58, 58)); // inside the box, outside the circle
	}

	public void testInverseFillTypes() {
		Path path = new Path();
		path.setFillType(Path.FillType.EVEN_ODD);
		path.toggleInverseFillType();
		assertEquals(Path.FillType.INVERSE_EVEN_ODD, path.getFillType());
		assertTrue(path.isInverseFillType());
		path.reset(); // keeps the fill type, as on Android
		assertEquals(Path.FillType.INVERSE_EVEN_ODD, path.getFillType());
	}

	public void testTransformAndOffset() {
		Path path = new Path();
		path.addRect(0, 0, 10, 10, Path.Direction.CW);
		Matrix matrix = new Matrix();
		matrix.setScale(2, 3);
		path.transform(matrix);
		assertBounds(path, 0, 0, 20, 30);
		Path moved = new Path();
		path.offset(5, 5, moved);
		assertBounds(moved, 5, 5, 25, 35);
		assertBounds(path, 0, 0, 20, 30);
	}

	public void testCopyIsIndependent() {
		Path a = new Path();
		a.addRect(0, 0, 10, 10, Path.Direction.CW);
		Path b = new Path(a);
		b.offset(100, 0);
		b.lineTo(200, 0);
		assertBounds(a, 0, 0, 10, 10);
		assertBounds(b, 100, 0, 200, 10);
	}

	public void testAddPathToItself() {
		Path path = new Path();
		path.addRect(0, 0, 10, 10, Path.Direction.CW);
		path.addPath(path, 10, 0);
		assertBounds(path, 0, 0, 20, 10);
	}

	public void testRelativeAfterCloseStartsAtTheContour() {
		Path path = new Path();
		path.moveTo(10, 10);
		path.lineTo(20, 10);
		path.lineTo(20, 20);
		path.close();
		path.rLineTo(0, -5);
		assertBounds(path, 10, 5, 20, 20);
	}

	public void testRelativeAndLastPoint() {
		Path path = new Path();
		path.moveTo(5, 5);
		path.rLineTo(10, 0);
		assertBounds(path, 5, 5, 15, 5);
		path.setLastPoint(20, 8);
		assertBounds(path, 5, 5, 20, 8);
	}

	private static RectF bounds(Path path) {
		RectF bounds = new RectF();
		path.computeBounds(bounds, true);
		return bounds;
	}

	// SkRRect squares a corner that has one radius of 0
	public void testRoundRectWithOneZeroRadiusIsTheRect() {
		Path path = new Path();
		path.addRoundRect(new RectF(0, 0, 40, 20), 8, 0, Path.Direction.CW);
		Region region = new Region();
		region.setPath(path, new Region(0, 0, 40, 20));
		assertEquals(new Region(0, 0, 40, 20), region);
	}

	// SkRRect squares such corners before it fits the others to the sides
	public void testASquaredCornerTakesNoRoomFromItsNeighbour() {
		Path path = new Path();
		path.addRoundRect(new RectF(0, 0, 60, 40), new float[] {50, 0, 50, 30, 0, 0, 0, 0}, Path.Direction.CW);
		Region region = new Region();
		region.setPath(path, new Region(0, 0, 60, 40));
		assertTrue(region.contains(20, 20));
		assertTrue("the top left corner is square", region.contains(0, 0));
		// outside a 50 by 30 top right corner, inside one shrunk to 30 by 18
		assertFalse(region.contains(40, 3));
	}

	// SkRRect sorts its rect
	public void testAnInvertedRoundRectIsTheSortedOne() {
		Path sorted = new Path(), inverted = new Path();
		sorted.addRoundRect(new RectF(0, 0, 60, 40), 10, 10, Path.Direction.CW);
		inverted.addRoundRect(new RectF(60, 40, 0, 0), 10, 10, Path.Direction.CW);
		Region clip = new Region(0, 0, 60, 40), want = new Region(), got = new Region();
		want.setPath(sorted, clip);
		got.setPath(inverted, clip);
		assertFalse(want.isEmpty());
		assertEquals(want, got);
	}

	// SkPath::arcTo takes the sweep mod 360: a full turn adds the start point only
	public void testArcToTakesItsSweepModulo360() {
		Path quarter = new Path();
		quarter.arcTo(new RectF(0, 0, 20, 20), 0, 450, true);
		RectF b = bounds(quarter);
		assertEquals(10f, b.left, 0.01f);
		assertEquals(10f, b.top, 0.01f);
		assertEquals(20f, b.right, 0.01f);
		assertEquals(20f, b.bottom, 0.01f);
		Path turn = new Path();
		turn.arcTo(new RectF(0, 0, 20, 20), 0, 360, true);
		assertEquals(new RectF(20, 10, 20, 10), bounds(turn));
	}

	// an oval that adds nothing leaves the contour before it open
	public void testAnInvertedOvalDoesNotCloseTheContourBeforeIt() {
		Path path = new Path();
		path.moveTo(0, 0);
		path.lineTo(10, 0);
		path.lineTo(10, 10);
		path.addCircle(5, 5, -1, Path.Direction.CW);
		path.lineTo(0, 20); // goes on from 10,10; after a close it would start at 0,0
		Region region = new Region();
		region.setPath(path, new Region(0, 0, 20, 20));
		assertTrue(region.contains(2, 12));
	}

	// AOSP's: fraction of the length, x, y per point
	public void testApproximateLines() {
		Path path = new Path();
		path.lineTo(30, 0);
		path.lineTo(30, 10);
		float[] points = path.approximate(0.5f);
		float[] expected = {0, 0, 0, 0.75f, 30, 0, 1, 30, 10};
		assertEquals(expected.length, points.length);
		for (int i = 0; i < expected.length; i++)
			assertEquals("value " + i, expected[i], points[i], EPSILON);
	}

	// the gap between contours takes none of the length
	public void testApproximateContours() {
		Path path = new Path();
		path.moveTo(0, 0);
		path.lineTo(10, 0);
		path.moveTo(50, 50);
		path.lineTo(50, 80);
		float[] points = path.approximate(0.5f);
		float[] expected = {0, 0, 0, 0.25f, 10, 0, 0.25f, 50, 50, 1, 50, 80};
		assertEquals(expected.length, points.length);
		for (int i = 0; i < expected.length; i++)
			assertEquals("value " + i, expected[i], points[i], EPSILON);
	}

	public void testApproximateCurvesWithinTheError() {
		Path path = new Path();
		path.addCircle(0, 0, 100, Path.Direction.CW);
		float[] coarse = path.approximate(10);
		float[] fine = path.approximate(0.1f);
		assertTrue(fine.length > coarse.length);
		assertEquals(0f, fine[0]);
		assertEquals(1f, fine[fine.length - 3], EPSILON);
		for (int i = 0; i < fine.length; i += 3) {
			assertEquals(100, Math.hypot(fine[i + 1], fine[i + 2]), 0.1);
			if (i > 0) {
				assertTrue(fine[i] >= fine[i - 3]);
				double x = (fine[i + 1] + fine[i - 2]) / 2, y = (fine[i + 2] + fine[i - 1]) / 2;
				assertEquals("between points", 100, Math.hypot(x, y), 0.2);
			}
		}
	}

	public void testApproximateRefusesANegativeError() {
		try {
			new Path().approximate(-1);
			fail();
		} catch (IllegalArgumentException e) {
		}
	}

	public void testIsConvex() {
		Path path = new Path();
		path.addOval(0, 0, 30, 20, Path.Direction.CW);
		assertTrue(path.isConvex());
		path.reset();
		path.lineTo(30, 0);
		path.lineTo(10, 10);
		path.lineTo(0, 30);
		path.close();
		assertFalse(path.isConvex());
		assertFalse(nestedRects(Path.Direction.CW).isConvex());
	}

	public void testOpTakesInverseFillTypes() {
		Path rect = new Path();
		rect.addRect(0, 0, 30, 30, Path.Direction.CW);
		Path outside = new Path();
		outside.addRect(10, 10, 20, 20, Path.Direction.CW);
		outside.setFillType(Path.FillType.INVERSE_WINDING);
		assertTrue(rect.op(outside, Path.Op.INTERSECT));
		assertTrue(contains(rect, 5, 5));
		assertFalse(contains(rect, 15, 15));
		assertFalse(contains(rect, 35, 5));
	}
}

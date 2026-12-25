// SPDX-License-Identifier: MIT
package dev.dine.framework.graphics;

import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.RegionIterator;
import junit.framework.TestCase;

public class RegionTest extends TestCase {
	// rows of a 10x10 grid from (0, 0): '#' where the region contains the pixel
	private static void assertPixels(Region region, String... rows) {
		for (int y = 0; y < rows.length; y++)
			for (int x = 0; x < rows[y].length(); x++)
				assertEquals("(" + x + ", " + y + ")", rows[y].charAt(x) == '#', region.contains(x, y));
	}

	private static Region overlapped(Region.Op op, boolean expected) {
		Region region = new Region(0, 0, 4, 4);
		assertEquals(expected, region.op(new Rect(2, 2, 6, 6), op));
		return region;
	}

	public void testEmpty() {
		Region region = new Region();
		assertTrue(region.isEmpty());
		assertFalse(region.isRect());
		assertFalse(region.isComplex());
		Rect bounds = new Rect(1, 2, 3, 4);
		assertFalse(region.getBounds(bounds));
		assertEquals(new Rect(), bounds);
		assertFalse(region.set(5, 5, 5, 9));
		assertTrue(region.isEmpty());
	}

	public void testRect() {
		Region region = new Region(new Rect(1, 1, 3, 4));
		assertTrue(region.isRect());
		assertFalse(region.isComplex());
		assertEquals(new Rect(1, 1, 3, 4), region.getBounds());
		assertPixels(region,
		             "....",
		             ".##.",
		             ".##.",
		             ".##.",
		             "....");
		assertEquals(region, new Region(region));
	}

	public void testOps() {
		assertPixels(overlapped(Region.Op.UNION, true),
		             "####..",
		             "####..",
		             "######",
		             "######",
		             "..####",
		             "..####");
		assertPixels(overlapped(Region.Op.INTERSECT, true),
		             "......",
		             "......",
		             "..##..",
		             "..##..",
		             "......",
		             "......");
		assertPixels(overlapped(Region.Op.DIFFERENCE, true),
		             "####..",
		             "####..",
		             "##....",
		             "##....",
		             "......",
		             "......");
		assertPixels(overlapped(Region.Op.REVERSE_DIFFERENCE, true),
		             "......",
		             "......",
		             "....##",
		             "....##",
		             "..####",
		             "..####");
		assertPixels(overlapped(Region.Op.XOR, true),
		             "####..",
		             "####..",
		             "##..##",
		             "##..##",
		             "..####",
		             "..####");
		assertEquals(new Region(2, 2, 6, 6), overlapped(Region.Op.REPLACE, true));
		assertTrue(overlapped(Region.Op.UNION, true).isComplex());
		assertFalse(new Region(0, 0, 4, 4).op(new Rect(5, 5, 6, 6), Region.Op.INTERSECT));
	}

	public void testOpOfTwoRegionsIntoAThird() {
		Region region = new Region(9, 9, 10, 10);
		assertTrue(region.op(new Region(0, 0, 4, 4), new Region(2, 0, 6, 4), Region.Op.INTERSECT));
		assertEquals(new Region(2, 0, 4, 4), region);
		assertTrue(region.op(new Rect(0, 0, 2, 4), new Region(2, 0, 6, 4), Region.Op.UNION));
		assertEquals(new Region(0, 0, 6, 4), region);
	}

	public void testTouchingRectsMergeIntoOne() {
		Region side = new Region(0, 0, 5, 5);
		side.union(new Rect(5, 0, 10, 5));
		assertTrue(side.isRect());
		assertEquals(new Region(0, 0, 10, 5), side);

		Region below = new Region(0, 0, 5, 5);
		below.union(new Rect(0, 5, 5, 10));
		assertTrue(below.isRect());
		assertEquals(new Region(0, 0, 5, 10), below);

		Region split = new Region(0, 0, 10, 10);
		split.op(new Rect(4, 0, 6, 10), Region.Op.DIFFERENCE);
		split.op(new Rect(4, 0, 6, 10), Region.Op.UNION);
		assertTrue(split.isRect());
	}

	public void testEqualsComparesArea() {
		Region a = new Region(0, 0, 4, 2);
		a.union(new Rect(0, 2, 2, 4));
		Region b = new Region(0, 0, 2, 4);
		b.union(new Rect(2, 0, 4, 2));
		assertEquals(a, b);
		assertFalse(a.equals(new Region(0, 0, 4, 4)));
	}

	public void testQuickChecks() {
		Region region = new Region(0, 0, 4, 4);
		assertTrue(region.quickContains(1, 1, 3, 3));
		assertFalse(region.quickContains(1, 1, 5, 3));
		assertTrue(region.quickReject(4, 0, 6, 4));
		assertFalse(region.quickReject(3, 3, 6, 6));
		assertTrue(region.quickReject(new Region(5, 5, 6, 6)));
		assertFalse(region.quickReject(new Region(3, 0, 6, 1)));
		assertTrue(new Region().quickReject(0, 0, 1, 1));
	}

	public void testTranslateAndScale() {
		Region region = new Region(0, 0, 2, 2);
		region.union(new Rect(4, 0, 5, 1));
		Region moved = new Region();
		region.translate(1, 2, moved);
		assertEquals(new Rect(0, 0, 5, 2), region.getBounds());
		assertPixels(moved,
		             "......",
		             "......",
		             ".##..#",
		             ".##...");
		region.translate(-1, 0);
		assertEquals(new Rect(-1, 0, 4, 2), region.getBounds());
		Region scaled = new Region();
		new Region(1, 1, 2, 3).scale(2, scaled);
		assertEquals(new Region(2, 2, 4, 6), scaled);
	}

	public void testBoundaryPathCoversTheRegion() {
		Region region = new Region(0, 0, 2, 2);
		region.union(new Rect(3, 3, 5, 5));
		Path path = region.getBoundaryPath();
		RectF bounds = new RectF();
		path.computeBounds(bounds, true);
		assertEquals(new RectF(0, 0, 5, 5), bounds);
		assertFalse(new Region().getBoundaryPath(new Path()));
	}

	public void testSetPathOfARect() {
		Path path = new Path();
		path.addRect(1, 1, 4, 3, Path.Direction.CW);
		Region region = new Region();
		assertTrue(region.setPath(path, new Region(0, 0, 10, 10)));
		assertEquals(new Region(1, 1, 4, 3), region);
		assertTrue(region.setPath(path, new Region(2, 0, 10, 10)));
		assertEquals(new Region(2, 1, 4, 3), region);
		assertFalse(region.setPath(path, new Region(5, 5, 10, 10)));
		assertTrue(region.isEmpty());
	}

	// pixels whose centre is inside the circle, as Skia's non-antialiased fill
	public void testSetPathOfACircle() {
		Path path = new Path();
		path.addCircle(5, 5, 5, Path.Direction.CW);
		Region region = new Region();
		assertTrue(region.setPath(path, new Region(0, 0, 10, 10)));
		assertTrue(region.isComplex());
		assertEquals(new Rect(0, 0, 10, 10), region.getBounds());
		assertTrue(region.contains(5, 5));
		assertTrue(region.contains(5, 0));
		assertTrue(region.contains(0, 4));
		assertTrue(region.contains(9, 5));
		assertFalse(region.contains(0, 0));
		assertFalse(region.contains(9, 9));
		assertFalse(region.contains(1, 0));
	}

	public void testSetPathEvenOddAndInverse() {
		Path ring = new Path();
		ring.addRect(0, 0, 6, 6, Path.Direction.CW);
		ring.addRect(2, 2, 4, 4, Path.Direction.CW);
		ring.setFillType(Path.FillType.EVEN_ODD);
		Region region = new Region();
		region.setPath(ring, new Region(0, 0, 10, 10));
		assertPixels(region,
		             "######",
		             "######",
		             "##..##",
		             "##..##",
		             "######",
		             "######");

		Path hole = new Path();
		hole.addRect(1, 1, 3, 3, Path.Direction.CW);
		hole.setFillType(Path.FillType.INVERSE_WINDING);
		assertTrue(region.setPath(hole, new Region(0, 0, 4, 4)));
		assertPixels(region,
		             "####.",
		             "#..#.",
		             "#..#.",
		             "####.",
		             ".....");
	}

	public void testPathOpGoesThroughRegions() {
		Path a = new Path();
		a.addRect(0, 0, 4, 4, Path.Direction.CW);
		Path b = new Path();
		b.addRect(2, 2, 6, 6, Path.Direction.CW);
		Path result = new Path();
		assertTrue(result.op(a, b, Path.Op.INTERSECT));
		RectF bounds = new RectF();
		result.computeBounds(bounds, true);
		assertEquals(new RectF(2, 2, 4, 4), bounds);
		assertTrue(result.op(a, b, Path.Op.UNION));
		result.computeBounds(bounds, true);
		assertEquals(new RectF(0, 0, 6, 6), bounds);
	}

	public void testOpsOfComplexRegions() {
		Region bars = new Region(0, 0, 1, 4);
		bars.union(new Rect(2, 0, 3, 4));
		bars.union(new Rect(4, 0, 5, 4));
		Region cross = new Region(0, 1, 6, 3);
		bars.op(bars, cross, Region.Op.XOR);
		assertPixels(bars,
		             "#.#.#.",
		             ".#.#.#",
		             ".#.#.#",
		             "#.#.#.");
	}

	// a pixel is in when its centre is past the start edge and not past the end one
	public void testSetPathHalfPixelEdges() {
		Path path = new Path();
		path.addRect(0.5f, 0.5f, 2.5f, 2.5f, Path.Direction.CW);
		Region region = new Region();
		region.setPath(path, new Region(0, 0, 4, 4));
		assertEquals(new Region(1, 1, 3, 3), region);
	}

	// Path.op passes no clip: the path's bounds then, and nothing for an inverse fill
	public void testSetPathWithoutClip() {
		Path path = new Path();
		path.addRect(1, 1, 3, 3, Path.Direction.CW);
		Region region = new Region();
		assertTrue(region.setPath(path, null));
		assertEquals(new Region(1, 1, 3, 3), region);
		path.setFillType(Path.FillType.INVERSE_WINDING);
		assertFalse(region.setPath(path, null));
	}

	public void testScaleToNothingAndText() {
		Region region = new Region(1, 1, 3, 3);
		region.union(new Rect(4, 1, 5, 2));
		assertEquals("Region([1,1,3,2] [4,1,5,2] [1,2,3,3])", region.toString());
		region.scale(0);
		assertTrue(region.isEmpty());
	}

	public void testIteratorWalksTheRects() {
		Region region = new Region(0, 0, 10, 10);
		region.op(20, 0, 30, 10, Region.Op.UNION);
		RegionIterator iterator = new RegionIterator(region);
		region.setEmpty(); // the iterator keeps what it saw
		Rect r = new Rect();
		assertTrue(iterator.next(r));
		assertEquals(new Rect(0, 0, 10, 10), r);
		assertTrue(iterator.next(r));
		assertEquals(new Rect(20, 0, 30, 10), r);
		assertFalse(iterator.next(r));
	}

	// the clip bounds the rows to fill, however far the path reaches
	public void testSetPathOfAHugePathInAClip() {
		Path path = new Path();
		path.addRect(-2e9f, -2e9f, 2e9f, 2e9f, Path.Direction.CW);
		Region region = new Region();
		assertTrue(region.setPath(path, new Region(0, 0, 10, 10)));
		assertEquals(new Region(0, 0, 10, 10), region);
	}

	public void testSetPathOfPointsThatAreNoNumbers() {
		float inf = Float.POSITIVE_INFINITY;
		Path path = new Path();
		path.addRect(5, -inf, inf, inf, Path.Direction.CW);
		path.moveTo(1, 1);
		path.lineTo(Float.NaN, Float.NaN);
		path.lineTo(3, 1);
		path.lineTo(3, 3);
		path.lineTo(1, 3);
		Region region = new Region();
		assertTrue(region.setPath(path, new Region(0, 0, 10, 4)));
		Region expected = new Region(5, 0, 10, 4);
		expected.op(1, 1, 3, 3, Region.Op.UNION);
		assertEquals(expected, region);
	}

	public void testSetPathOfFarSlantedEdges() {
		float[] far = {1e18f, Float.POSITIVE_INFINITY};
		for (float f : far) {
			Path down = new Path(), up = new Path();
			down.lineTo(f, f);
			down.lineTo(0, f);
			up.moveTo(0, f);
			up.lineTo(f, f);
			up.lineTo(0, 0);
			for (Path path : new Path[] {down, up}) {
				Region region = new Region();
				assertTrue(region.setPath(path, new Region(0, 0, 4, 4)));
				assertPixels(region,
				             "#...",
				             "##..",
				             "###.",
				             "####");
			}
		}
	}

	// edges that go through a side of the clip, down to each side
	public void testSetPathThroughTheSidesOfTheClip() {
		Path path = new Path();
		path.moveTo(3, -7);
		path.lineTo(13, 3);
		path.lineTo(3, 13);
		path.lineTo(-7, 3);
		Region whole = new Region(), region = new Region();
		assertTrue(whole.setPath(path, new Region(-20, -20, 20, 20)));
		for (int left = -8; left < 14; left += 3) {
			Region clip = new Region(left, -4, left + 3, 11);
			region.setPath(path, clip);
			clip.op(whole, Region.Op.INTERSECT);
			assertEquals("from " + left, clip, region);
		}
	}

	public void testSetPathIntoItsOwnClip() {
		Region region = new Region(0, 0, 4, 4);
		region.op(6, 0, 10, 4, Region.Op.UNION);
		Path path = new Path();
		path.addRect(-5, 1, 8, 3, Path.Direction.CW);
		assertTrue(region.setPath(path, region));
		assertPixels(region,
		             "..........",
		             "####..##..",
		             "####..##..",
		             "..........");
	}

	public void testSetPathWindingFromOutsideTheClip() {
		Path path = new Path();
		path.addRect(-9, 0, 20, 4, Path.Direction.CW);
		path.addRect(-5, 1, 20, 3, Path.Direction.CCW);
		path.addRect(-5, 2, 1, 3, Path.Direction.CW);
		Region region = new Region();
		assertTrue(region.setPath(path, new Region(0, 0, 3, 5)));
		assertPixels(region,
		             "###",
		             "...",
		             "#..",
		             "###",
		             "...");
	}

	// a triangle, its slanted edge from the origin
	private static Path triangle(float f) {
		Path path = new Path();
		path.lineTo(f, f);
		path.lineTo(0, f);
		path.close();
		return path;
	}

	// a slanted edge makes a band per row: without a limit these run out of memory
	public void testPathOpOfFarSlantedEdges() {
		for (float f : new float[] {2e9f, Float.POSITIVE_INFINITY}) {
			Path square = new Path(), result = new Path();
			square.addRect(0, 0, 4, 4, Path.Direction.CW);
			assertTrue(result.op(triangle(f), square, Path.Op.INTERSECT));
			Region region = new Region();
			assertTrue(region.setPath(result, new Region(0, 0, 10, 10)));
			assertPixels(region,
			             "#....",
			             "##...",
			             "###..",
			             "####.",
			             ".....");
		}
	}

	public void testSetPathWithoutClipLimitsOnlySlantedEdges() {
		Region region = new Region();
		assertTrue(region.setPath(triangle(2e9f), null));
		assertEquals(new Rect(0, 0, 1 << 20, 1 << 20), region.getBounds());

		Path path = new Path();
		path.addRect(0, -1e7f, 10, 1e7f, Path.Direction.CW);
		assertTrue(region.setPath(path, null));
		assertEquals(new Region(0, -10000000, 10, 10000000), region);
		path.addPath(triangle(100), 20, 0);
		assertTrue(region.setPath(path, null));
		assertEquals(new Rect(0, -10000000, 120, 10000000), region.getBounds());
	}

	// so many that a scan of every edge in every row outlasts the suite's timeout
	public void testSetPathOfATallPathWithManyEdges() {
		Path path = new Path();
		for (int i = 0; i <= 1000000; i++)
			path.lineTo(10 + i % 2, i);
		path.lineTo(0, 1000000);
		Region region = new Region();
		assertTrue(region.setPath(path, new Region(0, 0, 20, 1000000)));
		assertTrue(region.contains(9, 500000));
		assertFalse(region.contains(11, 500000));
	}

	public void testSetPathOfManyEdgesMostlyBesideTheClip() {
		Path path = new Path();
		path.moveTo(10, 0);
		for (int i = 0; i < 20001; i++)
			path.lineTo(i % 2 == 0 ? 1e6f : 10, i % 2 == 0 ? 1e6f + i : 0);
		path.lineTo(10, 1e6f);
		Region region = new Region();
		assertTrue(region.setPath(path, new Region(0, 0, 20, 1000000)));
		assertTrue(region.contains(15, 500000));
		assertFalse(region.contains(5, 500000));
	}

	public void testOpsOfTwoOperandsKeepTheirOrder() {
		Region left = new Region(0, 0, 10, 10), right = new Region(5, 0, 20, 10), out = new Region();
		assertTrue(out.op(left, right, Region.Op.DIFFERENCE));
		assertEquals(new Region(0, 0, 5, 10), out);
		assertTrue(out.op(left, right, Region.Op.REVERSE_DIFFERENCE));
		assertEquals(new Region(10, 0, 20, 10), out);
		assertTrue(out.op(new Rect(0, 0, 10, 10), right, Region.Op.DIFFERENCE));
		assertEquals(new Region(0, 0, 5, 10), out);
		assertTrue(out.op(new Rect(0, 0, 10, 10), right, Region.Op.REVERSE_DIFFERENCE));
		assertEquals(new Region(10, 0, 20, 10), out);
		Path a = new Path(), b = new Path();
		a.addRect(0, 0, 10, 10, Path.Direction.CW);
		b.addRect(5, 0, 20, 10, Path.Direction.CW);
		assertTrue(a.op(b, Path.Op.DIFFERENCE));
		RectF bounds = new RectF();
		a.computeBounds(bounds, true);
		assertEquals(new RectF(0, 0, 5, 10), bounds);
	}
}

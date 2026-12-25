// SPDX-License-Identifier: MIT
package dev.dine.framework.graphics;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.view.Gravity;
import java.io.ByteArrayInputStream;
import java.io.InputStream;

public class BitmapDrawableTest extends android.test.InstrumentationTestCase {
	private static final int RED = 0xffff0000;

	private Resources res() {
		return getInstrumentation().getTargetContext().getResources();
	}

	public void testAStreamDecodes() throws Exception {
		InputStream stream = res().openRawResource(R.drawable.photo);
		BitmapDrawable drawable = new BitmapDrawable(res(), stream);
		stream.close();
		assertNotNull(drawable.getBitmap());
		assertEquals(64, drawable.getBitmap().getWidth());
		assertEquals(64, drawable.getIntrinsicWidth());
		assertEquals(64, drawable.getIntrinsicHeight());
	}

	// the toolkit shows the paintable: a removed bitmap must leave it
	public void testANullBitmapStopsShowingTheOldOne() {
		BitmapDrawable drawable = new BitmapDrawable(res(), Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888));
		long shown = drawable.paintable;
		drawable.setBitmap(null);
		assertNull(drawable.getBitmap());
		assertTrue(drawable.paintable != 0);
		assertTrue(drawable.paintable != shown);
	}

	public void testAStreamThatIsNoImageLeavesNoBitmap() {
		BitmapDrawable drawable = new BitmapDrawable(res(), new ByteArrayInputStream(new byte[] {1, 2, 3}));
		assertNull(drawable.getBitmap());
		assertEquals(-1, drawable.getIntrinsicWidth());
	}

	public void testCenterGravityDrawsInTheMiddle() {
		Bitmap red = Bitmap.createBitmap(new int[] {RED, RED, RED, RED}, 2, 2, Bitmap.Config.ARGB_8888);
		BitmapDrawable drawable = new BitmapDrawable(res(), red);
		drawable.setGravity(Gravity.CENTER);
		drawable.setBounds(0, 0, 6, 6);
		Bitmap target = Bitmap.createBitmap(6, 6, Bitmap.Config.ARGB_8888);
		drawable.draw(new Canvas(target));
		assertEquals(0, target.getPixel(1, 1));
		assertEquals(RED, target.getPixel(2, 2));
		assertEquals(RED, target.getPixel(3, 3));
		assertEquals(0, target.getPixel(4, 4));
	}

	public void testMutateKeepsThePaintToItself() {
		BitmapDrawable drawable = (BitmapDrawable)res().getDrawable(R.drawable.photo);
		BitmapDrawable other = (BitmapDrawable)drawable.getConstantState().newDrawable();
		drawable.mutate().setAlpha(10);
		assertEquals(10, drawable.getAlpha());
		assertEquals(255, other.getAlpha());
		assertSame(drawable.getBitmap(), other.getBitmap());
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.appcode.screen.wallpaper;

import android.app.WallpaperManager;
import android.atl.ATLTestHooks;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

/* An app that may set the wallpaper. Every set goes to the test wallpaper, which keeps the PNG: the machine's own
 * stays. */
public class WallpaperTest extends android.test.InstrumentationTestCase {
	private WallpaperManager manager;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		manager = WallpaperManager.getInstance(getInstrumentation().getTargetContext());
	}

	private static Bitmap red() {
		Bitmap bitmap = Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888);
		bitmap.eraseColor(0xffff0000);
		return bitmap;
	}

	public void testASetReachesTheWallpaper() throws Exception {
		ATLTestHooks.takeWallpaper();
		try {
			Bitmap bitmap = red();
			manager.setBitmap(bitmap);
			byte[] png = ATLTestHooks.wallpaperPng();
			assertNotNull(png);
			Bitmap set = BitmapFactory.decodeByteArray(png, 0, png.length);
			assertEquals(4, set.getWidth());
			assertEquals(3, set.getHeight());
			assertEquals(0xffff0000, set.getPixel(0, 0));

			bitmap.recycle();
			try {
				manager.setBitmap(bitmap);
				fail("a recycled bitmap");
			} catch (IllegalStateException e) {
				assertEquals("Can't compress a recycled bitmap", e.getMessage());
			}
		} finally {
			ATLTestHooks.releaseWallpaper();
		}
	}
}

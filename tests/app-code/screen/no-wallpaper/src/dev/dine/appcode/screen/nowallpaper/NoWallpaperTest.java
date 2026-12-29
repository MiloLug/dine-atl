// SPDX-License-Identifier: MIT
package dev.dine.appcode.screen.nowallpaper;

import android.app.WallpaperManager;
import android.graphics.Bitmap;

/* As Android's DisabledWallpaperManager, on a device without a wallpaper service. */
public class NoWallpaperTest extends android.test.InstrumentationTestCase {
	public void testNoneIsSupportedOrAllowed() throws Exception {
		WallpaperManager manager = WallpaperManager.getInstance(getInstrumentation().getTargetContext());
		assertFalse(manager.isWallpaperSupported());
		assertFalse(manager.isSetWallpaperAllowed());
		manager.setBitmap(Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888));
	}
}

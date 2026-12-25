// SPDX-License-Identifier: MIT
package dev.dine.framework.system;

import android.app.WallpaperManager;
import android.atl.ATLTestHooks;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Process;

// WallpaperManager for an app without SET_WALLPAPER, over the system slot's test wallpaper: AOSP's
// WallpaperManagerService checks the permission before anything else.
public class WallpaperManagerTest extends android.test.InstrumentationTestCase {
	private Context context;
	private WallpaperManager manager;
	private boolean took;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		manager = WallpaperManager.getInstance(context);
		ATLTestHooks.takeWallpaper();
		took = true;
	}

	@Override
	protected void tearDown() throws Exception {
		if (took)
			ATLTestHooks.releaseWallpaper();
		super.tearDown();
	}

	public void testGetSystemServiceGivesTheManager() throws Exception {
		assertNotNull(manager);
		assertTrue(context.getSystemService(Context.WALLPAPER_SERVICE) instanceof WallpaperManager);
		assertTrue(context.getSystemService(WallpaperManager.class) instanceof WallpaperManager);
	}

	public void testTestWallpaperIsAllowed() {
		assertTrue(manager.isSetWallpaperAllowed());
		assertTrue(manager.isWallpaperSupported());
	}

	public void testSetBitmapNeedsSetWallpaper() throws Exception {
		Bitmap bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
		try {
			manager.setBitmap(bitmap);
			fail("no SecurityException");
		} catch (SecurityException e) {
			assertEquals("Access denied to process: " + Process.myPid() + ", must have permission android.permission.SET_WALLPAPER",
			             e.getMessage());
		}
		assertNull(ATLTestHooks.wallpaperPng());
	}

	// headless: a host that allows none; gtk's would set the desktop's wallpaper if the order broke
	public void testPermissionComesBeforeTheHostsAnswer() throws Exception {
		ATLTestHooks.releaseWallpaper();
		took = false;
		if (manager.isSetWallpaperAllowed())
			return;
		try {
			manager.setBitmap(Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888));
			fail("no SecurityException");
		} catch (SecurityException expected) {
		}
	}

	public void testPermissionComesBeforeTheBitmap() throws Exception {
		Bitmap bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
		bitmap.recycle();
		try {
			manager.setBitmap(bitmap);
			fail("no SecurityException");
		} catch (SecurityException expected) {
		}
	}
}

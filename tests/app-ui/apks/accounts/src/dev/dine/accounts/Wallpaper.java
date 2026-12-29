// SPDX-License-Identifier: MIT
package dev.dine.accounts;

import android.app.Activity;
import android.app.WallpaperManager;
import android.atl.ATLTestHooks;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

/* The wallpaper section: the host's answers, then a set on the test wallpaper, which keeps the PNG:
 * no run sets the machine's wallpaper. Where the host allows none, a set there too. */
class Wallpaper {
	private final Activity activity;
	private final Runnable next;

	Wallpaper(Activity activity, Runnable next) {
		this.activity = activity;
		this.next = next;
	}

	private static void log(String line) {
		MainActivity.log("wallpaper " + line);
	}

	private void steps() throws Exception {
		WallpaperManager manager = WallpaperManager.getInstance(activity);
		log("service " + (activity.getSystemService(Context.WALLPAPER_SERVICE) instanceof WallpaperManager) + " "
		    + (activity.getSystemService(WallpaperManager.class) instanceof WallpaperManager));
		boolean allowed = manager.isSetWallpaperAllowed();
		log("host allowed " + allowed + " supported " + manager.isWallpaperSupported());
		if (!allowed) { // a set that has no effect, as Android's without a wallpaper
			manager.setBitmap(Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888));
			log("host set done");
		}

		ATLTestHooks.takeWallpaper();
		try {
			log("test allowed " + manager.isSetWallpaperAllowed());
			Bitmap bitmap = Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888);
			bitmap.eraseColor(0xffff0000);
			manager.setBitmap(bitmap);
			byte[] png = ATLTestHooks.wallpaperPng();
			Bitmap set = png != null ? BitmapFactory.decodeByteArray(png, 0, png.length) : null;
			log("set " + (set != null ? set.getWidth() + "x" + set.getHeight() + " " + Integer.toHexString(set.getPixel(0, 0)) : "null"));
			bitmap.recycle();
			try {
				manager.setBitmap(bitmap);
				log("recycled set");
			} catch (IllegalStateException e) {
				log("recycled " + e.getMessage());
			}
		} finally {
			ATLTestHooks.releaseWallpaper();
		}
	}

	void run() {
		try {
			steps();
		} catch (Exception e) {
			log("failed " + e);
		}
		next.run();
	}
}

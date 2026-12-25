/*
 * Portions Copyright (C) 2008 The Android Open Source Project, from
 * services/core/java/com/android/server/wallpaper/WallpaperManagerService.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md.
 */
package android.app;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.os.Process;
import java.io.IOException;

public class WallpaperManager {
	private final Context mContext;

	WallpaperManager(Context context) {
		mContext = context;
	}

	public static WallpaperManager getInstance(Context context) {
		return (WallpaperManager)context.getSystemService(Context.WALLPAPER_SERVICE);
	}

	public boolean isWallpaperSupported() {
		return nativeAllowed();
	}

	public boolean isSetWallpaperAllowed() {
		return nativeAllowed();
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	public void setBitmap(Bitmap bitmap) throws IOException {
		// setWallpaper's order: the permission, then no write where it would have no effect
		checkPermission(android.Manifest.permission.SET_WALLPAPER);
		if (!nativeAllowed())
			return;
		if (bitmap.isRecycled()) // Bitmap.compress's
			throw new IllegalStateException("Can't compress a recycled bitmap");
		nativeSetBitmap(bitmap.getNativeInstance());
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	private void checkPermission(String permission) {
		if (PackageManager.PERMISSION_GRANTED != mContext.checkCallingOrSelfPermission(permission)) {
			throw new SecurityException("Access denied to process: " + Process.myPid()
			                            + ", must have permission " + permission);
		}
	}

	private static native boolean nativeAllowed();
	private static native void nativeSetBitmap(long bitmap);
}

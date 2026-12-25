/*
 * SPDX-License-Identifier: MIT AND Apache-2.0
 *
 * Portions Copyright (C) 2007 The Android Open Source Project, from
 * core/java/android/view/Surface.java at android-security-10.0.0_r75, Apache License 2.0; see
 * licensing/AOSP.md.
 */

package android.view;

import android.graphics.SurfaceTexture;

/** A handle to a native surface that a view owns, for the NDK and the decoder. */
public class Surface {
	public static final int ROTATION_0 = 0;
	public static final int ROTATION_90 = 1;
	public static final int ROTATION_180 = 2;
	public static final int ROTATION_270 = 3;

	/** @hide the toolkit's surface widget, or 0: native_window.c and the MediaCodec natives read it */
	public long widget;

	public Surface() {}

	/** Invalid: no build shows a {@link SurfaceTexture}. */
	public Surface(SurfaceTexture surfaceTexture) {
		if (surfaceTexture == null)
			throw new IllegalArgumentException("surfaceTexture must not be null");
	}

	/** Does nothing: the view that made the surface frees it. */
	public void release() {}

	public boolean isValid() {
		return widget != 0;
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	public static class OutOfResourcesException extends RuntimeException {
		public OutOfResourcesException() {}

		public OutOfResourcesException(String name) {
			super(name);
		}
	}
}

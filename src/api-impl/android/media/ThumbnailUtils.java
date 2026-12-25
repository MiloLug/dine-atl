/*
 * Portions Copyright (C) 2009 The Android Open Source Project, from
 * media/java/android/media/ThumbnailUtils.java
 * at android-17.0.0_r2, Apache License 2.0; see licensing/AOSP.md.
 */
package android.media;

import android.graphics.Bitmap;
import android.graphics.Matrix;

public class ThumbnailUtils {
	/* Copyright (C) 2009 The Android Open Source Project */
	private static final int OPTIONS_NONE = 0x0;
	public static final int OPTIONS_RECYCLE_INPUT = 0x2;

	public static Bitmap extractThumbnail(
			Bitmap source, int width, int height) {
		return extractThumbnail(source, width, height, OPTIONS_NONE);
	}

	public static Bitmap extractThumbnail(
			Bitmap source, int width, int height, int options) {
		if (source == null) {
			return null;
		}

		float scale;
		if (source.getWidth() < source.getHeight()) {
			scale = width / (float) source.getWidth();
		} else {
			scale = height / (float) source.getHeight();
		}
		Matrix matrix = new Matrix();
		matrix.setScale(scale, scale);
		Bitmap thumbnail = transform(matrix, source, width, height,
				options);
		return thumbnail;
	}

	private static Bitmap transform(Matrix scaler,
			Bitmap source,
			int targetWidth,
			int targetHeight,
			int options) {
		boolean recycle = (options & OPTIONS_RECYCLE_INPUT) != 0;

		float bitmapWidthF = source.getWidth();
		float bitmapHeightF = source.getHeight();

		float bitmapAspect = bitmapWidthF / bitmapHeightF;
		float viewAspect   = (float) targetWidth / targetHeight;

		if (bitmapAspect > viewAspect) {
			float scale = targetHeight / bitmapHeightF;
			if (scale < .9F || scale > 1F) {
				scaler.setScale(scale, scale);
			} else {
				scaler = null;
			}
		} else {
			float scale = targetWidth / bitmapWidthF;
			if (scale < .9F || scale > 1F) {
				scaler.setScale(scale, scale);
			} else {
				scaler = null;
			}
		}

		Bitmap b1;
		if (scaler != null) {
			// this is used for minithumb and crop, so we want to filter here.
			b1 = Bitmap.createBitmap(source, 0, 0,
			source.getWidth(), source.getHeight(), scaler, true);
		} else {
			b1 = source;
		}

		if (recycle && b1 != source) {
			source.recycle();
		}

		int dx1 = Math.max(0, b1.getWidth() - targetWidth);
		int dy1 = Math.max(0, b1.getHeight() - targetHeight);

		Bitmap b2 = Bitmap.createBitmap(
				b1,
				dx1 / 2,
				dy1 / 2,
				targetWidth,
				targetHeight);

		if (b2 != b1) {
			if (recycle || b1 != source) {
				b1.recycle();
			}
		}

		return b2;
	}
}

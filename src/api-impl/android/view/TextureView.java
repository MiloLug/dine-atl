/*
 * SPDX-License-Identifier: MIT AND Apache-2.0
 *
 * Portions Copyright (C) 2011 The Android Open Source Project, from
 * core/java/android/view/TextureView.java at android-security-10.0.0_r75, Apache License 2.0; see
 * licensing/AOSP.md.
 */

package android.view;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.util.AttributeSet;

/** Never gets a surface: it answers as AOSP's does before one is available, and its listener isn't called. */
public class TextureView extends View {
	private SurfaceTextureListener listener;
	private boolean opaque = true;
	private final Matrix matrix = new Matrix();

	public TextureView(Context context) {
		super(context);
	}

	public TextureView(Context context, AttributeSet attrs) {
		super(context, attrs);
	}

	public TextureView(Context context, AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
	}

	public TextureView(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		super(context, attrs, defStyleAttr, defStyleRes);
	}

	public boolean isAvailable() {
		return false;
	}

	public SurfaceTexture getSurfaceTexture() {
		return null;
	}

	public Bitmap getBitmap() {
		return null;
	}

	public Bitmap getBitmap(int width, int height) {
		return null;
	}

	public Bitmap getBitmap(Bitmap bitmap) {
		return bitmap;
	}

	public Canvas lockCanvas() {
		return null;
	}

	public Canvas lockCanvas(Rect dirty) {
		return null;
	}

	public void unlockCanvasAndPost(Canvas canvas) {}

	public boolean isOpaque() {
		return opaque;
	}

	public void setOpaque(boolean opaque) {
		this.opaque = opaque;
	}

	public void setTransform(Matrix transform) {
		matrix.set(transform);
	}

	public Matrix getTransform(Matrix transform) {
		if (transform == null)
			transform = new Matrix();
		transform.set(matrix);
		return transform;
	}

	public SurfaceTextureListener getSurfaceTextureListener() {
		return listener;
	}

	public void setSurfaceTextureListener(SurfaceTextureListener listener) {
		this.listener = listener;
	}

	/* Copyright (C) 2011 The Android Open Source Project */
	public interface SurfaceTextureListener {
		void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height);

		void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height);

		/** Returns whether the listener leaves the release to the view. */
		boolean onSurfaceTextureDestroyed(SurfaceTexture surface);

		void onSurfaceTextureUpdated(SurfaceTexture surface);
	}
}

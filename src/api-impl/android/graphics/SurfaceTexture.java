/* SPDX-License-Identifier: MIT */
package android.graphics;

import android.os.Handler;

/** Never gets a frame (general-todo ATL-416), so its listener is never called. */
public class SurfaceTexture {
	private final boolean single_buffered;
	private boolean released;

	public interface OnFrameAvailableListener {
		void onFrameAvailable(SurfaceTexture surfaceTexture);
	}

	@Deprecated
	public static class OutOfResourcesException extends Exception {
		public OutOfResourcesException() {
		}

		public OutOfResourcesException(String name) {
			super(name);
		}
	}

	public SurfaceTexture(int texName) {
		this(texName, false);
	}

	public SurfaceTexture(int texName, boolean singleBufferMode) {
		single_buffered = singleBufferMode;
	}

	public SurfaceTexture(boolean singleBufferMode) {
		this(0, singleBufferMode);
	}

	public void setOnFrameAvailableListener(OnFrameAvailableListener listener) {
	}

	public void setOnFrameAvailableListener(OnFrameAvailableListener listener, Handler handler) {
	}

	public void setDefaultBufferSize(int width, int height) {
	}

	/** No new frame: the texture keeps what it has, as on Android. */
	public void updateTexImage() {
	}

	public void releaseTexImage() {
	}

	/** Fails, as on Android without a context current. */
	public void attachToGLContext(int texName) {
		throw new RuntimeException("Error during attachToGLContext");
	}

	public void detachFromGLContext() {
		throw new RuntimeException("Error during detachFromGLContext");
	}

	/** The identity, column-major, as before a first frame. */
	public void getTransformMatrix(float[] mtx) {
		if (mtx.length != 16)
			throw new IllegalArgumentException();
		for (int i = 0; i < 16; i++)
			mtx[i] = i % 5 == 0 ? 1 : 0;
	}

	public long getTimestamp() {
		return 0;
	}

	public void release() {
		released = true;
	}

	public boolean isReleased() {
		return released;
	}

	public boolean isSingleBuffered() {
		return single_buffered;
	}
}

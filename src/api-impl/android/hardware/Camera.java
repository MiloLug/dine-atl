/* SPDX-License-Identifier: MIT */
package android.hardware;

/** A device without a camera: nothing makes an instance. */
public class Camera {
	private Camera() {
	}

	public static int getNumberOfCameras() {
		return 0;
	}

	public static Camera open() {
		return null;
	}

	public static Camera open(int cameraId) {
		throw new RuntimeException("Fail to connect to camera service");
	}

	public final void setErrorCallback(ErrorCallback cb) {
	}

	public interface AutoFocusCallback {
		void onAutoFocus(boolean success, Camera camera);
	}

	public interface ErrorCallback {
		void onError(int error, Camera camera);
	}

	public interface PreviewCallback {
		void onPreviewFrame(byte[] data, Camera camera);
	}
}

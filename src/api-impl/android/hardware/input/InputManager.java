/* SPDX-License-Identifier: MIT */
package android.hardware.input;

import android.os.Handler;
import android.view.InputDevice;

/** The devices never change, so listeners hear nothing. */
public final class InputManager {
	public InputDevice getInputDevice(int id) {
		return InputDevice.getDevice(id);
	}

	public int[] getInputDeviceIds() {
		return InputDevice.getDeviceIds();
	}

	public void registerInputDeviceListener(InputDeviceListener listener, Handler handler) {
		if (listener == null)
			throw new IllegalArgumentException("listener must not be null");
	}

	public void unregisterInputDeviceListener(InputDeviceListener listener) {
		if (listener == null)
			throw new IllegalArgumentException("listener must not be null");
	}

	public interface InputDeviceListener {
		void onInputDeviceAdded(int deviceId);

		void onInputDeviceRemoved(int deviceId);

		void onInputDeviceChanged(int deviceId);
	}
}

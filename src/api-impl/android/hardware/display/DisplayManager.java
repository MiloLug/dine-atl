/* SPDX-License-Identifier: MIT */
package android.hardware.display;

import android.os.Handler;
import android.view.Display;

/** The default display is the only one and never changes, so listeners hear nothing. */
public final class DisplayManager {
	public Display getDisplay(int displayId) {
		return displayId == 0 ? new Display() : null;
	}

	public Display[] getDisplays() {
		return new Display[] {new Display()};
	}

	public void registerDisplayListener(DisplayListener listener, Handler handler) {
		if (listener == null)
			throw new IllegalArgumentException("listener must not be null");
	}

	public void unregisterDisplayListener(DisplayListener listener) {
		if (listener == null)
			throw new IllegalArgumentException("listener must not be null");
	}

	public interface DisplayListener {
		void onDisplayAdded(int displayId);

		void onDisplayRemoved(int displayId);

		void onDisplayChanged(int displayId);
	}
}

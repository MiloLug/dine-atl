// SPDX-License-Identifier: MIT
package android.view;

import android.os.IBinder;

/** Finds windows by their tokens; the list of windows is src/shared/windows.c's. */
public final class WindowManagerGlobal {
	private static final WindowManagerGlobal instance = new WindowManagerGlobal();

	private WindowManagerGlobal() {}

	public static WindowManagerGlobal getInstance() {
		return instance;
	}

	/** Returns the root of the window that the token belongs to, or null. */
	public View getWindowView(IBinder windowToken) {
		return windowToken instanceof Window.Token ? ((Window.Token)windowToken).window.getDecorView() : null;
	}
}

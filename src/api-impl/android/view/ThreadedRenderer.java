// SPDX-License-Identifier: MIT

package android.view;

import android.graphics.HardwareRenderer;

/** A type that apps name; no window here has a render thread. */
public final class ThreadedRenderer extends HardwareRenderer {
	private ThreadedRenderer() {
	}
}

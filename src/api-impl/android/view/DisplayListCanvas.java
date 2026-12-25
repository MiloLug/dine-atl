// SPDX-License-Identifier: MIT

package android.view;

import android.graphics.Canvas;

/** A canvas that records into a render node. {@code ATLCanvas} is the only one there is. */
public abstract class DisplayListCanvas extends Canvas {
	protected DisplayListCanvas() {
	}

	/** Draws what the node recorded, with the node's own transform and clip. */
	public abstract void drawRenderNode(RenderNode renderNode);

	@Override
	public boolean isHardwareAccelerated() {
		return true;
	}
}

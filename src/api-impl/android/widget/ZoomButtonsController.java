/* SPDX-License-Identifier: MIT */

package android.widget;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/**
 * There are no zoom buttons, as our framework resources have no layout for them: the controller
 * keeps what it is told, never becomes visible and never calls its listener.
 */
@Deprecated
public class ZoomButtonsController implements View.OnTouchListener {
	public interface OnZoomListener {
		void onVisibilityChanged(boolean visible);
		void onZoom(boolean zoomIn);
	}

	private final ViewGroup container;
	private boolean autoDismissed = true;

	public ZoomButtonsController(View ownerView) {
		container = new FrameLayout(ownerView.getContext());
	}

	public void setOnZoomListener(OnZoomListener listener) {
	}

	public void setZoomInEnabled(boolean enabled) {
	}

	public void setZoomOutEnabled(boolean enabled) {
	}

	public void setZoomSpeed(long speed) {
	}

	public void setFocusable(boolean focusable) {
	}

	public boolean isAutoDismissed() {
		return autoDismissed;
	}

	public void setAutoDismissed(boolean autoDismiss) {
		autoDismissed = autoDismiss;
	}

	public void setVisible(boolean visible) {
	}

	public boolean isVisible() {
		return false;
	}

	public ViewGroup getContainer() {
		return container;
	}

	/** The place where AOSP has its buttons; it is empty. */
	public View getZoomControls() {
		return container;
	}

	@Override
	public boolean onTouch(View view, MotionEvent event) {
		return false;
	}
}

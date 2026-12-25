/* SPDX-License-Identifier: MIT */
package android.media;

import android.view.Display;

public class MediaRouter {
	public static final int ROUTE_TYPE_LIVE_AUDIO = 1 << 0;
	public static final int ROUTE_TYPE_LIVE_VIDEO = 1 << 1;
	public static final int ROUTE_TYPE_REMOTE_DISPLAY = 1 << 2;
	public static final int ROUTE_TYPE_USER = 1 << 23;

	private final RouteInfo mDefaultRoute = new RouteInfo();

	public RouteInfo getSelectedRoute(int type) {
		return mDefaultRoute;
	}

	public static class RouteInfo {
		private RouteInfo() {
		}

		/** Null: the default route has no display of its own. */
		public Display getPresentationDisplay() {
			return null;
		}
	}
}

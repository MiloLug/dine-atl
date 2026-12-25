/* SPDX-License-Identifier: MIT */
package com.google.android.gms.ads.identifier;

import android.content.Context;

/** In place of the class in Google's library, which asks Play Services for the id. */
public class AdvertisingIdClient {
	/** The zero id, which Play Services gives a person who deleted theirs. */
	public static Info getAdvertisingIdInfo(Context context) {
		return new Info("00000000-0000-0000-0000-000000000000", false);
	}

	public static class Info {
		private final String id;
		private final boolean limit_ad_tracking;

		public Info(String id, boolean limit_ad_tracking) {
			this.id = id;
			this.limit_ad_tracking = limit_ad_tracking;
		}

		public String getId() {
			return id;
		}

		public boolean isLimitAdTrackingEnabled() {
			return limit_ad_tracking;
		}
	}
}

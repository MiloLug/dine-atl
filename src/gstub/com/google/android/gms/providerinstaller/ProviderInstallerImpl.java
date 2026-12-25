/* SPDX-License-Identifier: MIT */
package com.google.android.gms.providerinstaller;

import android.content.Context;

/** Called by reflection from Google's ProviderInstaller: ATL's own TLS provider stays. */
public class ProviderInstallerImpl {
	public static void insertProvider(Context context) {
	}

	public static void reportRequestStats(Context context, long elapsed, long duration) {
	}
}

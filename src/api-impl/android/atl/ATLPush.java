// SPDX-License-Identifier: MIT
package android.atl;

import android.content.Intent;
import android.content.pm.PackageParser;

/** UnifiedPush's Android protocol towards the apps, over the host's distributor. */
public final class ATLPush {
	private static final String ACTION_MESSAGE = "org.unifiedpush.android.connector.MESSAGE";
	private static final String ACTION_NEW_ENDPOINT = "org.unifiedpush.android.connector.NEW_ENDPOINT";

	private ATLPush() {}

	private static native boolean nativeAvailable();
	private static native void nativeExport(long app, String packageName);
	private static native void nativeRegister(String packageName, String token);

	/** Whether the host has a distributor. */
	public static boolean available() {
		return nativeAvailable();
	}

	/** Lets the distributor reach an app whose manifest has a receiver for messages. */
	public static void export(ATLLoadedApp app) {
		for (PackageParser.Activity receiver : app.pkg.receivers) {
			for (PackageParser.ActivityIntentInfo filter : receiver.intents) {
				if (filter.hasAction(ACTION_MESSAGE)) {
					nativeExport(ATLLoadedAppManager.nativeApp(app), app.pkg.packageName);
					return;
				}
			}
		}
	}

	/** An app's REGISTER broadcast; one without its package or token is ignored. */
	public static void register(Intent intent) {
		String packageName = intent.getStringExtra("application"), token = intent.getStringExtra("token");
		if (packageName != null && token != null)
			nativeRegister(packageName, token);
	}

	private static void send(ATLLoadedApp app, Intent intent, String token) {
		app.getApplication().sendBroadcast(intent.setPackage(app.pkg.packageName).putExtra("token", token));
	}

	// both called by C on the app's main thread

	static void endpoint(ATLLoadedApp app, String token, String endpoint) {
		send(app, new Intent(ACTION_NEW_ENDPOINT).putExtra("endpoint", endpoint), token);
	}

	static void message(ATLLoadedApp app, String token, byte[] message) {
		send(app, new Intent(ACTION_MESSAGE).putExtra("bytesMessage", message), token);
	}
}

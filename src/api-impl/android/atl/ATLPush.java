package android.atl;

import android.content.Intent;
import android.content.pm.PackageParser;

/**
 * @hide UnifiedPush over the system slot: an app with a MESSAGE receiver gets its connector at its
 * start, a REGISTER broadcast goes to the host's distributor, and its endpoints and messages come
 * back as broadcasts on the app's main thread.
 */
public final class ATLPush {
	private static final String MESSAGE = "org.unifiedpush.android.connector.MESSAGE";

	private ATLPush() {}

	/** Whether the host has a distributor. */
	public static boolean available() {
		return nativeAvailable();
	}

	/** At the app's start. */
	public static void export(ATLLoadedApp app) {
		for (PackageParser.Activity receiver : app.pkg.receivers) {
			if (receiver.intents == null)
				continue;
			for (PackageParser.ActivityIntentInfo intent : receiver.intents) {
				if (intent.matchAction(MESSAGE)) {
					nativeExport(app.native_app, app.pkg.packageName);
					return;
				}
			}
		}
	}

	/** A REGISTER broadcast's: the distributor gives its application's token an endpoint. */
	public static void register(Intent intent) {
		String application = intent.getStringExtra("application");
		String token = intent.getStringExtra("token");
		if (application != null && token != null)
			nativeRegister(application, token);
	}

	// the system slot's, on the app's main thread
	static void endpoint(ATLLoadedApp app, String token, String endpoint) {
		Intent intent = new Intent("org.unifiedpush.android.connector.NEW_ENDPOINT");
		intent.putExtra("token", token);
		intent.putExtra("endpoint", endpoint);
		app.getApplication().sendBroadcast(intent);
	}

	static void message(ATLLoadedApp app, String token, byte[] message) {
		Intent intent = new Intent(MESSAGE);
		intent.putExtra("token", token);
		intent.putExtra("bytesMessage", message);
		app.getApplication().sendBroadcast(intent);
	}

	private static native boolean nativeAvailable();
	private static native void nativeExport(long app, String pkg);
	private static native void nativeRegister(String pkg, String token);
}

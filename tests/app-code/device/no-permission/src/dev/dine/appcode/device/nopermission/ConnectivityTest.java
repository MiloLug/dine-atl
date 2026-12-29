// SPDX-License-Identifier: MIT
package dev.dine.appcode.device.nopermission;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;

// An app without ACCESS_NETWORK_STATE or CHANGE_NETWORK_STATE: ConnectivityManager's reads and
// callbacks throw as AOSP's ConnectivityService and NetworkPolicyManagerService do.
public class ConnectivityTest extends android.test.InstrumentationTestCase {
	private Context context;
	private ConnectivityManager manager;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		manager = (ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
	}

	private String denied(String tag) {
		return tag + ": Neither user " + context.getApplicationInfo().uid
		    + " nor current process has android.permission.ACCESS_NETWORK_STATE.";
	}

	private void assertDenied(String tag, Runnable call) {
		try {
			call.run();
			fail("without ACCESS_NETWORK_STATE");
		} catch (SecurityException expected) {
			assertEquals(denied(tag), expected.getMessage());
		}
	}

	public void testReadsThrow() {
		assertDenied("ConnectivityService", () -> manager.getActiveNetwork());
		assertDenied("ConnectivityService", () -> manager.getActiveNetworkInfo());
		assertDenied("ConnectivityService", () -> manager.getNetworkInfo(ConnectivityManager.TYPE_WIFI));
		assertDenied("ConnectivityService", () -> manager.getAllNetworks());
		assertDenied("ConnectivityService", () -> manager.getAllNetworkInfo());
		assertDenied("ConnectivityService", () -> manager.getNetworkCapabilities(null));
		assertDenied("ConnectivityService", () -> manager.getLinkProperties(null));
		assertDenied("ConnectivityService", () -> manager.isActiveNetworkMetered());
		assertDenied("NetworkPolicy", () -> manager.getRestrictBackgroundStatus());
	}

	public void testCallbacksThrow() {
		assertDenied("ConnectivityService", () -> manager.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback()));
		assertDenied("ConnectivityService", () -> manager.registerNetworkCallback(new NetworkRequest.Builder().build(),
		                                                                          new ConnectivityManager.NetworkCallback()));
		// a Wi-Fi listen needs ACCESS_WIFI_STATE instead, which the app lacks too
		assertDenied("ConnectivityService", () -> manager.registerNetworkCallback(
		                                        new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
		                                        new ConnectivityManager.NetworkCallback()));
	}

	public void testARequestThrows() {
		try {
			manager.requestNetwork(new NetworkRequest.Builder().build(), new ConnectivityManager.NetworkCallback());
			fail("without CHANGE_NETWORK_STATE");
		} catch (SecurityException expected) {
			assertEquals(context.getPackageName() + " was not granted  either of these permissions: "
			             + "android.permission.CHANGE_NETWORK_STATE, android.permission.WRITE_SETTINGS.", expected.getMessage());
		}
	}
}

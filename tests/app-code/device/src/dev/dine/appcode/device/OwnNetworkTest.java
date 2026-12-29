// SPDX-License-Identifier: MIT
package dev.dine.appcode.device;

import android.atl.ATLTestHooks;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/* The machine's own network, whatever it is. */
public class OwnNetworkTest extends android.test.InstrumentationTestCase {
	private static final int WAIT_MS = 5000;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ATLTestHooks.takeMachine();
	}

	@Override
	protected void tearDown() throws Exception {
		ATLTestHooks.releaseMachine();
		super.tearDown();
	}

	// a backend that answers before its monitor settled reads offline, then calls back available
	public void testTheFirstReadsAndTheDefaultCallbackAgree() throws Exception {
		ConnectivityManager manager =
		    (ConnectivityManager)getInstrumentation().getTargetContext().getSystemService(Context.CONNECTIVITY_SERVICE);
		Network active = manager.getActiveNetwork();
		NetworkInfo info = manager.getActiveNetworkInfo();
		assertEquals("active " + active + ", info " + info, active == null, info == null);
		BlockingQueue<String> heard = new LinkedBlockingQueue<>();
		ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
			@Override
			public void onAvailable(Network network) {
				heard.add("available " + network);
			}

			@Override
			public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
				heard.add("capabilities " + network);
			}

			@Override
			public void onLinkPropertiesChanged(Network network, LinkProperties properties) {
				heard.add("link " + network);
			}

			@Override
			public void onBlockedStatusChanged(Network network, boolean blocked) {
				heard.add("blocked " + blocked);
			}
		};
		manager.registerDefaultNetworkCallback(callback);
		try {
			if (active == null) {
				assertNull(heard.poll(WAIT_MS, TimeUnit.MILLISECONDS));
				return;
			}
			for (String want : new String[] {"available " + active, "capabilities " + active, "link " + active, "blocked false"})
				assertEquals(want, heard.poll(WAIT_MS, TimeUnit.MILLISECONDS));
		} finally {
			manager.unregisterNetworkCallback(callback);
		}
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.framework.device;

import android.atl.ATLTestHooks;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// The app's ConnectivityManager over the device slot's test network: what it reads, and the
// callbacks and CONNECTIVITY_ACTION broadcasts ConnectivityService sends as the network changes.
public class ConnectivityTest extends android.test.InstrumentationTestCase {
	private static final long WAIT_MS = 5000;
	private static final int WIFI = 1 << NetworkCapabilities.TRANSPORT_WIFI;
	private static final int CELLULAR = 1 << NetworkCapabilities.TRANSPORT_CELLULAR;

	private Context context;
	private ConnectivityManager manager;
	private final List<ConnectivityManager.NetworkCallback> registered = new ArrayList<>();
	private final List<BroadcastReceiver> receivers = new ArrayList<>();
	private HandlerThread worker;

	// what a callback heard, in order, and the thread it last heard on
	static class Recorder extends ConnectivityManager.NetworkCallback {
		private final List<String> heard = new ArrayList<>();
		Thread thread;

		private synchronized void add(String line) {
			heard.add(line);
			thread = Thread.currentThread();
			notifyAll();
		}

		@Override
		public void onAvailable(Network network) {
			add("available " + network);
		}

		@Override
		public void onLosing(Network network, int maxMsToLive) {
			add("losing " + network);
		}

		@Override
		public void onLost(Network network) {
			add("lost " + network);
		}

		@Override
		public void onUnavailable() {
			add("unavailable");
		}

		@Override
		public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
			add("capabilities " + network + (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ? " validated" : " unvalidated")
			    + (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ? " unmetered" : " metered"));
		}

		@Override
		public void onLinkPropertiesChanged(Network network, LinkProperties linkProperties) {
			add("link " + network + " " + linkProperties.getInterfaceName());
		}

		@Override
		public void onBlockedStatusChanged(Network network, boolean blocked) {
			add("blocked " + network + " " + blocked);
		}

		// the first n lines heard, waiting up to WAIT_MS for them
		synchronized List<String> await(int n) throws InterruptedException {
			long end = System.currentTimeMillis() + WAIT_MS;
			for (long left = WAIT_MS; heard.size() < n && left > 0; left = end - System.currentTimeMillis())
				wait(left);
			return new ArrayList<>(heard);
		}

		synchronized List<String> heard() {
			return new ArrayList<>(heard);
		}
	}

	// the CONNECTIVITY_ACTION intents heard
	static class Receiver extends BroadcastReceiver {
		private final List<String> heard = new ArrayList<>();

		@Override
		public synchronized void onReceive(Context context, Intent intent) {
			NetworkInfo info = (NetworkInfo)intent.getParcelableExtra(ConnectivityManager.EXTRA_NETWORK_INFO);
			heard.add(info.getTypeName() + " " + info.getState()
			          + " type " + intent.getIntExtra(ConnectivityManager.EXTRA_NETWORK_TYPE, -2)
			          + " inet " + intent.getIntExtra("inetCondition", -1)
			          + (intent.getBooleanExtra(ConnectivityManager.EXTRA_NO_CONNECTIVITY, false) ? " no-connectivity" : "")
			          + (intent.hasExtra(ConnectivityManager.EXTRA_OTHER_NETWORK_INFO) ? " other" : "")
			          + (Looper.myLooper() == Looper.getMainLooper() ? "" : " off-main"));
			notifyAll();
		}

		synchronized List<String> await(int n) throws InterruptedException {
			long end = System.currentTimeMillis() + WAIT_MS;
			for (long left = WAIT_MS; heard.size() < n && left > 0; left = end - System.currentTimeMillis())
				wait(left);
			return new ArrayList<>(heard);
		}
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		manager = (ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
		ATLTestHooks.takeNetwork();
		ATLTestHooks.setNetwork(true, true, false, false, WIFI, "wlan0", 100);
	}

	@Override
	protected void tearDown() throws Exception {
		try {
			for (ConnectivityManager.NetworkCallback callback : registered)
				manager.unregisterNetworkCallback(callback);
			for (BroadcastReceiver receiver : receivers)
				context.unregisterReceiver(receiver);
			if (worker != null)
				worker.quitSafely();
		} finally {
			ATLTestHooks.releaseNetwork();
		}
		super.tearDown();
	}

	private static void network(boolean connected, boolean validated, boolean metered, int transports, String iface, int id) {
		ATLTestHooks.setNetwork(connected, validated, metered, false, transports, iface, id);
		ATLTestHooks.networkChanged();
	}

	private Recorder registerDefault(Handler handler) {
		Recorder recorder = new Recorder();
		if (handler != null)
			manager.registerDefaultNetworkCallback(recorder, handler);
		else
			manager.registerDefaultNetworkCallback(recorder);
		registered.add(recorder);
		return recorder;
	}

	private Recorder listen(NetworkRequest request) {
		Recorder recorder = new Recorder();
		manager.registerNetworkCallback(request, recorder);
		registered.add(recorder);
		return recorder;
	}

	private static void assertHeard(List<String> heard, String... lines) {
		assertEquals(Arrays.asList(lines), heard);
	}

	public void testTheManagerIsTheApps() throws Exception {
		assertNotNull(manager);
		assertSame(manager, context.getSystemService(ConnectivityManager.class));
		assertSame(manager, context.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE));
	}

	public void testTheActiveNetwork() {
		Network network = manager.getActiveNetwork();
		assertEquals("100", network.toString());
		assertEquals(Arrays.asList(network), Arrays.asList(manager.getAllNetworks()));
		NetworkInfo info = manager.getActiveNetworkInfo();
		assertEquals(ConnectivityManager.TYPE_WIFI, info.getType());
		assertEquals("WIFI", info.getTypeName());
		assertTrue(info.isConnected());
		assertTrue(info.isAvailable());
		assertEquals(NetworkInfo.DetailedState.CONNECTED, info.getDetailedState());
		assertEquals(NetworkInfo.State.CONNECTED, manager.getNetworkInfo(network).getState());
		NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
		int[] plain = {NetworkCapabilities.NET_CAPABILITY_INTERNET, NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED,
		               NetworkCapabilities.NET_CAPABILITY_TRUSTED, NetworkCapabilities.NET_CAPABILITY_NOT_VPN,
		               NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING, NetworkCapabilities.NET_CAPABILITY_NOT_CONGESTED,
		               NetworkCapabilities.NET_CAPABILITY_FOREGROUND, NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED,
		               NetworkCapabilities.NET_CAPABILITY_VALIDATED, NetworkCapabilities.NET_CAPABILITY_NOT_METERED};
		for (int capability : plain)
			assertTrue("capability " + capability, capabilities.hasCapability(capability));
		assertEquals("no other capability", plain.length, countCapabilities(capabilities));
		assertTrue(capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI));
		assertFalse(capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR));
		assertEquals("wlan0", manager.getLinkProperties(network).getInterfaceName());
		assertFalse(manager.isActiveNetworkMetered());
		assertEquals(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED, manager.getRestrictBackgroundStatus());
	}

	private static int countCapabilities(NetworkCapabilities capabilities) {
		int n = 0;
		for (int capability = 0; capability < 64; capability++)
			n += capabilities.hasCapability(capability) ? 1 : 0;
		return n;
	}

	public void testLegacyTypes() {
		NetworkInfo mobile = manager.getNetworkInfo(ConnectivityManager.TYPE_MOBILE);
		assertEquals("a supported type without a network", NetworkInfo.State.DISCONNECTED, mobile.getState());
		assertTrue(mobile.isAvailable());
		assertNull("an unsupported type", manager.getNetworkInfo(ConnectivityManager.TYPE_WIMAX));
		assertEquals(NetworkInfo.State.CONNECTED, manager.getNetworkInfo(ConnectivityManager.TYPE_WIFI).getState());
		List<String> types = new ArrayList<>();
		for (NetworkInfo info : manager.getAllNetworkInfo())
			types.add(info.getTypeName() + " " + info.getState());
		assertTrue(types.toString(), types.contains("WIFI CONNECTED") && types.contains("MOBILE DISCONNECTED")
		                             && types.contains("VPN DISCONNECTED") && types.contains("ETHERNET DISCONNECTED"));
		network(true, true, false, CELLULAR, "rmnet0", 100);
		assertEquals("MOBILE", manager.getActiveNetworkInfo().getTypeName());
	}

	public void testOffline() {
		network(false, false, false, 0, "", 100);
		assertNull(manager.getActiveNetwork());
		assertNull(manager.getActiveNetworkInfo());
		assertEquals(0, manager.getAllNetworks().length);
		assertNull(manager.getNetworkCapabilities(new Network(100)));
		assertNull(manager.getLinkProperties(new Network(100)));
		assertTrue("the most conservative answer", manager.isActiveNetworkMetered());
		assertEquals(NetworkInfo.State.DISCONNECTED, manager.getNetworkInfo(ConnectivityManager.TYPE_WIFI).getState());
	}

	public void testMeteredAndRestricted() {
		ATLTestHooks.setNetwork(true, true, true, true, CELLULAR, "rmnet0", 100);
		assertTrue(manager.isActiveNetworkMetered());
		assertFalse(manager.getNetworkCapabilities(manager.getActiveNetwork()).hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED));
		assertEquals(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED, manager.getRestrictBackgroundStatus());
	}

	public void testTheDefaultCallbacksFirstSequence() throws Exception {
		Recorder recorder = registerDefault(null);
		assertHeard(recorder.await(4), "available 100", "capabilities 100 validated unmetered", "link 100 wlan0", "blocked 100 false");
		assertEquals("ConnectivityThread", recorder.thread.getName());
	}

	public void testADisconnectLosesTheNetwork() throws Exception {
		Recorder recorder = registerDefault(null);
		recorder.await(4);
		network(false, false, false, 0, "", 100);
		assertEquals("lost 100", recorder.await(5).get(4));
		network(true, true, false, WIFI, "wlan0", 101);
		assertHeard(recorder.await(9).subList(5, 9), "available 101", "capabilities 101 validated unmetered", "link 101 wlan0", "blocked 101 false");
	}

	public void testAReplacedNetworkIsLostThenTheNewOneAvailable() throws Exception {
		Recorder recorder = registerDefault(null);
		recorder.await(4);
		network(true, true, true, CELLULAR, "rmnet0", 101);
		assertHeard(recorder.await(9).subList(4, 9), "lost 100", "available 101", "capabilities 101 validated metered", "link 101 rmnet0",
		            "blocked 101 false");
	}

	public void testACapabilitiesChange() throws Exception {
		Recorder recorder = registerDefault(null);
		Recorder sentinel = registerDefault(null);
		recorder.await(4);
		network(true, false, true, WIFI, "wlan0", 100);
		sentinel.await(5);
		assertHeard(recorder.heard().subList(4, recorder.heard().size()), "capabilities 100 unvalidated metered");
	}

	public void testALinkChange() throws Exception {
		Recorder recorder = registerDefault(null);
		Recorder sentinel = registerDefault(null);
		recorder.await(4);
		network(true, true, false, WIFI, "wlan1", 100);
		sentinel.await(5);
		assertHeard(recorder.heard().subList(4, recorder.heard().size()), "link 100 wlan1");
	}

	public void testAListenSeesTheNetworkOnlyWhileItSatisfies() throws Exception {
		Recorder validated = listen(new NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED).build());
		Recorder cellular = listen(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR).build());
		Recorder sentinel = registerDefault(null);
		assertEquals("available 100", validated.await(1).get(0));
		sentinel.await(4);
		network(true, false, false, WIFI, "wlan0", 100);
		sentinel.await(5);
		assertEquals("lost 100", validated.await(5).get(4));
		assertHeard(cellular.heard());
		network(true, true, false, CELLULAR, "rmnet0", 101);
		assertHeard(cellular.await(4), "available 101", "capabilities 101 validated unmetered", "link 101 rmnet0", "blocked 101 false");
		assertEquals("available 101", validated.await(6).get(5));
	}

	public void testAHandlersLooperGetsItsCallbacks() throws Exception {
		worker = new HandlerThread("connectivity worker");
		worker.start();
		Recorder recorder = registerDefault(new Handler(worker.getLooper()));
		recorder.await(4);
		assertSame(worker, recorder.thread);
	}

	public void testNothingArrivesAfterTheUnregister() throws Exception {
		Recorder recorder = registerDefault(null);
		recorder.await(4);
		manager.unregisterNetworkCallback(recorder);
		registered.remove(recorder);
		Recorder sentinel = registerDefault(null);
		sentinel.await(4);
		network(false, false, false, 0, "", 100);
		sentinel.await(5);
		assertEquals(4, recorder.heard().size());
	}

	public void testRegisteringTwiceRegistersAgain() throws Exception {
		Recorder recorder = new Recorder();
		manager.registerDefaultNetworkCallback(recorder);
		manager.registerDefaultNetworkCallback(recorder);
		assertEquals("both requests call back", 8, recorder.await(8).size());
		manager.unregisterNetworkCallback(recorder);
		Recorder sentinel = registerDefault(null);
		sentinel.await(4);
		network(false, false, false, 0, "", 100);
		sentinel.await(5);
		assertEquals("one unregister ends both", 8, recorder.heard().size());
		manager.unregisterNetworkCallback(recorder);
	}

	public void testUnregisteringAnUnknownCallbackThrows() {
		try {
			manager.unregisterNetworkCallback(new ConnectivityManager.NetworkCallback());
			fail("an unknown callback");
		} catch (IllegalArgumentException expected) {
			assertEquals("NetworkCallback was not registered", expected.getMessage());
		}
	}

	public void testARequestTimesOut() throws Exception {
		Recorder recorder = new Recorder();
		manager.requestNetwork(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR).build(), recorder, 200);
		assertHeard(recorder.await(1), "unavailable");
		manager.unregisterNetworkCallback(recorder); // a released request: unregistered already
	}

	public void testARequestSatisfiedInTimeDoesNotTimeOut() throws Exception {
		Recorder recorder = new Recorder();
		long start = System.currentTimeMillis();
		manager.requestNetwork(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR).build(), recorder, 1000);
		registered.add(recorder);
		network(true, true, true, CELLULAR, "rmnet0", 101);
		assertEquals("available 101", recorder.await(1).get(0));
		network(false, false, false, 0, "", 101);
		assertEquals("lost 101", recorder.await(5).get(4));
		Thread.sleep(Math.max(0, start + 1500 - System.currentTimeMillis()));
		assertFalse("a request once satisfied doesn't time out: " + recorder.heard(), recorder.heard().contains("unavailable"));
	}

	public void testARequestForAStateThrows() {
		try {
			manager.requestNetwork(new NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED).build(),
			                       new ConnectivityManager.NetworkCallback());
			fail("VALIDATED can't be requested");
		} catch (IllegalArgumentException expected) {
			assertEquals("Cannot request network with VALIDATED", expected.getMessage());
		}
	}

	public void testConnectivityAction() throws Exception {
		Receiver receiver = new Receiver();
		context.registerReceiver(receiver, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
		receivers.add(receiver);
		network(false, false, false, 0, "", 100);
		assertEquals("WIFI DISCONNECTED type 1 inet 0 no-connectivity", receiver.await(1).get(0));
		network(true, true, false, WIFI, "wlan0", 101);
		assertEquals("WIFI CONNECTED type 1 inet 100", receiver.await(2).get(1));
		network(true, false, true, CELLULAR, "rmnet0", 102);
		assertHeard(receiver.await(4).subList(2, 4), "WIFI DISCONNECTED type 1 inet 0 no-connectivity",
		            "MOBILE CONNECTED type 0 inet 0");
	}
}

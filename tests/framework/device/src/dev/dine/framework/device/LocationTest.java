// SPDX-License-Identifier: MIT
package dev.dine.framework.device;

import android.atl.ATLPermissions;
import android.atl.ATLTestHooks;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Criteria;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.location.LocationProvider;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

// The app's LocationManager over the test hooks' location providers, as AOSP's
// LocationManagerService serves an app with runtime location permissions.
public class LocationTest extends android.test.InstrumentationTestCase {
	private static final long WAIT_MS = 5000;
	// a dropped fix sends no event: the time a delivery would take to reach its Looper
	private static final long SETTLE_MS = 200;
	private static final long MS = 1000000;
	private static final String FINE = "android.permission.ACCESS_FINE_LOCATION";
	private static final String COARSE = "android.permission.ACCESS_COARSE_LOCATION";
	private static final String GPS = LocationManager.GPS_PROVIDER;
	private static final String NETWORK = LocationManager.NETWORK_PROVIDER;
	private static final String PASSIVE = LocationManager.PASSIVE_PROVIDER;
	private static final String SAT = "dine-sat";
	// Location's HAS_* masks
	private static final int ALTITUDE = 1, SPEED = 2, BEARING = 4, ACCURACY = 8, VERTICAL_ACCURACY = 32,
	                         SPEED_ACCURACY = 64, BEARING_ACCURACY = 128;
	private static final int ALL = ALTITUDE | SPEED | BEARING | ACCURACY | VERTICAL_ACCURACY | SPEED_ACCURACY | BEARING_ACCURACY;

	// The hooks' providers are the VM's and can't be removed: each name is added once, and only this
	// suite adds any.
	private static final HashMap<String, Integer> indexes = new HashMap<>();
	// a request drops a fix of its last fix's time, and one more than 100 ms older
	private static long clock_ns;

	private Context context;
	private String pkg;
	private LocationManager manager;
	private int gps, network, sat;
	private final List<LocationListener> listeners = new ArrayList<>();
	private final List<HandlerThread> workers = new ArrayList<>();

	// what a listener heard, in order, and the thread it last heard on
	static class Recorder implements LocationListener {
		private final List<String> heard = new ArrayList<>();
		private final List<Location> locations = new ArrayList<>();
		Thread thread;

		private synchronized void add(String line) {
			heard.add(line);
			thread = Thread.currentThread();
			notifyAll();
		}

		@Override
		public synchronized void onLocationChanged(Location location) {
			locations.add(location);
			add("location " + location.getProvider() + " " + location.getElapsedRealtimeNanos());
		}

		@Override
		public void onStatusChanged(String provider, int status, Bundle extras) {
			add("status " + provider + " " + status);
		}

		@Override
		public void onProviderEnabled(String provider) {
			add("enabled " + provider);
		}

		@Override
		public void onProviderDisabled(String provider) {
			add("disabled " + provider);
		}

		// the first n lines heard, waiting up to WAIT_MS for them
		synchronized List<String> await(int n) throws InterruptedException {
			long end = System.currentTimeMillis() + WAIT_MS;
			for (long left = WAIT_MS; heard.size() < n && left > 0; left = end - System.currentTimeMillis())
				wait(left);
			return new ArrayList<>(heard);
		}

		// the locations heard, once there are n, waiting up to WAIT_MS; exactly n
		synchronized List<Location> locations(int n) throws InterruptedException {
			long end = System.currentTimeMillis() + WAIT_MS;
			for (long left = WAIT_MS; locations.size() < n && left > 0; left = end - System.currentTimeMillis())
				wait(left);
			assertEquals("heard " + heard, n, locations.size());
			return new ArrayList<>(locations);
		}
	}

	private static int provider(String name, int accuracy, int power, int flags) {
		synchronized (ATLTestHooks.class) {
			Integer index = indexes.get(name);
			if (index == null) {
				index = ATLTestHooks.addLocationProvider(name, accuracy, power, flags);
				if (index < 0)
					throw new IllegalStateException("the test hooks' provider list is full");
				indexes.put(name, index);
			}
			return index;
		}
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		pkg = context.getPackageName();
		manager = (LocationManager)context.getSystemService(Context.LOCATION_SERVICE);
		// accuracy and power differ on each, and the flags tell them apart
		gps = provider(GPS, Criteria.ACCURACY_FINE, Criteria.POWER_HIGH,
		               ATLTestHooks.PROVIDER_REQUIRES_SATELLITE | ATLTestHooks.PROVIDER_SUPPORTS_ALTITUDE
		                   | ATLTestHooks.PROVIDER_SUPPORTS_SPEED | ATLTestHooks.PROVIDER_SUPPORTS_BEARING);
		network = provider(NETWORK, Criteria.ACCURACY_COARSE, Criteria.POWER_LOW,
		                   ATLTestHooks.PROVIDER_REQUIRES_NETWORK | ATLTestHooks.PROVIDER_REQUIRES_CELL);
		sat = provider(SAT, Criteria.ACCURACY_FINE, Criteria.POWER_MEDIUM,
		               ATLTestHooks.PROVIDER_REQUIRES_SATELLITE | ATLTestHooks.PROVIDER_HAS_MONETARY_COST
		                   | ATLTestHooks.PROVIDER_SUPPORTS_SPEED);
		ATLTestHooks.takeAccess();
		try {
			ATLTestHooks.setLocationEnabled(1);
			ATLTestHooks.setAccess(ATLPermissions.KIND_LOCATION, ATLPermissions.ACCESS_GRANTED);
			ATLTestHooks.setPermissionFlags(pkg, FINE, ATLPermissions.GRANTED);
			ATLTestHooks.setPermissionFlags(pkg, COARSE, ATLPermissions.GRANTED);
			ATLTestHooks.locationLog();
		} catch (Throwable t) {
			ATLTestHooks.releaseAccess(); // JUnit 3 skips tearDown after a failed setUp
			throw t;
		}
	}

	@Override
	protected void tearDown() throws Exception {
		try {
			for (LocationListener listener : listeners)
				manager.removeUpdates(listener);
			for (HandlerThread worker : workers)
				worker.quitSafely();
			ATLTestHooks.resetPermissions(pkg);
		} finally {
			ATLTestHooks.releaseAccess();
		}
		super.tearDown();
	}

	private Recorder listener() {
		Recorder recorder = new Recorder();
		listeners.add(recorder);
		return recorder;
	}

	private Recorder request(String provider, long minTime, Looper looper) {
		Recorder recorder = listener();
		manager.requestLocationUpdates(provider, minTime, 0, recorder, looper);
		return recorder;
	}

	private Looper worker() {
		HandlerThread thread = new HandlerThread("location worker");
		thread.start();
		workers.add(thread);
		return thread.getLooper();
	}

	private void revoke(String permission) {
		ATLTestHooks.setPermissionFlags(pkg, permission, 0);
	}

	private static synchronized long next() {
		return Math.max(SystemClock.elapsedRealtimeNanos(), clock_ns + MS);
	}

	private static long fix(int index, double latitude, double longitude) {
		return fix(index, latitude, longitude, ACCURACY, next());
	}

	// a fix of the test provider at index: its elapsed time
	private static long fix(int index, double latitude, double longitude, int has, long elapsedNs) {
		synchronized (LocationTest.class) {
			clock_ns = Math.max(clock_ns, elapsedNs);
		}
		assertEquals(0, ATLTestHooks.locationFix(index, latitude, longitude, 120.5, 3.25f, 90.5f, 4.5f, 6.5f, 0.75f, 1.5f,
		                                         has, 1700000000123L, elapsedNs));
		return elapsedNs;
	}

	private static List<String> log() {
		List<String> lines = new ArrayList<>();
		for (String line : ATLTestHooks.locationLog().split("\n")) {
			if (!line.isEmpty())
				lines.add(line);
		}
		return lines;
	}

	// the log's lines until one is line, waiting up to WAIT_MS
	private static List<String> awaitLog(String line) throws InterruptedException {
		List<String> lines = new ArrayList<>();
		for (long end = System.currentTimeMillis() + WAIT_MS; !lines.contains(line) && System.currentTimeMillis() < end; Thread.sleep(10))
			lines.addAll(log());
		return lines;
	}

	private static String start(int index, long ms) {
		return "start " + index + " " + ms;
	}

	private static String stop(int index) {
		return "stop " + index;
	}

	private static void settle(Looper looper) throws InterruptedException {
		Thread.sleep(SETTLE_MS);
		final CountDownLatch ran = new CountDownLatch(1);
		new Handler(looper).post(ran::countDown);
		assertTrue(ran.await(WAIT_MS, TimeUnit.MILLISECONDS));
	}

	private static void assertHas(List<String> providers, String... names) {
		for (String name : names)
			assertTrue(name + " in " + providers, providers.contains(name));
	}

	private static void assertLacks(List<String> providers, String... names) {
		for (String name : names)
			assertFalse(name + " in " + providers, providers.contains(name));
	}

	private static void assertAt(Location location, String provider, double latitude, double longitude, long elapsedNs) {
		assertEquals(provider, location.getProvider());
		assertEquals(latitude, location.getLatitude());
		assertEquals(longitude, location.getLongitude());
		assertEquals(elapsedNs, location.getElapsedRealtimeNanos());
	}

	private static void assertDenied(String message, Runnable call) {
		try {
			call.run();
			fail("without the permission: " + message);
		} catch (SecurityException expected) {
			assertEquals(message, expected.getMessage());
		}
	}

	public void testAllProviders() {
		List<String> all = manager.getAllProviders();
		assertEquals(PASSIVE, all.get(0));
		assertEquals(all.toString(), new HashSet<>(all).size(), all.size());
		assertHas(all, GPS, NETWORK, SAT);
		assertLacks(all, LocationManager.FUSED_PROVIDER);
	}

	public void testAllProvidersAreTheProvidersInAnyState() {
		assertEquals(new HashSet<>(manager.getAllProviders()), new HashSet<>(manager.getProviders(false)));
	}

	// one degree along the equator and one along a meridian, on WGS84 (Vincenty's figures)
	public void testDistanceIsOnTheEllipsoid() {
		float[] results = new float[1];
		Location.distanceBetween(0, 0, 0, 1, results);
		assertEquals(111319.49f, results[0], 0.5f);
		Location.distanceBetween(0, 0, 1, 0, results);
		assertEquals(110574.39f, results[0], 0.5f);
	}

	public void testProvidersByLevel() {
		assertHas(manager.getProviders(false), PASSIVE, GPS, NETWORK, SAT);
		assertHas(manager.getProviders(true), PASSIVE, GPS, NETWORK, SAT);
		revoke(FINE);
		for (List<String> providers : Arrays.asList(manager.getProviders(false), manager.getProviders(true))) {
			assertHas(providers, NETWORK);
			assertLacks(providers, PASSIVE, GPS, SAT);
		}
	}

	public void testEnabledOnlyLeavesOutUnusableProviders() {
		ATLTestHooks.setLocationEnabled(0);
		assertEquals(Collections.emptyList(), manager.getProviders(true));
		assertHas(manager.getProviders(false), PASSIVE, GPS, NETWORK, SAT);
	}

	public void testProvidersByCriteria() {
		Criteria criteria = new Criteria();
		List<String> providers = manager.getProviders(criteria, false);
		assertHas(providers, GPS, NETWORK);
		assertLacks(providers, PASSIVE, SAT); // passive never matches; a cost isn't allowed by default
		criteria.setCostAllowed(true);
		assertHas(manager.getProviders(criteria, false), GPS, NETWORK, SAT);
		criteria.setAccuracy(Criteria.ACCURACY_FINE);
		providers = manager.getProviders(criteria, false);
		assertHas(providers, GPS, SAT);
		assertLacks(providers, NETWORK);
		criteria = new Criteria();
		criteria.setPowerRequirement(Criteria.POWER_LOW);
		providers = manager.getProviders(criteria, false);
		assertHas(providers, NETWORK);
		assertLacks(providers, GPS, SAT);
		criteria = new Criteria();
		criteria.setAltitudeRequired(true);
		criteria.setCostAllowed(true);
		providers = manager.getProviders(criteria, false);
		assertHas(providers, GPS);
		assertLacks(providers, NETWORK, SAT);
	}

	public void testBestProvider() {
		assertEquals(GPS, manager.getBestProvider(new Criteria(), false));
		Criteria low = new Criteria();
		low.setPowerRequirement(Criteria.POWER_LOW);
		assertEquals(NETWORK, manager.getBestProvider(low, true));
		// no match: the best of all
		Criteria none = new Criteria();
		none.setPowerRequirement(Criteria.POWER_LOW);
		none.setAltitudeRequired(true);
		assertEquals(Collections.emptyList(), manager.getProviders(none, false));
		assertEquals(GPS, manager.getBestProvider(none, false));
		revoke(FINE);
		assertEquals(NETWORK, manager.getBestProvider(new Criteria(), false));
		Criteria fine = new Criteria();
		fine.setAccuracy(Criteria.ACCURACY_FINE);
		assertEquals(NETWORK, manager.getBestProvider(fine, false));
	}

	public void testProviderProperties() {
		LocationProvider provider = manager.getProvider(GPS);
		assertEquals(GPS, provider.getName());
		assertEquals(Criteria.ACCURACY_FINE, provider.getAccuracy());
		assertEquals(Criteria.POWER_HIGH, provider.getPowerRequirement());
		assertTrue(provider.requiresSatellite());
		assertFalse(provider.requiresNetwork());
		assertFalse(provider.requiresCell());
		assertFalse(provider.hasMonetaryCost());
		assertTrue(provider.supportsAltitude());
		assertTrue(provider.supportsSpeed());
		assertTrue(provider.supportsBearing());
		provider = manager.getProvider(NETWORK);
		assertEquals(Criteria.ACCURACY_COARSE, provider.getAccuracy());
		assertEquals(Criteria.POWER_LOW, provider.getPowerRequirement());
		assertTrue(provider.requiresNetwork());
		assertTrue(provider.requiresCell());
		assertFalse(provider.requiresSatellite());
		assertFalse(provider.supportsAltitude());
		provider = manager.getProvider(SAT);
		assertEquals(Criteria.POWER_MEDIUM, provider.getPowerRequirement());
		assertTrue(provider.hasMonetaryCost());
		assertTrue(provider.supportsSpeed());
		assertFalse(provider.supportsBearing());
		assertNull(manager.getProvider("dine-nope"));
	}

	public void testProviderEnabled() {
		assertTrue(manager.isProviderEnabled(GPS));
		assertTrue(manager.isProviderEnabled(PASSIVE));
		assertFalse(manager.isProviderEnabled(LocationManager.FUSED_PROVIDER));
		assertFalse(manager.isProviderEnabled("dine-nope"));
		assertTrue(manager.isLocationEnabled());
		ATLTestHooks.setLocationEnabled(0);
		assertFalse(manager.isProviderEnabled(GPS));
		assertFalse(manager.isLocationEnabled());
		ATLTestHooks.setLocationEnabled(1);
		ATLTestHooks.setAccess(ATLPermissions.KIND_LOCATION, ATLPermissions.ACCESS_DENIED);
		assertFalse(manager.isProviderEnabled(GPS));
		assertFalse(manager.isProviderEnabled(NETWORK));
		assertFalse(manager.isProviderEnabled(LocationManager.FUSED_PROVIDER));
		assertTrue(manager.isLocationEnabled());
	}

	public void testProviderEnabledAndDisabledCallbacks() throws Exception {
		ATLTestHooks.setLocationEnabled(0);
		Recorder recorder = request(GPS, 0, Looper.getMainLooper());
		assertEquals(Arrays.asList("disabled gps"), recorder.await(1));
		// changes coalesce: each is heard before the next
		ATLTestHooks.setLocationEnabled(1);
		assertEquals(Arrays.asList("disabled gps", "enabled gps"), recorder.await(2));
		ATLTestHooks.setLocationEnabled(0);
		assertEquals(Arrays.asList("disabled gps", "enabled gps", "disabled gps"), recorder.await(3));
		assertSame(Looper.getMainLooper().getThread(), recorder.thread);
	}

	private void assertDeliveredOn(Looper looper) throws Exception {
		Recorder recorder = request(GPS, 0, looper);
		assertEquals(Arrays.asList(start(gps, 0)), log());
		long elapsed = fix(gps, 50.4501, 30.5234, ALL, next());
		Location location = recorder.locations(1).get(0);
		assertSame(looper.getThread(), recorder.thread);
		assertAt(location, GPS, 50.4501, 30.5234, elapsed);
		assertEquals(1700000000123L, location.getTime());
		assertTrue(location.hasAltitude());
		assertEquals(120.5, location.getAltitude());
		assertTrue(location.hasSpeed());
		assertEquals(3.25f, location.getSpeed());
		assertTrue(location.hasBearing());
		assertEquals(90.5f, location.getBearing());
		assertTrue(location.hasAccuracy());
		assertEquals(4.5f, location.getAccuracy());
		assertTrue(location.hasVerticalAccuracy());
		assertEquals(6.5f, location.getVerticalAccuracyMeters());
		assertTrue(location.hasSpeedAccuracy());
		assertEquals(0.75f, location.getSpeedAccuracyMetersPerSecond());
		assertTrue(location.hasBearingAccuracy());
		assertEquals(1.5f, location.getBearingAccuracyDegrees());
	}

	public void testDeliveryOnTheMainLooper() throws Exception {
		assertDeliveredOn(Looper.getMainLooper());
	}

	public void testDeliveryOnAHandlerThreadsLooper() throws Exception {
		assertDeliveredOn(worker());
	}

	public void testAFixWithOnlyAccuracy() throws Exception {
		Recorder recorder = request(GPS, 0, Looper.getMainLooper());
		assertEquals(Arrays.asList(start(gps, 0)), log());
		fix(gps, 1.5, 2.5, ACCURACY, next());
		Location location = recorder.locations(1).get(0);
		assertTrue(location.hasAccuracy());
		assertEquals(4.5f, location.getAccuracy());
		assertFalse(location.hasAltitude());
		assertEquals(0.0, location.getAltitude());
		assertFalse(location.hasSpeed());
		assertEquals(0f, location.getSpeed());
		assertFalse(location.hasBearing());
		assertEquals(0f, location.getBearing());
		assertFalse(location.hasVerticalAccuracy());
		assertFalse(location.hasSpeedAccuracy());
		assertFalse(location.hasBearingAccuracy());
	}

	// AOSP drops a location that isn't complete (Location.isComplete): one without accuracy
	public void testAFixWithoutAccuracyIsDropped() throws Exception {
		Recorder recorder = request(GPS, 0, Looper.getMainLooper());
		assertEquals(Arrays.asList(start(gps, 0)), log());
		// a settle after each: a newer fix would take an undelivered one's place
		fix(gps, 1.5, 2.5, ALTITUDE | SPEED | BEARING, next());
		settle(Looper.getMainLooper());
		fix(gps, 1.5, 2.5, 0, next());
		settle(Looper.getMainLooper());
		recorder.locations(0);
		long complete = fix(gps, 3.5, 4.5);
		assertAt(recorder.locations(1).get(0), GPS, 3.5, 4.5, complete);
	}

	public void testTheMinimumTime() throws Exception {
		Recorder recorder = request(GPS, 1000, Looper.getMainLooper());
		assertEquals(Arrays.asList(start(gps, 1000)), log());
		long first = fix(gps, 1, 1, ACCURACY, next());
		recorder.locations(1);
		fix(gps, 2, 2, ACCURACY, first + 100 * MS);
		long later = fix(gps, 3, 3, ACCURACY, first + 1000 * MS);
		List<Location> locations = recorder.locations(2);
		assertAt(locations.get(0), GPS, 1, 1, first);
		assertAt(locations.get(1), GPS, 3, 3, later);
	}

	public void testRemoveUpdates() throws Exception {
		Recorder recorder = request(GPS, 0, Looper.getMainLooper());
		assertEquals(Arrays.asList(start(gps, 0)), log());
		fix(gps, 1, 1);
		recorder.locations(1);
		manager.removeUpdates(recorder);
		assertEquals(Arrays.asList(stop(gps)), log());
		fix(gps, 2, 2);
		settle(Looper.getMainLooper());
		recorder.locations(1);
	}

	public void testRequestingAgainReplacesTheRecord() throws Exception {
		Recorder recorder = request(GPS, 0, Looper.getMainLooper());
		assertEquals(Arrays.asList(start(gps, 0)), log());
		manager.requestLocationUpdates(GPS, 5000, 0, recorder, Looper.getMainLooper());
		assertEquals(Arrays.asList(start(gps, 5000)), log());
		long elapsed = fix(gps, 1, 1);
		assertAt(recorder.locations(1).get(0), GPS, 1, 1, elapsed);
		settle(Looper.getMainLooper());
		recorder.locations(1);
	}

	public void testSingleUpdate() throws Exception {
		Recorder recorder = listener();
		manager.requestSingleUpdate(GPS, recorder, Looper.getMainLooper());
		assertEquals(Arrays.asList(start(gps, 0)), log());
		long elapsed = fix(gps, 1, 1);
		assertAt(recorder.locations(1).get(0), GPS, 1, 1, elapsed);
		assertEquals(Arrays.asList(stop(gps)), log());
		fix(gps, 2, 2);
		settle(Looper.getMainLooper());
		recorder.locations(1);
	}

	// AOSP skips a single request while its provider is off and spends nothing
	public void testASingleUpdateWaitsOutTheSwitch() throws Exception {
		Recorder recorder = listener();
		manager.requestSingleUpdate(GPS, recorder, Looper.getMainLooper());
		assertEquals(Arrays.asList(start(gps, 0)), log());
		ATLTestHooks.setLocationEnabled(0);
		assertEquals(Arrays.asList("disabled gps"), recorder.await(1));
		fix(gps, 1, 1);
		settle(Looper.getMainLooper());
		assertEquals(Arrays.asList(stop(gps), start(gps, 0)), log());
		ATLTestHooks.setLocationEnabled(1);
		assertEquals(Arrays.asList("disabled gps", "enabled gps"), recorder.await(2));
		long elapsed = fix(gps, 2, 2);
		assertAt(recorder.locations(1).get(0), GPS, 2, 2, elapsed);
		assertEquals(Arrays.asList(stop(gps)), log());
	}

	public void testPassive() throws Exception {
		Recorder recorder = request(PASSIVE, 0, Looper.getMainLooper());
		assertEquals(Collections.emptyList(), log());
		long fromGps = fix(gps, 1, 1);
		assertAt(recorder.locations(1).get(0), GPS, 1, 1, fromGps);
		long fromNetwork = fix(network, 2, 2);
		assertAt(recorder.locations(2).get(1), NETWORK, 2, 2, fromNetwork);
	}

	public void testACriteriaRequestIsFused() throws Exception {
		Criteria criteria = new Criteria();
		criteria.setAccuracy(Criteria.ACCURACY_FINE);
		Recorder recorder = listener();
		manager.requestLocationUpdates(0, 0, criteria, recorder, Looper.getMainLooper());
		assertEquals(new HashSet<>(Arrays.asList(start(gps, 0), start(network, 0))), new HashSet<>(log()));
		long elapsed = fix(network, 1, 1);
		assertAt(recorder.locations(1).get(0), LocationManager.FUSED_PROVIDER, 1, 1, elapsed);
		elapsed = fix(gps, 2, 2);
		assertAt(recorder.locations(2).get(1), LocationManager.FUSED_PROVIDER, 2, 2, elapsed);
	}

	public void testACoarseCriteriaRunsOnlyNetwork() throws Exception {
		Criteria criteria = new Criteria();
		criteria.setAccuracy(Criteria.ACCURACY_COARSE);
		manager.requestLocationUpdates(0, 0, criteria, listener(), Looper.getMainLooper());
		assertEquals(Arrays.asList(start(network, 0)), log());
	}

	// LocationFudger's fastest interval for an app with only coarse location
	public void testCoarseOnlyIsThrottled() throws Exception {
		revoke(FINE);
		request(NETWORK, 0, Looper.getMainLooper());
		assertEquals(Arrays.asList(start(network, 600000)), log());
		assertDenied("\"gps\" location provider requires ACCESS_FINE_LOCATION permission.",
		             () -> manager.requestLocationUpdates(GPS, 0, 0, listener(), Looper.getMainLooper()));
	}

	public void testLastKnownLocation() throws Exception {
		long fromGps = fix(gps, 10.25, 20.5);
		assertAt(manager.getLastKnownLocation(GPS), GPS, 10.25, 20.5, fromGps);
		ATLTestHooks.setLocationEnabled(0);
		assertNull(manager.getLastKnownLocation(GPS));
		assertNull(manager.getLastKnownLocation(PASSIVE));
		ATLTestHooks.setLocationEnabled(1);
		long fromNetwork = fix(network, 11.25, 21.5);
		assertAt(manager.getLastKnownLocation(PASSIVE), NETWORK, 11.25, 21.5, fromNetwork);
		assertAt(manager.getLastKnownLocation(GPS), GPS, 10.25, 20.5, fromGps);
	}

	// AOSP's app op: the records stay, and those whose provider needs the permission gone get nothing
	public void testRevokingFineWithholdsGps() throws Exception {
		Recorder onGps = request(GPS, 0, Looper.getMainLooper());
		Recorder onNetwork = request(NETWORK, 0, Looper.getMainLooper());
		assertEquals(new HashSet<>(Arrays.asList(start(gps, 0), start(network, 0))), new HashSet<>(log()));
		fix(gps, 1, 1);
		onGps.locations(1);
		revoke(FINE);
		assertEquals(Arrays.asList(stop(gps)), log());
		fix(gps, 2, 2);
		long fromNetwork = fix(network, 3, 3);
		assertAt(onNetwork.locations(1).get(0), NETWORK, 3, 3, fromNetwork);
		settle(Looper.getMainLooper());
		onGps.locations(1);
		ATLTestHooks.setPermissionFlags(pkg, FINE, ATLPermissions.GRANTED);
		assertEquals(Arrays.asList(start(gps, 0)), log());
		long fromGps = fix(gps, 4, 4);
		assertAt(onGps.locations(2).get(1), GPS, 4, 4, fromGps);
	}

	// iOS's Precise switch: REDUCED host access gives COARSE only, and the location upcall says so
	public void testPreciseOffWithholdsGpsUntilItIsBack() throws Exception {
		Recorder onGps = request(GPS, 0, Looper.getMainLooper());
		Recorder onNetwork = request(NETWORK, 0, Looper.getMainLooper());
		assertEquals(new HashSet<>(Arrays.asList(start(gps, 0), start(network, 0))), new HashSet<>(log()));
		ATLTestHooks.setAccess(ATLPermissions.KIND_LOCATION, ATLPermissions.ACCESS_REDUCED);
		assertEquals(Arrays.asList(stop(gps)), awaitLog(stop(gps)));
		fix(gps, 1, 1);
		long fromNetwork = fix(network, 2, 2);
		assertAt(onNetwork.locations(1).get(0), NETWORK, 2, 2, fromNetwork);
		settle(Looper.getMainLooper());
		onGps.locations(0);
		ATLTestHooks.setAccess(ATLPermissions.KIND_LOCATION, ATLPermissions.ACCESS_GRANTED);
		assertEquals(Arrays.asList(start(gps, 0)), awaitLog(start(gps, 0)));
		long fromGps = fix(gps, 3, 3);
		assertAt(onGps.locations(1).get(0), GPS, 3, 3, fromGps);
	}

	// the removed record's release may come after the new one exists, and must leave it
	public void testRegisteringAgainAfterARemove() throws Exception {
		Recorder recorder = request(GPS, 0, Looper.getMainLooper());
		manager.removeUpdates(recorder);
		manager.requestLocationUpdates(GPS, 0, 0, recorder, Looper.getMainLooper());
		assertEquals(Arrays.asList(start(gps, 0), stop(gps), start(gps, 0)), log());
		settle(Looper.getMainLooper());
		long elapsed = fix(gps, 1, 1);
		assertAt(recorder.locations(1).get(0), GPS, 1, 1, elapsed);
		manager.removeUpdates(recorder);
		assertEquals(Arrays.asList(stop(gps)), log());
	}

	// Dine's launcher reset (:=general-todo::DINE-18=:) tells no app: the next fix's delivery finds the grant gone
	public void testTheResetMarkerWithholdsWithoutANotice() throws Exception {
		Recorder recorder = request(GPS, 0, Looper.getMainLooper());
		assertEquals(Arrays.asList(start(gps, 0)), log());
		fix(gps, 1, 1);
		recorder.locations(1);
		ATLTestHooks.writePermissionsReset();
		fix(gps, 2, 2);
		assertEquals(Arrays.asList(stop(gps)), awaitLog(stop(gps)));
		settle(Looper.getMainLooper());
		recorder.locations(1);
		fix(gps, 3, 3);
		settle(Looper.getMainLooper());
		recorder.locations(1);
		assertEquals(Collections.emptyList(), log());
		assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(FINE));
	}

	public void testAFixWhileTheSwitchIsOffIsNotDelivered() throws Exception {
		Recorder recorder = request(GPS, 0, Looper.getMainLooper());
		assertEquals(Arrays.asList(start(gps, 0)), log());
		ATLTestHooks.setLocationEnabled(0);
		assertEquals(Arrays.asList("disabled gps"), recorder.await(1));
		fix(gps, 1, 1);
		settle(Looper.getMainLooper());
		assertEquals(Arrays.asList("disabled gps"), recorder.await(1));
	}

	// AOSP's ListenerTransport makes its Handler before the service checks anything
	public void testNoLooperThrowsBeforeThePermissionCheck() throws Exception {
		revoke(FINE);
		revoke(COARSE);
		final Recorder recorder = listener();
		final Throwable[] thrown = new Throwable[1];
		Thread thread = new Thread(() -> {
			try {
				manager.requestLocationUpdates(GPS, 0, 0, recorder);
			} catch (Throwable t) {
				thrown[0] = t;
			}
		});
		thread.start();
		thread.join(WAIT_MS);
		assertNotNull("no exception", thrown[0]);
		assertSame(thrown[0].toString(), RuntimeException.class, thrown[0].getClass());
	}

	public void testTheManagerIsTheApps() throws Exception {
		assertNotNull(manager);
		assertSame(manager, context.getSystemService(LocationManager.class));
		assertSame(manager, context.getApplicationContext().getSystemService(Context.LOCATION_SERVICE));
	}
}

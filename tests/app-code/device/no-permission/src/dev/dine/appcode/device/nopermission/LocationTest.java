// SPDX-License-Identifier: MIT
package dev.dine.appcode.device.nopermission;

import android.location.Criteria;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import java.util.Collections;

// An app without ACCESS_FINE_LOCATION or ACCESS_COARSE_LOCATION: LocationManager's own argument
// checks, then the SecurityExceptions of AOSP's LocationManagerService.
public class LocationTest extends android.test.InstrumentationTestCase {
	private LocationManager manager;
	private final Looper main = Looper.getMainLooper();

	private final LocationListener listener = new LocationListener() {
		@Override
		public void onLocationChanged(Location location) {}

		@Override
		public void onStatusChanged(String provider, int status, Bundle extras) {}

		@Override
		public void onProviderEnabled(String provider) {}

		@Override
		public void onProviderDisabled(String provider) {}
	};

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		manager = (LocationManager)getInstrumentation().getTargetContext().getSystemService(android.content.Context.LOCATION_SERVICE);
	}

	@Override
	protected void tearDown() throws Exception {
		manager.removeUpdates(listener);
		super.tearDown();
	}

	private static String fine(String provider) {
		return "\"" + provider + "\" location provider requires ACCESS_FINE_LOCATION permission.";
	}

	private static String coarse(String provider) {
		return "\"" + provider + "\" location provider requires ACCESS_COARSE_LOCATION or ACCESS_FINE_LOCATION permission.";
	}

	private static void assertDenied(String message, Runnable call) {
		try {
			call.run();
			fail("without location permissions: " + message);
		} catch (SecurityException expected) {
			assertEquals(message, expected.getMessage());
		}
	}

	private static void assertInvalid(String message, Runnable call) {
		try {
			call.run();
			fail(message);
		} catch (IllegalArgumentException expected) {
			assertEquals(message, expected.getMessage());
		}
	}

	// on the main thread: AOSP's GNSS transports take the calling thread's Looper when given no Handler
	private void assertDeniedOnMain(final String message, final Runnable call) {
		final Throwable[] thrown = new Throwable[1];
		getInstrumentation().runOnMainSync(() -> {
			try {
				call.run();
			} catch (Throwable t) {
				thrown[0] = t;
			}
		});
		assertTrue("threw " + thrown[0], thrown[0] instanceof SecurityException);
		assertEquals(message, thrown[0].getMessage());
	}

	public void testRequestsThrow() {
		assertDenied(fine("gps"), () -> manager.requestLocationUpdates("gps", 0, 0, listener, main));
		assertDenied(fine("passive"), () -> manager.requestLocationUpdates("passive", 0, 0, listener, main));
		assertDenied(fine("dine-nope"), () -> manager.requestLocationUpdates("dine-nope", 0, 0, listener, main));
		assertDenied(coarse("network"), () -> manager.requestLocationUpdates("network", 0, 0, listener, main));
		assertDenied(coarse("fused"), () -> manager.requestLocationUpdates(0, 0, new Criteria(), listener, main));
	}

	public void testSingleUpdatesThrow() {
		assertDenied(fine("gps"), () -> manager.requestSingleUpdate("gps", listener, main));
		assertDenied(coarse("network"), () -> manager.requestSingleUpdate("network", listener, main));
		assertDenied(coarse("fused"), () -> manager.requestSingleUpdate(new Criteria(), listener, main));
	}

	public void testLastKnownLocationThrows() {
		assertDenied(fine("gps"), () -> manager.getLastKnownLocation("gps"));
		assertDenied(fine("passive"), () -> manager.getLastKnownLocation("passive"));
		assertDenied(coarse("network"), () -> manager.getLastKnownLocation("network"));
	}

	public void testGetProviderThrows() {
		assertDenied(fine("gps"), () -> manager.getProvider("gps"));
		assertDenied(coarse("network"), () -> manager.getProvider("network"));
	}

	public void testGnssStatusThrows() {
		assertDenied(fine("gps"), () -> manager.registerGnssStatusCallback(new GnssStatus.Callback() {}, new Handler(main)));
		assertDeniedOnMain(fine("gps"), () -> manager.registerGnssStatusCallback(new GnssStatus.Callback() {}));
		assertDeniedOnMain(fine("gps"), () -> manager.addGpsStatusListener(event -> {}));
	}

	public void testReadsWithoutPermissions() {
		assertEquals(Collections.emptyList(), manager.getProviders(false));
		assertEquals(Collections.emptyList(), manager.getProviders(true));
		assertNull(manager.getBestProvider(new Criteria(), false));
		manager.isProviderEnabled("gps");
		assertEquals("passive", manager.getAllProviders().get(0));
	}

	public void testArgumentChecksComeFirst() {
		assertInvalid("invalid provider: null", () -> manager.requestLocationUpdates((String)null, 0, 0, listener, main));
		assertInvalid("invalid criteria: null", () -> manager.requestLocationUpdates(0, 0, (Criteria)null, listener, main));
		assertInvalid("invalid listener: null", () -> manager.requestLocationUpdates("gps", 0, 0, (LocationListener)null, main));
		assertInvalid("invalid provider: null", () -> manager.requestSingleUpdate((String)null, listener, main));
		assertInvalid("invalid provider: null", () -> manager.getLastKnownLocation(null));
		assertInvalid("invalid provider: null", () -> manager.getProvider(null));
		assertInvalid("invalid provider: null", () -> manager.isProviderEnabled(null));
		assertInvalid("invalid criteria: null", () -> manager.getProviders(null, false));
		assertInvalid("invalid criteria: null", () -> manager.getBestProvider(null, false));
		assertInvalid("invalid listener: null", () -> manager.removeUpdates((LocationListener)null));
	}
}

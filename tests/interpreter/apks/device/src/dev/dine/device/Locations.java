// SPDX-License-Identifier: MIT
package dev.dine.device;

import android.Manifest;
import android.atl.ATLTestHooks;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Criteria;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/* The location section, after the permissions' answer. Granted (headless): the providers, then a
 * test provider's fix through the test hooks; else AOSP's SecurityExceptions. */
class Locations implements LocationListener {
	private static final int ALL_FIELDS = 1 | 2 | 4 | 8 | 32 | 64 | 128;
	private final MainActivity activity;
	private final Handler handler;
	private final Runnable next;
	private LocationManager manager;

	Locations(MainActivity activity, Handler handler, Runnable next) {
		this.activity = activity;
		this.handler = handler;
		this.next = next;
	}

	private static String thrown(Runnable call) {
		try {
			call.run();
			return "returned";
		} catch (RuntimeException e) {
			return e.getClass().getSimpleName() + ": " + e.getMessage();
		}
	}

	void run() {
		manager = (LocationManager)activity.getSystemService(Context.LOCATION_SERVICE);
		if (activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
			MainActivity.log("location request-gps " + thrown(() -> manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0, 0, this, Looper.getMainLooper())));
			MainActivity.log("location last-network " + thrown(() -> manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)));
			MainActivity.log("location allowed-providers " + manager.getProviders(false));
			next.run();
			return;
		}
		MainActivity.log("location providers " + manager.getAllProviders());
		MainActivity.log("location enabled " + manager.isLocationEnabled());
		MainActivity.log("location passive-enabled " + manager.isProviderEnabled(LocationManager.PASSIVE_PROVIDER));
		MainActivity.log("location last-passive " + manager.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER));
		int index = ATLTestHooks.addLocationProvider(LocationManager.GPS_PROVIDER, Criteria.ACCURACY_FINE, Criteria.POWER_HIGH,
		                                             ATLTestHooks.PROVIDER_REQUIRES_SATELLITE | ATLTestHooks.PROVIDER_SUPPORTS_ALTITUDE
		                                                 | ATLTestHooks.PROVIDER_SUPPORTS_SPEED | ATLTestHooks.PROVIDER_SUPPORTS_BEARING);
		MainActivity.log("location test-provider " + index);
		manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0, 0, this);
		MainActivity.log("location requested " + ATLTestHooks.locationLog().trim().replace('\n', ';'));
		// the drain needs the main Looper free
		handler.post(() -> ATLTestHooks.locationFix(index, 50.45, 30.5, 180, 1.5f, 90, 4, 3, 0.5f, 10, ALL_FIELDS,
		                                            1700000000000L, SystemClock.elapsedRealtimeNanos()));
	}

	@Override
	public void onLocationChanged(Location location) {
		MainActivity.log("location fix " + location.getProvider() + " " + location.getLatitude() + " " + location.getLongitude()
		                 + " alt " + location.getAltitude() + " speed " + location.getSpeed() + " bearing " + location.getBearing()
		                 + " accuracy " + location.getAccuracy() + " vertical " + location.getVerticalAccuracyMeters()
		                 + " time " + location.getTime() + " on-main " + (Looper.myLooper() == Looper.getMainLooper()));
		manager.removeUpdates(this);
		MainActivity.log("location removed " + ATLTestHooks.locationLog().trim().replace('\n', ';'));
		next.run();
	}
}

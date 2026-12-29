// SPDX-License-Identifier: MIT
package dev.dine.permissionslegacy;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.Context;
import android.location.Criteria;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.Button;
import android.widget.LinearLayout;

/* Asks for gps fixes before its review's answer: the request is withheld, so it throws nothing, runs
 * no provider and gets no fix, until the grant; Fix then sends one 2 s after the withheld one. */
public class Locate extends Activity implements LocationListener {
	private static final int MIN_TIME_MS = 1000;
	private static final int HAS_ACCURACY = 8;
	private int index;
	private long first_ns;

	private static String log() {
		return "[" + ATLTestHooks.locationLog().trim().replace('\n', ';') + "]";
	}

	private void fix(double latitude, long elapsed_ns) {
		// a fix without accuracy is incomplete: AOSP drops it
		ATLTestHooks.locationFix(index, latitude, latitude, 0, 0, 0, 5, 0, 0, 0, HAS_ACCURACY, System.currentTimeMillis(), elapsed_ns);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		LocationManager manager = (LocationManager)getSystemService(Context.LOCATION_SERVICE);
		index = ATLTestHooks.addLocationProvider(LocationManager.GPS_PROVIDER, Criteria.ACCURACY_FINE, Criteria.POWER_HIGH,
		                                         ATLTestHooks.PROVIDER_REQUIRES_SATELLITE);
		manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, MIN_TIME_MS, 0, this);
		Main.log("locate registered " + Main.state(this) + " " + log());
		first_ns = SystemClock.elapsedRealtimeNanos();
		fix(1, first_ns);
		Main.log("locate sent 1");
		LinearLayout layout = new LinearLayout(this);
		layout.setOrientation(LinearLayout.VERTICAL);
		Button send = new Button(this);
		send.setText("Fix");
		send.setOnClickListener(v -> {
			Main.log("locate sent 2 " + Main.state(this) + " " + log());
			fix(2, first_ns + 2 * MIN_TIME_MS * 1000000L);
		});
		Button done = new Button(this);
		done.setText("Done");
		done.setOnClickListener(v -> finish());
		layout.addView(send);
		layout.addView(done);
		setContentView(layout);
	}

	@Override
	public void onLocationChanged(Location location) {
		Main.log("locate fix " + location.getLatitude());
	}
}

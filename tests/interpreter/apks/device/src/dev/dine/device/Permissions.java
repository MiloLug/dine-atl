// SPDX-License-Identifier: MIT
package dev.dine.device;

import android.Manifest;
import android.content.pm.PackageManager;
import java.util.Arrays;

/* The runtime permission section: location's checks and rationale, then one request for FINE and
 * COARSE, answered by the target's dialog script or tap. */
class Permissions {
	static final int REQUEST = 1;
	private static final String[] LOCATION = {Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
	private final MainActivity activity;
	private final Runnable next;

	Permissions(MainActivity activity, Runnable next) {
		this.activity = activity;
		this.next = next;
	}

	private static String name(int result) {
		return result == PackageManager.PERMISSION_GRANTED ? "granted" : "denied";
	}

	void run() {
		MainActivity.log("permissions check-fine " + name(activity.checkSelfPermission(LOCATION[0])));
		MainActivity.log("permissions check-coarse " + name(activity.checkSelfPermission(LOCATION[1])));
		MainActivity.log("permissions rationale-before " + activity.shouldShowRequestPermissionRationale(LOCATION[0]));
		activity.permissions = this;
		activity.requestPermissions(LOCATION, REQUEST);
	}

	void result(String[] permissions, int[] results) {
		StringBuilder names = new StringBuilder();
		for (int result : results)
			names.append(names.length() > 0 ? "," : "").append(name(result));
		MainActivity.log("permissions result " + Arrays.toString(permissions) + " " + names);
		MainActivity.log("permissions rationale-after " + activity.shouldShowRequestPermissionRationale(LOCATION[0]));
		next.run();
	}
}

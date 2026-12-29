// SPDX-License-Identifier: MIT
package dev.dine.permissionslegacy;

import android.Manifest;
import android.app.Activity;
import android.atl.ATLPermissions;
import android.atl.ATLTestHooks;
import android.os.Bundle;
import android.os.Handler;

/* A stored grant whose host request ended unanswered (Dine went to the background under iOS's
 * prompt): the next resume's review asks the host again, as the app itself can't. */
public class Again extends Activity {
	private static int asked;
	private static final Handler handler = new Handler();

	private static final Runnable poll = new Runnable() {
		@Override
		public void run() {
			if (ATLTestHooks.accessRequests(ATLPermissions.KIND_LOCATION) == 0) {
				handler.postDelayed(this, 20);
				return;
			}
			Main.log("again host asked " + ++asked);
			if (asked == 1) {
				ATLTestHooks.setForeground(false);
				ATLTestHooks.setForeground(true);
				handler.post(() -> current.recreate()); // after the ended wait's delivery
				handler.postDelayed(this, 20);
			} else {
				current.finish();
			}
		}
	};
	private static Again current;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		current = this;
		if (asked == 0) {
			ATLTestHooks.setAccess(ATLPermissions.KIND_LOCATION, ATLPermissions.ACCESS_UNDETERMINED);
			ATLTestHooks.setPermissionFlags(getPackageName(), Manifest.permission.ACCESS_FINE_LOCATION, ATLPermissions.GRANTED);
			ATLTestHooks.setPermissionFlags(getPackageName(), Manifest.permission.ACCESS_COARSE_LOCATION, ATLPermissions.GRANTED);
			handler.post(poll);
		}
		Main.log("again created " + Main.state(this));
	}
}

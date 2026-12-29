// SPDX-License-Identifier: MIT
package dev.dine.permissionslegacy;

import android.app.Activity;
import android.atl.ATLPermissions;
import android.atl.ATLTestHooks;
import android.os.Bundle;
import android.os.Handler;

/* Ends the app while its review's grant waits for the test host, which hasn't answered. */
public class Wait extends Activity {
	private final Handler handler = new Handler();

	private final Runnable poll = new Runnable() {
		@Override
		public void run() {
			if (ATLTestHooks.accessRequests(ATLPermissions.KIND_LOCATION) == 0) {
				handler.postDelayed(this, 20);
				return;
			}
			Main.log("wait host asked");
			finish();
		}
	};

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		ATLTestHooks.setAccess(ATLPermissions.KIND_LOCATION, ATLPermissions.ACCESS_UNDETERMINED);
		Main.log("wait created");
		handler.post(poll);
	}
}

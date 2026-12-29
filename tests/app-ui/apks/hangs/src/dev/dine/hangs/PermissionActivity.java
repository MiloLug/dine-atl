// SPDX-License-Identifier: MIT
package dev.dine.hangs;

import android.Manifest;
import android.app.Activity;
import android.atl.ATLPermissions;
import android.atl.ATLTestHooks;
import android.os.Bundle;
import android.os.SystemClock;

/* The person's answer to the system's question comes without another input. */
public class PermissionActivity extends Activity {
	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		ATLTestHooks.setAccess(ATLPermissions.KIND_MICROPHONE, ATLPermissions.ACCESS_UNDETERMINED);
		requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 1);
		Hang.log("ready");
		new Thread(() -> {
			while (ATLTestHooks.accessRequests(ATLPermissions.KIND_MICROPHONE) == 0)
				SystemClock.sleep(20);
			SystemClock.sleep(500);
			ATLTestHooks.setAccess(ATLPermissions.KIND_MICROPHONE, ATLPermissions.ACCESS_GRANTED);
		}).start();
	}

	@Override
	public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
		Hang.here("onRequestPermissionsResult");
	}
}

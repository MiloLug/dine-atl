// SPDX-License-Identifier: MIT
package dev.dine.crashesnative;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.os.Bundle;
import android.os.Handler;

/* Fails by itself, on the thread that delivers the devices' events. */
public class DeviceActivity extends Activity {
	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		new Handler().post(() -> ATLTestHooks.deliver(() -> { throw new IllegalStateException("in a delivery"); }, 1, true));
	}
}

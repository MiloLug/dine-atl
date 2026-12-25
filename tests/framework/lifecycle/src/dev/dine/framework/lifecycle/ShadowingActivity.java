// SPDX-License-Identifier: MIT
package dev.dine.framework.lifecycle;

import android.app.Activity;

// has a field named as one of android.app.Activity's private ones
public class ShadowingActivity extends Activity {
	private boolean finishing = true;
	volatile boolean resumed;

	@Override
	protected void onResume() {
		super.onResume();
		resumed = finishing;
	}
}

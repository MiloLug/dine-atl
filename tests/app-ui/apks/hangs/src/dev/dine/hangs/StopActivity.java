// SPDX-License-Identifier: MIT
package dev.dine.hangs;

import android.app.Activity;
import android.content.res.Configuration;

/* What the host sends during its onStop waits behind that. Hangs again in a change of the night mode. */
public class StopActivity extends Activity {
	@Override
	protected void onStop() {
		super.onStop();
		Hang.here("onStop");
	}

	@Override
	public void onConfigurationChanged(Configuration config) {
		super.onConfigurationChanged(config);
		Hang.here("a new configuration");
	}

	@Override
	protected void onPostResume() {
		super.onPostResume();
		Hang.log("ready");
	}
}

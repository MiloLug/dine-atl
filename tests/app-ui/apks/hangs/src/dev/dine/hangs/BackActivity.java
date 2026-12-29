// SPDX-License-Identifier: MIT
package dev.dine.hangs;

import android.app.Activity;

public class BackActivity extends Activity {
	@Override
	public void onBackPressed() {
		Hang.here("onBackPressed");
	}

	@Override
	protected void onPostResume() {
		super.onPostResume();
		Hang.log("ready");
	}
}

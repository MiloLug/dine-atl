// SPDX-License-Identifier: MIT
package dev.dine.hang;

import android.app.Activity;

public class ReturnActivity extends Activity {
	@Override
	protected void onRestart() {
		super.onRestart();
		Hang.here("onRestart");
	}

	@Override
	protected void onPostResume() {
		super.onPostResume();
		Hang.log("ready");
	}
}

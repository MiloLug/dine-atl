// SPDX-License-Identifier: MIT
package dev.dine.hangs;

import android.app.Activity;
import android.view.KeyEvent;

public class KeyActivity extends Activity {
	@Override
	public boolean onKeyDown(int code, KeyEvent event) {
		Hang.here("onKeyDown");
		return true;
	}

	@Override
	protected void onPostResume() {
		super.onPostResume();
		Hang.log("ready");
	}
}

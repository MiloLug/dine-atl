// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Activity;

public class ResumeActivity extends Activity {
	@Override
	protected void onResume() {
		super.onResume();
		CreateActivity.begin();
		throw new IllegalStateException("crash in onResume");
	}
}

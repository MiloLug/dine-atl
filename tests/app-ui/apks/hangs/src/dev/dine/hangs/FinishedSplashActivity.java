// SPDX-License-Identifier: MIT
package dev.dine.hangs;

import android.os.Bundle;

public class FinishedSplashActivity extends SplashActivity {
	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		finish();
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.nav;

import android.os.Bundle;

// Z: finishes in its onCreate
public class GoneActivity extends LoggingActivity {
	public GoneActivity() {
		super("Z");
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		finish();
	}
}

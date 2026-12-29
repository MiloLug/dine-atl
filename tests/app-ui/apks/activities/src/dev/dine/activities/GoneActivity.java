// SPDX-License-Identifier: MIT
package dev.dine.activities;

import android.os.Bundle;
import dev.dine.helpers.LoggingActivity;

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

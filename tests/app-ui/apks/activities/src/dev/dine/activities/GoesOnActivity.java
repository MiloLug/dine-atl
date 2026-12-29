// SPDX-License-Identifier: MIT
package dev.dine.activities;

import android.os.Bundle;
import android.os.Handler;
import dev.dine.helpers.LoggingActivity;

// G: the only activity finishes, and the app's main thread has work a second later
public class GoesOnActivity extends LoggingActivity {
	public GoesOnActivity() {
		super("G");
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		finish();
		new Handler().postDelayed(() -> {
			log("goes on");
			System.exit(3);
		}, 1000);
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;

// the app's own default handler ends it, as crash reporters do
public class OwnExitActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.begin();
		Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
			Log.i("crash", "crash handled " + error.getMessage());
			System.exit(7);
		});
		throw new IllegalStateException("crash under an exiting handler");
	}
}

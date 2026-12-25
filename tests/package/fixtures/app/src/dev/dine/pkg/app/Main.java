// SPDX-License-Identifier: MIT
package dev.dine.pkg.app;

import android.os.Bundle;
import android.provider.Settings;

// finishes at once, so a run of the app ends
public class Main extends android.app.Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		System.out.println("app: started");
		Thread.currentThread().interrupt(); // a file lock fails on an interrupted thread
		System.out.println("app: android_id " + Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID));
		if (!Thread.interrupted())
			throw new AssertionError("the interrupt is lost");
		finish();
	}
}

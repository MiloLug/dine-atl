// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Activity;
import android.app.AlertDialog;
import android.atl.ATLTestHooks;
import android.os.Bundle;
import android.os.SystemClock;

// crashes once the bystander APK's "go" says so, with its alert open
public class BackActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.begin();
		new AlertDialog.Builder(this).setTitle("Crash test").setPositiveButton("OK", null).show();
		new Thread(() -> {
			while (ATLTestHooks.shared.remove("crash") == null)
				SystemClock.sleep(50);
			runOnUiThread(() -> { throw new IllegalStateException("crash in the back"); });
		}, "crash-waiter").start();
	}
}

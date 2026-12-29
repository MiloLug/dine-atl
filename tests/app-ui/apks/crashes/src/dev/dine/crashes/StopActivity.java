// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;

/* It crashes 6 s after a Home, in the back, and needs no other app for it. */
public class StopActivity extends Activity {
	void fail() {
		throw new IllegalStateException("crash after a stop");
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.begin();
	}

	@Override
	protected void onPostResume() {
		super.onPostResume();
		Log.i("crash", "crash waits for a stop");
	}

	@Override
	protected void onStop() {
		super.onStop();
		new Handler().postDelayed(this::fail, 6000);
	}
}

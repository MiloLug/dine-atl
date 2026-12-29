// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;

/* It runs out of memory 6 s after a Home, in the back, and needs no other app for it. */
public class StopMemoryActivity extends Activity {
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
		new Handler().postDelayed(MemoryActivity::fill, 6000);
	}
}

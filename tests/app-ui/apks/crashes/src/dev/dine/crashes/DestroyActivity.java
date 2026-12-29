// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

// the crash comes on the way down, inside the finish
public class DestroyActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.begin();
		new Handler(Looper.getMainLooper()).post(this::finish);
	}

	@Override
	protected void onDestroy() {
		super.onDestroy();
		throw new IllegalStateException("crash in onDestroy");
	}
}

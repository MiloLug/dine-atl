// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Activity;
import android.os.AsyncTask;
import android.os.Bundle;

public class PoolActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.begin();
		AsyncTask.THREAD_POOL_EXECUTOR.execute(() -> {
			throw new IllegalStateException("crash in a pool");
		});
	}
}

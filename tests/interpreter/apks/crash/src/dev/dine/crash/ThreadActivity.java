// SPDX-License-Identifier: MIT
package dev.dine.crash;

import android.app.Activity;
import android.os.Bundle;
import android.os.Process;

// a thread of the lowest priority: the crash window must not take that over
public class ThreadActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.logCheckJni();
		new Thread() {
			@Override
			public void run() {
				Process.setThreadPriority(Process.THREAD_PRIORITY_LOWEST);
				throw new IllegalStateException("crash in a thread");
			}
		}.start();
	}
}

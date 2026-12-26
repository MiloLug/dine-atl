// SPDX-License-Identifier: MIT
package dev.dine.crash;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;

// no handler of its own, and a shutdown hook that would wait for the thread that dies
public class BuiltinHookActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.logCheckJni();
		final Thread main = Thread.currentThread();
		Runtime.getRuntime().addShutdownHook(new Thread() {
			@Override
			public void run() {
				Log.i("crash", "crash hook ran");
				try {
					main.join();
				} catch (InterruptedException e) {
				}
			}
		});
		throw new IllegalStateException("crash with a hook, no handler");
	}
}

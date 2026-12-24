// SPDX-License-Identifier: MIT
package dev.dine.crash;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;

// a shutdown hook that waits for the thread that dies
public class HookActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.logCheckJni();
		final Thread main = Thread.currentThread();
		Runtime.getRuntime().addShutdownHook(new Thread() {
			@Override
			public void run() {
				try {
					main.join();
				} catch (InterruptedException e) {
				}
			}
		});
		Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
			public void uncaughtException(Thread thread, Throwable error) {
				Log.i("crash", "crash handled " + error.getMessage());
			}
		});
		throw new IllegalStateException("crash with a hook");
	}
}

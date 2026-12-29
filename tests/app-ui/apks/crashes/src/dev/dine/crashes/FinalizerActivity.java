// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;

public class FinalizerActivity extends Activity {
	private static volatile boolean begun;

	private static class Hanging {
		@Override
		protected void finalize() {
			begun = true;
			while (true)
				SystemClock.sleep(1000);
		}
	}

	private static void leave() {
		new Hanging();
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.begin();
		leave();
		new Thread(() -> {
			while (!begun) {
				Runtime.getRuntime().gc(); // System.gc() waits for a runFinalization
				SystemClock.sleep(50);
			}
		}, "crash-collector").start();
	}
}

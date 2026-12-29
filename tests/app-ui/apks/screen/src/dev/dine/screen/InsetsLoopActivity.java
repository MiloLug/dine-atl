// SPDX-License-Identifier: MIT
package dev.dine.screen;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;

/* The listener androidx's ViewCompat sets below API 30: insets that differ from the last ones ask
 * for another dispatch. Counts the dispatches 1000 ms and 1500 ms after the first, logs
 * "nav: insets loop <n1> then <n2>" and finishes. */
public class InsetsLoopActivity extends Activity {
	private int dispatches;
	private WindowInsets last;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		final FrameLayout content = new FrameLayout(this);
		content.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
			public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
				if (dispatches++ == 0)
					count(content);
				if (!insets.equals(last)) {
					last = insets;
					v.requestApplyInsets();
				}
				return insets;
			}
		});
		setContentView(content);
	}

	private void count(View view) {
		final int[] first = new int[1];
		view.postDelayed(new Runnable() {
			public void run() {
				first[0] = dispatches;
			}
		}, 1000);
		view.postDelayed(new Runnable() {
			public void run() {
				Log.i("nav", "nav: insets loop " + first[0] + " then " + dispatches);
				finish();
			}
		}, 1500);
	}
}

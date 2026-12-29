// SPDX-License-Identifier: MIT
package dev.dine.activities;

import android.graphics.Rect;
import android.os.Bundle;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.TextView;
import dev.dine.helpers.LoggingActivity;
import java.util.Arrays;

/* B: clears the theme's FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS before the theme is read, so its color
 * stays unused until its first onResume draws it, light. Takes the gestures back along its right
 * edge with two 30 px wide rects, overlapping from y 200 to 540: past the bottom gesture strip of
 * the headless window, 540 px high. */
public class SecondActivity extends LoggingActivity {
	private boolean resumed;

	public SecondActivity() {
		super("B");
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
		super.onCreate(savedInstanceState);
		((TextView)content).setText("second");
		getWindow().setStatusBarColor(0xff2196f3);
		int width = getResources().getDisplayMetrics().widthPixels;
		content.setSystemGestureExclusionRects(Arrays.asList(new Rect(width - 30, 200, width, 300), new Rect(width - 30, 250, width, 540)));
	}

	@Override
	protected void onResume() {
		super.onResume();
		if (!resumed) {
			resumed = true;
			getWindow().getInsetsController().setSystemBarsAppearance(WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
			getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
		}
	}
}

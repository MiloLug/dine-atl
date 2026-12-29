// SPDX-License-Identifier: MIT
package dev.dine.appcode.graphics.view;

import android.content.Intent;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.View;
import android.widget.FrameLayout;

import dev.dine.appcode.helpers.WindowActivity;

public class DrawPaceTest extends android.test.InstrumentationTestCase {
	// headless has no display to wait for
	public void testASelfInvalidatingViewDrawsOncePerFrame() throws Exception {
		WindowActivity activity = (WindowActivity)getInstrumentation().startActivitySync(
		    new Intent(getInstrumentation().getTargetContext(), WindowActivity.class));
		int[] draws = {0};
		boolean[] over = {false};
		long start = SystemClock.uptimeMillis();
		getInstrumentation().runOnMainSync(() -> activity.root.addView(new View(activity) {
			@Override
			public void onDraw(Canvas canvas) {
				draws[0]++;
				if (!over[0])
					invalidate();
			}
		}, new FrameLayout.LayoutParams(40, 30)));
		Thread.sleep(1500);
		getInstrumentation().runOnMainSync(() -> {
			over[0] = true;
			long ms = SystemClock.uptimeMillis() - start;
			activity.finish();
			float frames = ms / 1000f * activity.getWindowManager().getDefaultDisplay().getRefreshRate();
			assertTrue(draws[0] + " draws in " + ms + " ms", draws[0] >= 10 && draws[0] <= frames * 1.1f);
		});
	}
}

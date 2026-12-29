// SPDX-License-Identifier: MIT
package dev.dine.appcode.graphics;

import android.content.Intent;
import android.graphics.Canvas;
import android.view.View;
import android.widget.FrameLayout;
import dev.dine.appcode.helpers.WindowActivity;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

@SuppressWarnings("deprecation")
public class DrawErrorTest extends android.test.InstrumentationTestCase {
	// some apps' views throw IllegalArgumentException from onDraw: ATL logs it and draws on
	public void testDrawErrorInAShownWindow() throws Exception {
		Intent intent = new Intent(getInstrumentation().getTargetContext(), WindowActivity.class);
		final WindowActivity activity = (WindowActivity)getInstrumentation().startActivitySync(intent);
		final Set<String> drew = Collections.synchronizedSet(new HashSet<String>());
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				activity.root.addView(new View(activity) {
					@Override
					public void onDraw(Canvas canvas) {
						drew.add("bad");
						throw new IllegalArgumentException("bad draw");
					}
				}, new FrameLayout.LayoutParams(40, 30));
				activity.root.addView(new View(activity) {
					@Override
					public void onDraw(Canvas canvas) {
						drew.add("later");
					}
				}, new FrameLayout.LayoutParams(40, 30));
			}
		});
		for (int i = 0; i < 100 && drew.size() < 2; i++)
			Thread.sleep(50);
		assertTrue("the throwing view drew", drew.contains("bad"));
		assertTrue("the later sibling drew", drew.contains("later"));
		final boolean[] ran = new boolean[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				ran[0] = true;
			}
		});
		assertTrue("the main thread runs on", ran[0]);
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.content.Context;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;

@SuppressWarnings("deprecation")
public class DisplayTest extends android.test.InstrumentationTestCase {
	public void testGetOrientationIsTheRotation() {
		Display display = display();
		assertEquals(display.getRotation(), display.getOrientation());
	}

	public void testGetMetricsFillsEveryField() {
		DisplayMetrics expected = getInstrumentation().getTargetContext().getResources().getDisplayMetrics();
		DisplayMetrics metrics = new DisplayMetrics();
		display().getMetrics(metrics);
		assertEquals(expected.widthPixels, metrics.widthPixels);
		assertEquals(expected.densityDpi, metrics.densityDpi);
		assertEquals(expected.density, metrics.density);
		assertEquals(expected.xdpi, metrics.xdpi);
		DisplayMetrics real = new DisplayMetrics();
		display().getRealMetrics(real);
		assertEquals(metrics, real);
	}

	private Display display() {
		WindowManager windows = (WindowManager)getInstrumentation().getTargetContext().getSystemService(Context.WINDOW_SERVICE);
		return windows.getDefaultDisplay();
	}
}

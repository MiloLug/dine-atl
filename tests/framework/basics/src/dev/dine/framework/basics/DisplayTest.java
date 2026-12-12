package dev.dine.framework.basics;

import android.content.Context;
import android.view.Display;
import android.view.WindowManager;

@SuppressWarnings("deprecation")
public class DisplayTest extends android.test.InstrumentationTestCase {
	public void testGetOrientationIsTheRotation() {
		WindowManager windows = (WindowManager)getInstrumentation().getTargetContext().getSystemService(Context.WINDOW_SERVICE);
		Display display = windows.getDefaultDisplay();
		assertEquals(display.getRotation(), display.getOrientation());
	}
}

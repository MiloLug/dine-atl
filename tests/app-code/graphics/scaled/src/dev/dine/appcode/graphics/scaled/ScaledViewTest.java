// SPDX-License-Identifier: MIT
package dev.dine.appcode.graphics.scaled;

import dev.dine.appcode.graphics.ViewDraw;

/* A view's recording at the phone's three px per point; gsk draws at one only. */
public class ScaledViewTest extends android.test.InstrumentationTestCase {
	public void testAtThreePxPerPoint() {
		getInstrumentation().runOnMainSync(() -> ViewDraw.checkScale(3));
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.content.Context;
import android.view.accessibility.AccessibilityManager;

public class AccessibilityManagerTest extends android.test.InstrumentationTestCase {
	// as AOSP with no accessibility timeout set: a flag raises a negative timeout to 0
	public void testRecommendedTimeout() {
		AccessibilityManager manager = (AccessibilityManager)getInstrumentation().getTargetContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
		assertEquals(5000, manager.getRecommendedTimeoutMillis(5000, AccessibilityManager.FLAG_CONTENT_TEXT | AccessibilityManager.FLAG_CONTENT_CONTROLS));
		assertEquals(0, manager.getRecommendedTimeoutMillis(-1, AccessibilityManager.FLAG_CONTENT_ICONS | AccessibilityManager.FLAG_CONTENT_TEXT));
		assertEquals(-1, manager.getRecommendedTimeoutMillis(-1, 0));
	}
}

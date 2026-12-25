// SPDX-License-Identifier: MIT
package dev.dine.framework.lifecycle;

import android.content.Intent;

/* The framework's natives read Activity's own fields, not the app's of the same name and type. */
public class ShadowedFieldTest extends android.test.InstrumentationTestCase {
	public void testAnActivityWithItsOwnFinishingFieldResumes() {
		Intent intent = new Intent(getInstrumentation().getTargetContext(), ShadowingActivity.class);
		ShadowingActivity activity = (ShadowingActivity)getInstrumentation().startActivitySync(intent);
		getInstrumentation().waitForIdleSync();
		assertTrue("onResume ran", activity.resumed);
		activity.finish();
		getInstrumentation().waitForIdleSync();
	}
}

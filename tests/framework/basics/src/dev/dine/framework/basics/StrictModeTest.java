// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.os.StrictMode;

// nothing is detected, and a policy that would end the app must not
public class StrictModeTest extends android.test.InstrumentationTestCase {
	private boolean readDisk() {
		return getInstrumentation().getTargetContext().getFilesDir().exists();
	}

	public void testAThreadPolicyCostsNothing() {
		StrictMode.ThreadPolicy before = StrictMode.getThreadPolicy();
		StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().penaltyDeath().build());
		assertTrue(readDisk());
		StrictMode.noteSlowCall("slow");
		assertEquals("a policy is not kept", before.toString(), StrictMode.getThreadPolicy().toString());
		StrictMode.ThreadPolicy old = StrictMode.allowThreadDiskWrites();
		assertTrue(readDisk());
		StrictMode.setThreadPolicy(old);
	}

	public void testAVmPolicyCostsNothing() {
		StrictMode.VmPolicy before = StrictMode.getVmPolicy();
		StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder(before)
		                           .detectActivityLeaks().detectLeakedClosableObjects().setClassInstanceLimit(StrictModeTest.class, 1).penaltyDeath().build());
		assertEquals("a policy is not kept", before.toString(), StrictMode.getVmPolicy().toString());
		StrictMode.enableDefaults();
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.appcode.permissions.legacy;

import android.atl.ATLPermissions;
import android.atl.ATLTestHooks;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

// targetSdk 22: the review of an app built before runtime permissions
public class ReviewTest extends android.test.InstrumentationTestCase {
	private static final long WAIT_MS = 5000;
	private static final String PKG = "dev.dine.appcode.permissions.legacy";
	private static final String MOTION = "android.permission.ACTIVITY_RECOGNITION";
	private static final String MICROPHONE = "android.permission.RECORD_AUDIO";

	private Context context;
	private ReviewActivity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		ATLTestHooks.takeAccess();
		try {
			ATLTestHooks.setAccess(ATLPermissions.KIND_MOTION, ATLPermissions.ACCESS_GRANTED);
			ATLTestHooks.setAccess(ATLPermissions.KIND_MICROPHONE, ATLPermissions.ACCESS_GRANTED);
			ATLTestHooks.resetPermissions(PKG);
		} catch (Throwable t) {
			ATLTestHooks.releaseAccess(); // JUnit 3 skips tearDown after a failed setUp
			throw t;
		}
	}

	@Override
	protected void tearDown() throws Exception {
		try {
			if (activity != null)
				activity.finish();
			getInstrumentation().waitForIdleSync();
			ATLTestHooks.resetPermissions(PKG);
		} finally {
			ATLTestHooks.releaseAccess();
		}
		super.tearDown();
	}

	private void review() throws Exception {
		ATLTestHooks.answerPermissions(PKG, "Deny", "Allow");
		activity = (ReviewActivity)getInstrumentation().startActivitySync(new Intent(context, ReviewActivity.class));
		for (long end = System.currentTimeMillis() + WAIT_MS; System.currentTimeMillis() < end && !reads(MICROPHONE); Thread.sleep(10)) {
		}
		assertTrue("microphone", reads(MICROPHONE));
		getInstrumentation().waitForIdleSync();
	}

	private boolean reads(String permission) {
		return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
	}

	public void testAnAllowedPermissionReadsGranted() throws Exception {
		review();
	}

	// a denial only sets the app op (AppPermissionGroup.revokeRuntimePermissions); an expected failure (:=bug-tracker::ATL-520=:)
	public void testADeniedPermissionReadsGranted() throws Exception {
		review();
		assertTrue(reads(MOTION));
	}
}

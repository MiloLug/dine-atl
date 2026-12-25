// SPDX-License-Identifier: MIT
package dev.dine.framework.permissionslegacy;

import android.atl.ATLPermissions;
import android.atl.ATLTestHooks;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// targetSdk 22: the resume's review asks each declared group, in the manifest's order, and the
// answers stand as a legacy app's grants
public class ReviewTest extends android.test.InstrumentationTestCase {
	private static final long WAIT_MS = 5000;
	private static final String PKG = "dev.dine.framework.permissionslegacy";
	private static final String MOTION = "android.permission.ACTIVITY_RECOGNITION";
	private static final String MICROPHONE = "android.permission.RECORD_AUDIO";
	private static final String MOTION_QUESTION = "Allow framework permissions legacy to access your physical activity? | Allow | Deny | -";
	private static final String MICROPHONE_QUESTION = "Allow framework permissions legacy to record audio? | Allow | Deny | -";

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

	public void testTheReviewAsksTheMicrophone() throws Exception {
		ATLTestHooks.answerPermissions(PKG, "Deny", "Allow");
		activity = (ReviewActivity)getInstrumentation().startActivitySync(new Intent(context, ReviewActivity.class));
		List<String> dialogs = new ArrayList<>();
		for (long end = System.currentTimeMillis() + WAIT_MS; System.currentTimeMillis() < end && dialogs.size() < 2; Thread.sleep(10))
			dialogs.addAll(ATLTestHooks.permissionDialogs(PKG));
		assertEquals(Arrays.asList(MOTION_QUESTION, MICROPHONE_QUESTION), dialogs);
		getInstrumentation().waitForIdleSync();
		assertEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(MICROPHONE));
		assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(MOTION));
	}
}

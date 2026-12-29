// SPDX-License-Identifier: MIT
package dev.dine.appcode.device.nopermission;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.HapticFeedbackConstants;
import android.view.View;
import dev.dine.appcode.helpers.HapticActivity;
import dev.dine.appcode.helpers.TestVibrator;

// An app without VIBRATE: the Vibrator throws as AOSP's VibratorService does, and a view's
// haptic feedback still plays, as PhoneWindowManager vibrates as the system.
public class VibratorTest extends android.test.InstrumentationTestCase {
	private Context context;
	private Vibrator vibrator;
	private TestVibrator test;
	private HapticActivity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		vibrator = (Vibrator)context.getSystemService(Context.VIBRATOR_SERVICE);
	}

	@Override
	protected void tearDown() throws Exception {
		if (activity != null)
			activity.finish();
		if (test != null)
			test.release();
		super.tearDown();
	}

	public void testNoNormalPermissionIsGrantedUnrequested() {
		PackageManager manager = context.getPackageManager();
		String name = context.getPackageName();
		assertEquals(PackageManager.PERMISSION_DENIED, manager.checkPermission(Manifest.permission.VIBRATE, name));
		assertEquals(PackageManager.PERMISSION_DENIED, manager.checkPermission(Manifest.permission.ACCESS_NETWORK_STATE, name));
		assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(Manifest.permission.VIBRATE));
	}

	public void testVibrateThrows() {
		vibrator.hasVibrator();
		vibrator.hasAmplitudeControl();
		try {
			vibrator.vibrate(10);
			fail("vibrate(long) without VIBRATE");
		} catch (SecurityException expected) {
			assertEquals("Requires VIBRATE permission", expected.getMessage());
		}
		try {
			vibrator.vibrate(VibrationEffect.createOneShot(10, VibrationEffect.DEFAULT_AMPLITUDE));
			fail("vibrate(VibrationEffect) without VIBRATE");
		} catch (SecurityException expected) {
		}
	}

	public void testCancelThrows() {
		try {
			vibrator.cancel();
			fail("cancel without VIBRATE");
		} catch (SecurityException expected) {
			assertEquals("cancelVibrate: Neither user " + context.getApplicationInfo().uid
			             + " nor current process has android.permission.VIBRATE.", expected.getMessage());
		}
	}

	public void testHapticFeedbackNeedsNoVibrate() throws Exception {
		test = new TestVibrator(false, -1);
		activity = (HapticActivity)getInstrumentation().startActivitySync(new Intent(context, HapticActivity.class));
		final View[] view = new View[1];
		getInstrumentation().runOnMainSync(() -> {
			view[0] = new View(activity);
			activity.root.addView(view[0]);
		});
		getInstrumentation().waitForIdleSync();
		final boolean[] done = new boolean[1];
		getInstrumentation().runOnMainSync(() -> done[0] = view[0].performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY));
		assertTrue(done[0]);
		assertTrue(test.heard(), test.heardInOrder("perform 0 1", "on 20"));
	}
}

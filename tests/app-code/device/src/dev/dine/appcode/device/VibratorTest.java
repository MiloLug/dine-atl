// SPDX-License-Identifier: MIT
package dev.dine.appcode.device;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.HapticFeedbackConstants;
import android.view.View;
import dev.dine.appcode.helpers.HapticActivity;
import dev.dine.appcode.helpers.TestVibrator;
import java.util.Arrays;

// The app's Vibrator, its permission, and View's haptic feedback as AOSP's PhoneWindowManager
// maps it, over the device slot's test vibrator. The patterns are ATL's framework-res's:
// config_virtualKeyVibePattern {0, 20}, config_longPressVibePattern {0, 30},
// config_clockTickVibePattern {0, 10}.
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
		if (test != null) {
			try {
				vibrator.cancel();
			} finally {
				test.release();
			}
		}
		super.tearDown();
	}

	private View attachedView() {
		activity = (HapticActivity)getInstrumentation().startActivitySync(new Intent(context, HapticActivity.class));
		final View[] view = new View[1];
		getInstrumentation().runOnMainSync(() -> {
			view[0] = new View(activity);
			activity.root.addView(view[0]);
		});
		getInstrumentation().waitForIdleSync();
		assertTrue(view[0].isAttachedToWindow());
		return view[0];
	}

	private boolean haptic(View view, int constant, int flags) {
		final boolean[] done = new boolean[1];
		getInstrumentation().runOnMainSync(() -> done[0] = view.performHapticFeedback(constant, flags));
		return done[0];
	}

	private void assertHeard(String... lines) {
		assertTrue("wanted " + Arrays.toString(lines) + ", heard:\n" + test.heard(), test.heardInOrder(lines));
	}

	public void testTheVibratorIsTheApps() throws Exception {
		assertNotNull(vibrator);
		assertSame(vibrator, context.getSystemService(Vibrator.class));
		assertSame(vibrator, context.getApplicationContext().getSystemService(Context.VIBRATOR_SERVICE));
	}

	public void testRequestedNormalPermissionsAreGranted() {
		PackageManager manager = context.getPackageManager();
		String name = context.getPackageName();
		assertEquals(PackageManager.PERMISSION_GRANTED, manager.checkPermission(Manifest.permission.VIBRATE, name));
		assertEquals(PackageManager.PERMISSION_GRANTED, manager.checkPermission(Manifest.permission.ACCESS_NETWORK_STATE, name));
		assertEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(Manifest.permission.VIBRATE));
		assertEquals("a normal one it declares", PackageManager.PERMISSION_GRANTED,
		             manager.checkPermission("dev.dine.appcode.device.NORMAL", name));
		assertEquals("a normal one it didn't request", PackageManager.PERMISSION_DENIED,
		             manager.checkPermission("android.permission.FOREGROUND_SERVICE", name));
		assertEquals("a dangerous one", PackageManager.PERMISSION_DENIED, manager.checkPermission(Manifest.permission.CAMERA, name));
	}

	public void testPackageInfoFlagsTheGrantedPermissions() throws Exception {
		PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), PackageManager.GET_PERMISSIONS);
		StringBuilder granted = new StringBuilder();
		for (int i = 0; i < info.requestedPermissions.length; i++) {
			if ((info.requestedPermissionsFlags[i] & PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0)
				granted.append(info.requestedPermissions[i]).append(' ');
		}
		assertEquals("android.permission.VIBRATE android.permission.ACCESS_NETWORK_STATE "
		             + "android.permission.CHANGE_NETWORK_STATE dev.dine.appcode.device.NORMAL ",
		             granted.toString());
	}

	public void testAOneShotPlaysAtItsAmplitude() throws Exception {
		test = new TestVibrator(true, -1);
		assertTrue(vibrator.hasVibrator());
		assertTrue(vibrator.hasAmplitudeControl());
		vibrator.vibrate(VibrationEffect.createOneShot(40, 100));
		assertHeard("off", "on 40", "amplitude 100", "off");
		test.forget();
		vibrator.vibrate(40);
		assertHeard("on 40", "amplitude 255", "off");
	}

	// AOSP plays haptic feedback's default amplitude resolved, so a default one-shot isn't the same
	// amplitude and replaces it
	public void testAShorterOneShotReplacesALongerDefaultOne() throws Exception {
		test = new TestVibrator(false, -1);
		vibrator.vibrate(900);
		assertHeard("on 900");
		vibrator.vibrate(50);
		assertHeard("on 900", "off", "on 50");
	}

	// AOSP takes a click for haptic feedback whatever its usage, so only an effect of no haptic
	// kind plays at an alarm's intensity
	public void testAnAlarmsEffectPlaysStrong() throws Exception {
		test = new TestVibrator(false, 25);
		AudioAttributes alarm = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build();
		vibrator.vibrate(VibrationEffect.get(VibrationEffect.RINGTONES[0]), alarm);
		assertHeard("perform 6 2");
		test.forget();
		vibrator.vibrate(VibrationEffect.get(VibrationEffect.RINGTONES[0]));
		assertHeard("perform 6 1");
		test.forget();
		vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK), alarm);
		assertHeard("perform 0 1");
	}

	public void testACancelStopsARepeatingWaveform() throws Exception {
		test = new TestVibrator(false, -1);
		vibrator.vibrate(new long[] {0, 20, 20}, 1);
		assertHeard("on 20", "on 20");
		vibrator.cancel();
		assertHeard("on 20", "on 20", "off");
	}

	public void testARepeatIndexOutOfThePatternThrows() {
		try {
			vibrator.vibrate(new long[] {0, 20}, 2);
			fail("a repeat past the pattern was accepted");
		} catch (ArrayIndexOutOfBoundsException expected) {
		}
	}

	public void testHapticFeedbackMapsAsAOSP() throws Exception {
		test = new TestVibrator(false, -1);
		View view = attachedView();
		Object[][] cases = {
			{HapticFeedbackConstants.VIRTUAL_KEY, new String[] {"perform 0 1", "on 20"}},
			{HapticFeedbackConstants.KEYBOARD_TAP, new String[] {"perform 0 1", "on 20"}},
			{HapticFeedbackConstants.LONG_PRESS, new String[] {"perform 5 1", "on 30"}},
			{HapticFeedbackConstants.REJECT, new String[] {"perform 1 1", "on 30", "on 30"}},
			{HapticFeedbackConstants.CONTEXT_CLICK, new String[] {"perform 2 1", "on 10"}},
			{HapticFeedbackConstants.CLOCK_TICK, new String[] {"perform 21 1", "perform 2 1"}},
			{HapticFeedbackConstants.KEYBOARD_RELEASE, new String[] {"perform 2 1"}},
			{HapticFeedbackConstants.CALENDAR_DATE, new String[] {"on 30"}},
		};
		for (Object[] c : cases) {
			test.forget();
			assertTrue("constant " + c[0], haptic(view, (Integer)c[0], HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING));
			assertHeard((String[])c[1]);
		}
		assertFalse("config_enableHapticTextHandle is false", haptic(view, HapticFeedbackConstants.TEXT_HANDLE_MOVE, 0));
		assertFalse("no such constant", haptic(view, 12345, 0));
	}

	public void testAnEffectTheDeviceHasPlaysWithoutItsFallback() throws Exception {
		test = new TestVibrator(false, 25);
		View view = attachedView();
		assertTrue(haptic(view, HapticFeedbackConstants.VIRTUAL_KEY, 0));
		assertHeard("perform 0 1", "off");
		assertFalse(test.heard(), test.heard().contains("on 20"));
	}

	public void testTheSettingsAndTheViewFlag() throws Exception {
		test = new TestVibrator(false, -1);
		View view = attachedView();
		assertTrue("haptic_feedback_enabled is 1", haptic(view, HapticFeedbackConstants.VIRTUAL_KEY, 0));
		view.setHapticFeedbackEnabled(false);
		assertFalse(view.isHapticFeedbackEnabled());
		assertFalse(haptic(view, HapticFeedbackConstants.VIRTUAL_KEY, 0));
		assertTrue(haptic(view, HapticFeedbackConstants.VIRTUAL_KEY, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING));
		View detached = new View(activity);
		assertFalse("a view in no window", haptic(detached, HapticFeedbackConstants.VIRTUAL_KEY, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING));
	}

	public void testALongClickGivesItsHaptic() throws Exception {
		test = new TestVibrator(false, 25);
		View view = attachedView();
		view.setOnLongClickListener(v -> true);
		final boolean[] handled = new boolean[1];
		getInstrumentation().runOnMainSync(() -> handled[0] = view.performLongClick());
		assertTrue(handled[0]);
		assertHeard("perform 5 1");
	}

	// PhoneWindowManager vibrates as the system: the app's cancel isn't the haptic's
	public void testTheAppsCancelLeavesAHaptic() throws Exception {
		test = new TestVibrator(false, -1);
		View view = attachedView();
		assertTrue(haptic(view, HapticFeedbackConstants.REJECT, 0));
		assertHeard("perform 1 1", "on 30");
		vibrator.cancel();
		assertHeard("perform 1 1", "on 30", "on 30");
	}
}

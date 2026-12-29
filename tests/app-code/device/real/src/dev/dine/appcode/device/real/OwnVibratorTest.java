// SPDX-License-Identifier: MIT
package dev.dine.appcode.device.real;

import android.atl.ATLTestHooks;
import android.content.Context;
import android.content.Intent;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.HapticFeedbackConstants;
import android.view.View;

import dev.dine.appcode.helpers.HapticActivity;

/* The phone's own vibrator; no test feels it. */
public class OwnVibratorTest extends android.test.InstrumentationTestCase {
	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ATLTestHooks.takeMachine();
	}

	@Override
	protected void tearDown() throws Exception {
		ATLTestHooks.releaseMachine();
		super.tearDown();
	}

	public void testItVibrates() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		Vibrator vibrator = (Vibrator)context.getSystemService(Context.VIBRATOR_SERVICE);
		assertTrue(vibrator.hasVibrator());
		assertTrue(vibrator.hasAmplitudeControl());
		vibrator.vibrate(VibrationEffect.createOneShot(20, VibrationEffect.DEFAULT_AMPLITUDE));
		HapticActivity activity = (HapticActivity)getInstrumentation().startActivitySync(new Intent(context, HapticActivity.class));
		getInstrumentation().runOnMainSync(() -> {
			View view = new View(activity);
			activity.root.addView(view);
			assertTrue(view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING));
			activity.finish();
		});
	}
}

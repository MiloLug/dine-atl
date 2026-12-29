// SPDX-License-Identifier: MIT
package dev.dine.appcode.device.none;

import android.Manifest;
import android.atl.ATLPermissions;
import android.atl.ATLTestHooks;
import android.content.Context;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.location.LocationManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.HapticFeedbackConstants;
import android.view.View;

import dev.dine.appcode.helpers.HapticActivity;

/* What Android answers on a machine without sensors, a vibrator and a receiver of positions. */
public class NoDevicesTest extends android.test.InstrumentationTestCase {
	private Context context;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		ATLTestHooks.takeMachine();
	}

	@Override
	protected void tearDown() throws Exception {
		ATLTestHooks.releaseMachine();
		super.tearDown();
	}

	public void testNoSensors() {
		SensorManager manager = (SensorManager)context.getSystemService(Context.SENSOR_SERVICE);
		// other suites' test sensors, vendor "dine", stay in the VM
		for (Sensor sensor : manager.getSensorList(Sensor.TYPE_ALL))
			assertEquals(sensor.toString(), "dine", sensor.getVendor());
		Sensor accelerometer = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
		assertTrue("" + accelerometer, accelerometer == null || accelerometer.getVendor().equals("dine"));
	}

	public void testNoVibrator() throws Exception {
		Vibrator vibrator = (Vibrator)context.getSystemService(Context.VIBRATOR_SERVICE);
		assertFalse(vibrator.hasVibrator());
		assertFalse(vibrator.hasAmplitudeControl());
		vibrator.vibrate(VibrationEffect.createOneShot(20, VibrationEffect.DEFAULT_AMPLITUDE));
		HapticActivity activity = (HapticActivity)getInstrumentation().startActivitySync(new Intent(context, HapticActivity.class));
		getInstrumentation().runOnMainSync(() -> {
			View view = new View(activity);
			activity.root.addView(view);
			assertTrue(view.isAttachedToWindow());
			assertFalse(view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING));
			activity.finish();
		});
	}

	public void testOnlyThePassiveProviderIsOn() {
		LocationManager manager = (LocationManager)context.getSystemService(Context.LOCATION_SERVICE);
		ATLTestHooks.setPermissionFlags(context.getPackageName(), Manifest.permission.ACCESS_FINE_LOCATION, ATLPermissions.GRANTED);
		try {
			assertEquals("[passive]", manager.getProviders(true).toString());
			assertNull(manager.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER));
		} finally {
			ATLTestHooks.resetPermissions(context.getPackageName());
		}
	}
}

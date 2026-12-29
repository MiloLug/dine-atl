// SPDX-License-Identifier: MIT
package dev.dine.appcode.device.nopermission;

import android.atl.ATLTestHooks;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

// targetSdk 27 without ACTIVITY_RECOGNITION: AOSP gives the step sensors to an app built before Q
public class StepSensorsTest extends android.test.InstrumentationTestCase {
	public void testTheStepCounterNeedsNoPermissionBeforeQ() throws Exception {
		SensorManager manager = (SensorManager)getInstrumentation().getTargetContext().getSystemService(Context.SENSOR_SERVICE);
		Sensor counter = null;
		synchronized (ATLTestHooks.class) { // the test hooks' sensors are the VM's: each name is added once
			for (int tries = 0; tries < 2 && counter == null; tries++) {
				for (Sensor sensor : manager.getSensorList(Sensor.TYPE_STEP_COUNTER)) {
					if (sensor.getName().equals("noperm step counter"))
						counter = sensor;
				}
				if (counter == null && tries == 0)
					assertTrue(ATLTestHooks.addSensor(Sensor.TYPE_STEP_COUNTER, "noperm step counter", "dine", 1, 100, 1, 0.5f, 0, 0) >= 0);
			}
		}
		assertNotNull(counter);
		assertEquals("android.permission.ACTIVITY_RECOGNITION", counter.getRequiredPermission());
		final CountDownLatch heard = new CountDownLatch(1);
		SensorEventListener listener = new SensorEventListener() {
			@Override
			public void onSensorChanged(SensorEvent event) {
				if (event.timestamp == 41)
					heard.countDown();
			}

			@Override
			public void onAccuracyChanged(Sensor sensor, int accuracy) {}
		};
		try {
			assertTrue(manager.registerListener(listener, counter, SensorManager.SENSOR_DELAY_NORMAL));
			assertEquals(1, ATLTestHooks.sensorQueues(counter.getHandle()));
			ATLTestHooks.sensorEvent(counter.getHandle(), 41, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, new float[] {3});
			assertTrue("no event", heard.await(5, TimeUnit.SECONDS));
		} finally {
			manager.unregisterListener(listener);
		}
	}
}

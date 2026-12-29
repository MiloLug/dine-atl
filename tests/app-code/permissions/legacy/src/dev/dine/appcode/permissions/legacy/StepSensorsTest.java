// SPDX-License-Identifier: MIT
package dev.dine.appcode.permissions.legacy;

import android.atl.ATLPermissions;
import android.atl.ATLTestHooks;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import java.util.ArrayList;
import java.util.List;

// targetSdk 22 with ACTIVITY_RECOGNITION: a denial withholds a step sensor's stream and events, a grant brings them back
public class StepSensorsTest extends android.test.InstrumentationTestCase {
	private static final long WAIT_MS = 5000;
	private static final String PKG = "dev.dine.appcode.permissions.legacy";
	private static final String MOTION = "android.permission.ACTIVITY_RECOGNITION";

	private SensorManager manager;
	private Sensor counter;
	private final List<Long> heard = new ArrayList<>();
	private final SensorEventListener listener = new SensorEventListener() {
		@Override
		public void onSensorChanged(SensorEvent event) {
			synchronized (heard) {
				heard.add(event.timestamp);
				heard.notifyAll();
			}
		}

		@Override
		public void onAccuracyChanged(Sensor sensor, int accuracy) {}
	};

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		manager = (SensorManager)getInstrumentation().getTargetContext().getSystemService(Context.SENSOR_SERVICE);
		synchronized (ATLTestHooks.class) { // the test hooks' sensors are the VM's: each name is added once
			for (int tries = 0; tries < 2 && counter == null; tries++) {
				for (Sensor sensor : manager.getSensorList(Sensor.TYPE_STEP_COUNTER)) {
					if (sensor.getName().equals("legacy step counter"))
						counter = sensor;
				}
				if (counter == null && tries == 0)
					assertTrue(ATLTestHooks.addSensor(Sensor.TYPE_STEP_COUNTER, "legacy step counter", "dine", 1, 100, 1, 0.5f, 0, 0) >= 0);
			}
		}
		assertNotNull(counter);
		ATLTestHooks.takeAccess();
		try {
			ATLTestHooks.setAccess(ATLPermissions.KIND_MOTION, ATLPermissions.ACCESS_GRANTED);
			ATLTestHooks.resetPermissions(PKG);
		} catch (Throwable t) {
			ATLTestHooks.releaseAccess(); // JUnit 3 skips tearDown after a failed setUp
			throw t;
		}
	}

	@Override
	protected void tearDown() throws Exception {
		try {
			manager.unregisterListener(listener);
			ATLTestHooks.resetPermissions(PKG);
		} finally {
			ATLTestHooks.releaseAccess();
		}
		super.tearDown();
	}

	private void await(long timestamp) throws InterruptedException {
		long end = System.currentTimeMillis() + WAIT_MS;
		synchronized (heard) {
			while (!heard.contains(timestamp)) {
				long left = end - System.currentTimeMillis();
				assertTrue("no event at " + timestamp + " in " + heard, left > 0);
				heard.wait(left);
			}
		}
	}

	public void testAGrantAfterADenialBringsTheEvents() throws Exception {
		ATLTestHooks.setPermissionFlags(PKG, MOTION, PackageManager.FLAG_PERMISSION_USER_SET);
		assertTrue(manager.registerListener(listener, counter, SensorManager.SENSOR_DELAY_NORMAL));
		assertEquals(0, ATLTestHooks.sensorQueues(counter.getHandle()));
		ATLTestHooks.sensorEvent(counter.getHandle(), 51, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, new float[] {1});
		ATLTestHooks.setPermissionFlags(PKG, MOTION, ATLPermissions.GRANTED);
		assertEquals(1, ATLTestHooks.sensorQueues(counter.getHandle()));
		ATLTestHooks.sensorEvent(counter.getHandle(), 52, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, new float[] {2});
		await(52);
		synchronized (heard) {
			assertEquals("[52]", heard.toString());
		}
	}

	public void testADenialWithholdsAgain() throws Exception {
		ATLTestHooks.setPermissionFlags(PKG, MOTION, ATLPermissions.GRANTED);
		assertTrue(manager.registerListener(listener, counter, SensorManager.SENSOR_DELAY_NORMAL));
		assertEquals(1, ATLTestHooks.sensorQueues(counter.getHandle()));
		ATLTestHooks.setPermissionFlags(PKG, MOTION, PackageManager.FLAG_PERMISSION_USER_SET);
		assertEquals(0, ATLTestHooks.sensorQueues(counter.getHandle()));
	}
}

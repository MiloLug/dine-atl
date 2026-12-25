// SPDX-License-Identifier: MIT
package dev.dine.framework.permissions;

import android.atl.ATLPermissions;
import android.atl.ATLTestHooks;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import java.util.ArrayList;
import java.util.List;

// AOSP's permission on the step sensors of an app targeting Q: ACTIVITY_RECOGNITION with the
// host's motion access behind it, and a grant lost while registered, over the test hooks' sensors
public class StepSensorsTest extends android.test.InstrumentationTestCase {
	private static final long WAIT_MS = 5000;
	private static final String PKG = "dev.dine.framework.permissions";
	private static final String MOTION = "android.permission.ACTIVITY_RECOGNITION";
	private static final int HIGH = SensorManager.SENSOR_STATUS_ACCURACY_HIGH;

	private SensorManager manager;
	private Sensor counter, detector, pressure;
	private final Heard heard = new Heard();

	// the timestamps a listener heard, in order
	static class Heard implements SensorEventListener {
		private final List<Long> timestamps = new ArrayList<>();

		@Override
		public synchronized void onSensorChanged(SensorEvent event) {
			timestamps.add(event.timestamp);
			notifyAll();
		}

		@Override
		public void onAccuracyChanged(Sensor sensor, int accuracy) {}

		synchronized void await(long timestamp) throws InterruptedException {
			long end = System.currentTimeMillis() + WAIT_MS;
			while (!timestamps.contains(timestamp)) {
				long left = end - System.currentTimeMillis();
				assertTrue("no event at " + timestamp + " in " + timestamps, left > 0);
				wait(left);
			}
		}

		synchronized String timestamps() {
			return timestamps.toString();
		}
	}

	// the test hooks' sensors are the VM's and stay: each name is added once
	static Sensor find(SensorManager manager, String name, int type, int minDelayUs) {
		synchronized (ATLTestHooks.class) {
			for (int tries = 0; tries < 2; tries++) {
				for (Sensor sensor : manager.getSensorList(Sensor.TYPE_ALL)) {
					if (sensor.getName().equals(name))
						return sensor;
				}
				if (tries == 0 && ATLTestHooks.addSensor(type, name, "dine", 1, 100, 1, 0.5f, minDelayUs, 0) < 0)
					throw new IllegalStateException("the test hooks' sensor list is full");
			}
			throw new IllegalStateException("the manager's list misses the added " + name);
		}
	}

	// the queues running the sensor's stream, once a drain or a check got there
	static void awaitQueues(Sensor sensor, int n) throws InterruptedException {
		for (long end = System.currentTimeMillis() + WAIT_MS; ATLTestHooks.sensorQueues(sensor.getHandle()) != n; Thread.sleep(10))
			assertTrue(sensor.getName() + ": " + ATLTestHooks.sensorQueues(sensor.getHandle()) + " queues, wanted " + n, System.currentTimeMillis() < end);
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		manager = (SensorManager)getInstrumentation().getTargetContext().getSystemService(Context.SENSOR_SERVICE);
		counter = find(manager, "permissions step counter", Sensor.TYPE_STEP_COUNTER, 0);
		detector = find(manager, "permissions step detector", Sensor.TYPE_STEP_DETECTOR, 0);
		pressure = find(manager, "permissions pressure", Sensor.TYPE_PRESSURE, 10000);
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
			manager.unregisterListener(heard);
			ATLTestHooks.resetPermissions(PKG);
		} finally {
			ATLTestHooks.releaseAccess();
		}
		super.tearDown();
	}

	private static void grant() {
		ATLTestHooks.setPermissionFlags(PKG, MOTION, ATLPermissions.GRANTED);
	}

	private boolean register(Sensor sensor) {
		return manager.registerListener(heard, sensor, SensorManager.SENSOR_DELAY_NORMAL);
	}

	private static void event(Sensor sensor, long timestamp) {
		ATLTestHooks.sensorEvent(sensor.getHandle(), timestamp, HIGH, new float[] {timestamp});
	}

	public void testTheStepSensorsNeedActivityRecognition() {
		assertEquals(MOTION, counter.getRequiredPermission());
		assertEquals(MOTION, detector.getRequiredPermission());
		assertEquals("", pressure.getRequiredPermission());
		assertFalse(register(counter));
		assertFalse(register(detector));
		assertEquals(0, ATLTestHooks.sensorQueues(counter.getHandle()));
		assertTrue("a sensor that needs no permission", register(pressure));
	}

	public void testAGrantLetsThemRun() throws Exception {
		grant();
		assertTrue(register(counter));
		assertTrue(register(detector));
		assertEquals(1, ATLTestHooks.sensorQueues(counter.getHandle()));
		event(counter, 11);
		heard.await(11);
	}

	public void testTheHostsDenialRefuses() {
		grant();
		ATLTestHooks.setAccess(ATLPermissions.KIND_MOTION, ATLPermissions.ACCESS_DENIED);
		assertFalse(register(counter));
	}

	// the host's denial sends the app no notice: the next event finds it out
	public void testAHostDenialWhileRegisteredWithholds() throws Exception {
		grant();
		assertTrue(register(counter));
		ATLTestHooks.setAccess(ATLPermissions.KIND_MOTION, ATLPermissions.ACCESS_DENIED);
		event(counter, 21);
		awaitQueues(counter, 0);
		ATLTestHooks.setAccess(ATLPermissions.KIND_MOTION, ATLPermissions.ACCESS_GRANTED);
		grant(); // as an answer does, it has the sensors checked again
		awaitQueues(counter, 1);
		event(counter, 22);
		heard.await(22);
		assertEquals("[22]", heard.timestamps());
	}

	// SensorService::flushSensor checks access itself: a denial no event found yet fails the flush
	public void testAFlushFindsAHostDenial() throws Exception {
		grant();
		assertTrue(register(counter));
		ATLTestHooks.setAccess(ATLPermissions.KIND_MOTION, ATLPermissions.ACCESS_DENIED);
		assertFalse(manager.flush(heard));
		assertEquals(0, ATLTestHooks.sensorQueues(counter.getHandle()));
	}

	public void testAResetWithholdsAtOnce() throws Exception {
		grant();
		assertTrue(register(counter));
		ATLTestHooks.resetPermissions(PKG);
		assertEquals(0, ATLTestHooks.sensorQueues(counter.getHandle()));
		assertFalse("a withheld sensor's flush", manager.flush(heard));
		event(counter, 31);
		grant();
		assertEquals(1, ATLTestHooks.sensorQueues(counter.getHandle()));
		event(counter, 32);
		heard.await(32);
		assertEquals("[32]", heard.timestamps());
	}
}

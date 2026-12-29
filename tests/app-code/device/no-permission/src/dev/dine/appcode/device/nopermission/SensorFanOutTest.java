// SPDX-License-Identifier: MIT
package dev.dine.appcode.device.nopermission;

import android.atl.ATLTestHooks;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import dev.dine.appcode.helpers.OneVm;
import java.util.HashSet;
import java.util.Set;

// One sensor's events reach every app that registered for it: in a VM of several apps (test
// app-code --one-vm; device and device/no-permission carry this class) each app registers, waits for the
// others, sends one event and waits for every app's.
public class SensorFanOutTest extends android.test.InstrumentationTestCase {
	private static final String[] CARRIERS = {"dev.dine.appcode.device", "dev.dine.appcode.device.nopermission"};
	private static final long WAIT_MS = 300000; // the other app may still run its earlier tests

	// the carriers this VM runs: each app's thread group is a child of the root group, named by its package
	private static Set<String> carriersHere() {
		ThreadGroup root = Thread.currentThread().getThreadGroup();
		while (root.getParent() != null)
			root = root.getParent();
		ThreadGroup[] groups = new ThreadGroup[256];
		int n = root.enumerate(groups, false);
		Set<String> here = new HashSet<>();
		for (int i = 0; i < n; i++) {
			for (String carrier : CARRIERS) {
				if (carrier.equals(groups[i].getName()))
					here.add(carrier);
			}
		}
		return here;
	}

	private static Sensor sensor(SensorManager manager) {
		synchronized (ATLTestHooks.class) {
			for (int tries = 0; tries < 2; tries++) {
				for (Sensor sensor : manager.getSensorList(Sensor.TYPE_ALL)) {
					if (sensor.getName().equals("fan-out"))
						return sensor;
				}
				if (tries == 0 && ATLTestHooks.addSensor(Sensor.TYPE_PRESSURE, "fan-out", "dine", 1, 1100, 0.01f, 0.5f, 10000, 0) < 0)
					throw new IllegalStateException("the test hooks' sensor list is full");
			}
			throw new IllegalStateException("the manager's list misses the fan-out sensor");
		}
	}

	public void testEveryAppGetsTheSensorsEvents() throws Exception {
		SensorManager manager = (SensorManager)getInstrumentation().getTargetContext().getSystemService(Context.SENSOR_SERVICE);
		Sensor sensor = sensor(manager);
		String me = getInstrumentation().getTargetContext().getPackageName();
		Set<String> apps = carriersHere();
		assertTrue("this app's thread group " + me + " in " + apps, apps.contains(me));
		for (String carrier : CARRIERS)
			assertTrue(carrier + " has ended", apps.contains(carrier) || !OneVm.started(carrier));
		final Set<Long> heard = new HashSet<>();
		SensorEventListener listener = new SensorEventListener() {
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
		assertTrue(manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL));
		try {
			long end = System.currentTimeMillis() + WAIT_MS;
			while (ATLTestHooks.sensorQueues(sensor.getHandle()) < apps.size()) {
				assertTrue("not every app registered: " + apps, System.currentTimeMillis() < end);
				Thread.sleep(10);
			}
			long mine = 1 + java.util.Arrays.asList(CARRIERS).indexOf(me);
			ATLTestHooks.sensorEvent(sensor.getHandle(), mine, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, new float[] {1013});
			Set<Long> wanted = new HashSet<>();
			for (String app : apps)
				wanted.add(1L + java.util.Arrays.asList(CARRIERS).indexOf(app));
			synchronized (heard) {
				while (!heard.containsAll(wanted)) {
					long left = end - System.currentTimeMillis();
					assertTrue("heard " + heard + ", wanted every app's " + wanted, left > 0);
					heard.wait(left);
				}
			}
		} finally {
			manager.unregisterListener(listener);
		}
	}
}

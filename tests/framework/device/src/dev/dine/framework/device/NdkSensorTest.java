// SPDX-License-Identifier: MIT
package dev.dine.framework.device;

import android.atl.ATLTestHooks;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

// an app's native sensor queue on its own thread's ALooper gets the events Java's listeners get
public class NdkSensorTest extends android.test.InstrumentationTestCase {
	private static final int WAIT_MS = 10000;

	private SensorManager manager() {
		return (SensorManager)getInstrumentation().getTargetContext().getSystemService(Context.SENSOR_SERVICE);
	}

	private static FutureTask<String[]> listen(final Sensor sensor, final int count) {
		FutureTask<String[]> events = new FutureTask<>(new Callable<String[]>() {
			@Override
			public String[] call() {
				return ATLTestHooks.ndkSensorEvents(sensor.getHandle(), 20000, count, WAIT_MS);
			}
		});
		new Thread(events).start();
		return events;
	}

	private static void awaitQueue(Sensor sensor, FutureTask<?> events) throws Exception {
		for (long end = System.currentTimeMillis() + WAIT_MS; ATLTestHooks.sensorQueues(sensor.getHandle()) == 0; Thread.sleep(5)) {
			if (events.isDone())
				events.get(); // its failure says more
			assertTrue("the native queue enabled the sensor", System.currentTimeMillis() < end);
		}
	}

	public void testEvents() throws Exception {
		Sensor sensor = TestSensors.find(manager(), "ndk accelerometer", Sensor.TYPE_ACCELEROMETER, 10000);
		FutureTask<String[]> events = listen(sensor, 3);
		awaitQueue(sensor, events);
		TestSensors.event(sensor, 5000000001L, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, 1, 2.5f, -9.75f);
		TestSensors.event(sensor, 5000000002L, SensorManager.SENSOR_STATUS_ACCURACY_LOW, 0, 0, 9.5f);
		Thread.sleep(50); // into another wake of the ALooper
		TestSensors.event(sensor, 5000000003L, SensorManager.SENSOR_STATUS_UNRELIABLE, 4, 5, 6);
		assertEquals("[5000000001 1 3 1 2.5 -9.75, 5000000002 1 1 0 0 9.5, 5000000003 1 0 4 5 6]",
		             Arrays.toString(events.get(WAIT_MS, TimeUnit.MILLISECONDS)));
		assertEquals("the queue is gone", 0, ATLTestHooks.sensorQueues(sensor.getHandle()));
	}

	// more than one ASensorEventQueue_getEvents takes
	public void testABurst() throws Exception {
		Sensor sensor = TestSensors.find(manager(), "ndk pressure", Sensor.TYPE_PRESSURE, 10000);
		FutureTask<String[]> events = listen(sensor, 100);
		awaitQueue(sensor, events);
		for (int i = 0; i < 100; i++)
			TestSensors.event(sensor, 1 + i, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, i);
		String[] heard = events.get(WAIT_MS, TimeUnit.MILLISECONDS);
		assertEquals(100, heard.length);
		for (int i = 0; i < 100; i++)
			assertTrue(heard[i], heard[i].startsWith((1 + i) + " 6 "));
	}

	// AOSP lists a step sensor to no app without its permission; native code here never sees one
	public void testAStepSensorIsNotListed() throws Exception {
		Sensor sensor = TestSensors.find(manager(), "ndk step counter", Sensor.TYPE_STEP_COUNTER, 0);
		assertNull(listen(sensor, 1).get(WAIT_MS, TimeUnit.MILLISECONDS));
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.appcode.device;

import android.atl.ATLTestHooks;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorEventListener2;
import android.hardware.SensorListener;
import android.hardware.SensorManager;
import android.hardware.TriggerEvent;
import android.hardware.TriggerEventListener;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

// SystemSensorManager's queues, driven by the test hooks' sensors and events as the device slot's
// backend would send them
public class SensorDispatchTest extends android.test.InstrumentationTestCase {
	private static final long WAIT_S = 5;

	private SensorManager manager;
	private Sensor accelerometer, gyroscope, rotation;
	private final List<Object> cleanups = new ArrayList<>();

	// an event as the listener saw it: SystemSensorManager reuses one SensorEvent per sensor
	static class Seen {
		final Sensor sensor;
		final float[] values;
		final int accuracy;
		final long timestamp;
		final Thread thread = Thread.currentThread();

		Seen(SensorEvent event) {
			sensor = event.sensor;
			values = event.values.clone();
			accuracy = event.accuracy;
			timestamp = event.timestamp;
		}
	}

	// what a listener heard, in order: "<name>@<timestamp>", "accuracy <name> <n>", "flushed <name>"
	static class Recorder implements SensorEventListener2 {
		private final List<String> heard = new ArrayList<>();
		private final List<Seen> events = new ArrayList<>();
		private CountDownLatch latch;

		synchronized CountDownLatch expect(int n) {
			return latch = new CountDownLatch(n);
		}

		@Override
		public synchronized void onSensorChanged(SensorEvent event) {
			heard.add(event.sensor.getName() + "@" + event.timestamp);
			events.add(new Seen(event));
			notifyAll();
			if (latch != null)
				latch.countDown();
		}

		@Override
		public synchronized void onAccuracyChanged(Sensor sensor, int accuracy) {
			heard.add("accuracy " + sensor.getName() + " " + accuracy);
		}

		@Override
		public synchronized void onFlushCompleted(Sensor sensor) {
			heard.add("flushed " + sensor.getName());
			if (latch != null)
				latch.countDown();
		}

		synchronized List<String> heard() {
			return new ArrayList<>(heard);
		}

		synchronized List<Seen> events() {
			return new ArrayList<>(events);
		}

		synchronized void awaitTimestamp(long timestamp) throws InterruptedException {
			long end = System.currentTimeMillis() + WAIT_S * 1000;
			while (events.isEmpty() || events.get(events.size() - 1).timestamp != timestamp) {
				long left = end - System.currentTimeMillis();
				assertTrue("no event at " + timestamp + " in " + heard, left > 0);
				wait(left);
			}
		}
	}

	@Override
	protected void setUp() {
		manager = (SensorManager)getInstrumentation().getTargetContext().getSystemService(Context.SENSOR_SERVICE);
		accelerometer = TestSensors.find(manager, "device accelerometer", Sensor.TYPE_ACCELEROMETER, 10000);
		gyroscope = TestSensors.find(manager, "device gyroscope", Sensor.TYPE_GYROSCOPE, 5000);
		rotation = TestSensors.find(manager, "device rotation", Sensor.TYPE_ROTATION_VECTOR, 10000);
	}

	@Override
	protected void tearDown() {
		for (Object cleanup : cleanups) {
			if (cleanup instanceof SensorEventListener)
				manager.unregisterListener((SensorEventListener)cleanup);
			else
				((HandlerThread)cleanup).quitSafely();
		}
	}

	private Recorder register(Handler handler, Sensor... sensors) {
		Recorder recorder = new Recorder();
		cleanups.add(recorder);
		for (Sensor sensor : sensors)
			assertTrue("registered " + sensor.getName(), manager.registerListener(recorder, sensor, SensorManager.SENSOR_DELAY_GAME, handler));
		return recorder;
	}

	private HandlerThread worker() {
		HandlerThread thread = new HandlerThread("sensor worker");
		thread.start();
		cleanups.add(thread);
		return thread;
	}

	private static void await(CountDownLatch latch, Recorder recorder) throws InterruptedException {
		assertTrue("heard only " + recorder.heard(), latch.await(WAIT_S, TimeUnit.SECONDS));
	}

	// a run of the main looper after the events of an injection ran there too
	private void settle(Handler handler) throws InterruptedException {
		final CountDownLatch ran = new CountDownLatch(1);
		handler.post(ran::countDown);
		assertTrue(ran.await(WAIT_S, TimeUnit.SECONDS));
	}

	public void testTheTestSensorsAreListed() {
		assertSame(accelerometer, manager.getSensorList(Sensor.TYPE_ALL).get(accelerometer.getHandle()));
		assertTrue(manager.getSensorList(Sensor.TYPE_GYROSCOPE).contains(gyroscope));
		assertEquals("dine", gyroscope.getVendor());
		assertEquals(5000, gyroscope.getMinDelay());
		assertEquals(Sensor.REPORTING_MODE_CONTINUOUS, gyroscope.getReportingMode());
		assertEquals(Sensor.STRING_TYPE_GYROSCOPE, gyroscope.getStringType());
		assertFalse(gyroscope.isWakeUpSensor());
	}

	public void testAnAddedSensorJoinsItsTypesList() {
		List<Sensor> before = manager.getSensorList(Sensor.TYPE_AMBIENT_TEMPERATURE); // a type no host has
		Sensor added = TestSensors.find(manager, "device temperature", Sensor.TYPE_AMBIENT_TEMPERATURE, 10000);
		assertTrue("listed before " + before, manager.getSensorList(Sensor.TYPE_AMBIENT_TEMPERATURE).contains(added));
		assertSame(added, manager.getDefaultSensor(Sensor.TYPE_AMBIENT_TEMPERATURE));
	}

	public void testTheManagerIsTheApps() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		assertSame(manager, context.getSystemService(SensorManager.class));
		assertSame(manager, context.getApplicationContext().getSystemService(Context.SENSOR_SERVICE));
	}

	public void testRegisteringNoSensorFails() {
		assertFalse(manager.registerListener(new Recorder(), null, SensorManager.SENSOR_DELAY_NORMAL));
		assertNull("a type no sensor has", manager.getDefaultSensor(Sensor.TYPE_RELATIVE_HUMIDITY));
	}

	public void testTwoSensorsOnOneListener() throws Exception {
		Recorder recorder = register(null, accelerometer, gyroscope);
		CountDownLatch latch = recorder.expect(2);
		TestSensors.event(accelerometer, 101, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, 1, 2, 3);
		TestSensors.event(gyroscope, 102, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, 4, 5, 6);
		await(latch, recorder);
		List<String> heard = recorder.heard();
		assertTrue(heard.toString(), heard.indexOf("device accelerometer@101") < heard.indexOf("device gyroscope@102"));
		Seen event = recorder.events().get(1);
		assertSame(gyroscope, event.sensor);
		assertEquals(3, event.values.length);
		assertEquals(6f, event.values[2]);
		assertEquals(SensorManager.SENSOR_STATUS_ACCURACY_HIGH, event.accuracy);
	}

	public void testUnregisteringOneSensor() throws Exception {
		Recorder recorder = register(null, accelerometer, gyroscope);
		manager.unregisterListener(recorder, accelerometer);
		assertEquals(0, ATLTestHooks.sensorQueues(accelerometer.getHandle()));
		assertEquals(1, ATLTestHooks.sensorQueues(gyroscope.getHandle()));
		CountDownLatch latch = recorder.expect(1);
		TestSensors.event(accelerometer, 201, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, 1, 2, 3);
		TestSensors.event(gyroscope, 202, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, 4, 5, 6);
		await(latch, recorder);
		settle(new Handler(Looper.getMainLooper()));
		for (String heard : recorder.heard())
			assertFalse("the unregistered sensor's event came: " + heard, heard.startsWith("device accelerometer@"));
		manager.unregisterListener(recorder);
		assertEquals(0, ATLTestHooks.sensorQueues(gyroscope.getHandle()));
	}

	public void testEventsComeOnTheListenersLooper() throws Exception {
		HandlerThread worker = worker();
		Recorder onWorker = register(new Handler(worker.getLooper()), gyroscope);
		Recorder onMain = register(null, gyroscope);
		CountDownLatch workerLatch = onWorker.expect(1), mainLatch = onMain.expect(1);
		TestSensors.event(gyroscope, 301, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, 0, 0, 0);
		await(workerLatch, onWorker);
		await(mainLatch, onMain);
		assertSame(worker, onWorker.events().get(0).thread);
		assertSame(Looper.getMainLooper().getThread(), onMain.events().get(0).thread);
	}

	public void testAnAccuracyChangeCallsOnAccuracyChanged() throws Exception {
		Recorder recorder = register(null, gyroscope);
		CountDownLatch latch = recorder.expect(3);
		TestSensors.event(gyroscope, 401, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, 0, 0, 0);
		TestSensors.event(gyroscope, 402, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, 0, 0, 0);
		TestSensors.event(gyroscope, 403, SensorManager.SENSOR_STATUS_ACCURACY_LOW, 0, 0, 0);
		await(latch, recorder);
		assertEquals(java.util.Arrays.asList("accuracy device gyroscope 3", "device gyroscope@401", "device gyroscope@402",
		                                     "accuracy device gyroscope 1", "device gyroscope@403"),
		             recorder.heard());
	}

	// a listener of the sensor on a worker whose Looper runs nothing until release counts down
	private Recorder registerBlocked(Sensor sensor, final CountDownLatch release) throws InterruptedException {
		Handler handler = new Handler(worker().getLooper());
		Recorder recorder = register(handler, sensor);
		final CountDownLatch blocked = new CountDownLatch(1);
		handler.post(() -> {
			blocked.countDown();
			try {
				release.await();
			} catch (InterruptedException e) {
			}
		});
		assertTrue(blocked.await(WAIT_S, TimeUnit.SECONDS));
		return recorder;
	}

	public void testABlockedQueueKeepsABurst() throws Exception {
		CountDownLatch release = new CountDownLatch(1);
		Recorder recorder = registerBlocked(gyroscope, release);
		final int sent = 200;
		for (int i = 1; i <= sent; i++)
			TestSensors.event(gyroscope, 2000 + i, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, i, 0, 0);
		release.countDown();
		recorder.awaitTimestamp(2000 + sent);
		List<Seen> events = recorder.events();
		assertEquals("kept of " + sent, sent, events.size());
		for (int i = 0; i < sent; i++)
			assertEquals("in order", 2000 + i + 1, events.get(i).timestamp);
	}

	public void testAFullQueueDropsItsOldestEvents() throws Exception {
		CountDownLatch release = new CountDownLatch(1);
		Recorder recorder = registerBlocked(gyroscope, release);
		final int sent = 3000;
		for (int i = 1; i <= sent; i++)
			TestSensors.event(gyroscope, 1000 + i, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, i, 0, 0);
		release.countDown();
		recorder.awaitTimestamp(1000 + sent);
		List<Seen> events = recorder.events();
		int kept = events.size();
		assertTrue("kept " + kept + " of " + sent, kept > 0 && kept < sent);
		assertEquals("the newest event", 1000 + sent, events.get(kept - 1).timestamp);
		assertEquals("the oldest kept", 1000 + sent - kept + 1, events.get(0).timestamp);
	}

	public void testFlushCompletesAfterTheEventsBefore() throws Exception {
		Recorder recorder = register(null, gyroscope);
		CountDownLatch latch = recorder.expect(3);
		TestSensors.event(gyroscope, 501, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, 0, 0, 0);
		assertTrue(manager.flush(recorder));
		TestSensors.event(gyroscope, 502, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, 0, 0, 0);
		await(latch, recorder);
		assertEquals(java.util.Arrays.asList("accuracy device gyroscope 3", "device gyroscope@501", "flushed device gyroscope",
		                                     "device gyroscope@502"),
		             recorder.heard());
		assertFalse("an unregistered listener", manager.flush(new Recorder()));
	}

	public void testValuesFollowTheSensorType() throws Exception {
		Recorder recorder = register(null, rotation);
		CountDownLatch latch = recorder.expect(1);
		TestSensors.event(rotation, 601, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, 0.1f, 0.2f, 0.3f, 0.927f, -1, 7, 7);
		await(latch, recorder);
		float[] values = recorder.events().get(0).values;
		assertEquals("TYPE_ROTATION_VECTOR's length", 5, values.length);
		assertEquals(-1f, values[4]);
	}

	// two one-shot sensors on one listener: the one that fired is disabled, the other waits
	public void testATriggerSensorFiresOnce() throws Exception {
		Sensor motion = TestSensors.find(manager, "device significant motion", Sensor.TYPE_SIGNIFICANT_MOTION, -1);
		Sensor stationary = TestSensors.find(manager, "device stationary", Sensor.TYPE_STATIONARY_DETECT, -1);
		assertEquals(Sensor.REPORTING_MODE_ONE_SHOT, motion.getReportingMode());
		final List<String> fired = new ArrayList<>();
		final CountDownLatch latch = new CountDownLatch(1);
		TriggerEventListener listener = new TriggerEventListener() {
			@Override
			public void onTrigger(TriggerEvent event) {
				fired.add(event.sensor.getName() + "@" + event.timestamp);
				latch.countDown();
			}
		};
		assertFalse("a one-shot sensor takes no SensorEventListener", manager.registerListener(new Recorder(), motion, SensorManager.SENSOR_DELAY_NORMAL));
		assertTrue(manager.requestTriggerSensor(listener, motion));
		assertTrue(manager.requestTriggerSensor(listener, stationary));
		try {
			TestSensors.event(motion, 801, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, 1);
			assertTrue(latch.await(WAIT_S, TimeUnit.SECONDS));
			assertEquals("disabled once it fired", 0, ATLTestHooks.sensorQueues(motion.getHandle()));
			assertEquals(1, ATLTestHooks.sensorQueues(stationary.getHandle()));
			TestSensors.event(motion, 802, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, 1);
			settle(new Handler(Looper.getMainLooper()));
			assertEquals(java.util.Arrays.asList("device significant motion@801"), fired);
		} finally {
			manager.cancelTriggerSensor(listener, stationary);
		}
		assertEquals(0, ATLTestHooks.sensorQueues(stationary.getHandle()));
	}

	public void testATriggerNeedsAOneShotSensor() {
		TriggerEventListener listener = new TriggerEventListener() {
			@Override
			public void onTrigger(TriggerEvent event) {}
		};
		assertFalse("a continuous sensor", manager.requestTriggerSensor(listener, gyroscope));
		try {
			manager.requestTriggerSensor(listener, null);
			fail("a null sensor");
		} catch (IllegalArgumentException expected) {
		}
		assertFalse(manager.isDynamicSensorDiscoverySupported());
	}

	@SuppressWarnings("deprecation")
	public void testTheLegacyListener() throws Exception {
		final CountDownLatch latch = new CountDownLatch(1);
		final int[] heard = new int[1];
		SensorListener listener = new SensorListener() {
			@Override
			public void onSensorChanged(int sensor, float[] values) {
				heard[0] |= sensor;
				latch.countDown();
			}

			@Override
			public void onAccuracyChanged(int sensor, int accuracy) {}
		};
		assertTrue(manager.registerListener(listener, SensorManager.SENSOR_ACCELEROMETER));
		try {
			TestSensors.event(manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), 701, SensorManager.SENSOR_STATUS_ACCURACY_HIGH, 0, 0, 9.8f);
			assertTrue(latch.await(WAIT_S, TimeUnit.SECONDS));
			assertEquals(SensorManager.SENSOR_ACCELEROMETER, heard[0]);
		} finally {
			manager.unregisterListener(listener);
		}
	}
}

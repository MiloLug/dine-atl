// SPDX-License-Identifier: MIT
package dev.dine.appcode.device.real;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/* The phone's own sensors, read lying still and face up. Nothing here needs the room's magnetic field, which bends its
 * heading by tens of degrees: the rotation vector is held against gravity and TYPE_ORIENTATION. What this can't show (the
 * heading, a turn's and a tilt's signs) the device app's "device by hand" shows a person. */
public class OwnSensorsTest extends android.test.InstrumentationTestCase implements SensorEventListener {
	private static final int COLLECT_MS = 1000;
	private static final int QUIET_MS = 500; // unregister stops events within it
	private static final int AVERAGED = 10; // the last events of each sensor
	private static final int[] MOTION = {Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GRAVITY, Sensor.TYPE_LINEAR_ACCELERATION,
	                                     Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_MAGNETIC_FIELD, Sensor.TYPE_ORIENTATION};

	private SensorManager manager;
	private final Map<Integer, List<float[]>> events = new TreeMap<>();
	private final List<Long> lagsMs = new ArrayList<>(); // |the receipt's elapsedRealtimeNanos - the event's timestamp|

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		manager = (SensorManager)getInstrumentation().getTargetContext().getSystemService(Context.SENSOR_SERVICE);
	}

	@Override
	protected void tearDown() throws Exception {
		manager.unregisterListener(this);
		super.tearDown();
	}

	@Override
	public synchronized void onSensorChanged(SensorEvent event) {
		events.computeIfAbsent(event.sensor.getType(), type -> new ArrayList<>()).add(event.values.clone());
		lagsMs.add(Math.abs(SystemClock.elapsedRealtimeNanos() - event.timestamp) / 1000000);
	}

	@Override
	public void onAccuracyChanged(Sensor sensor, int accuracy) {}

	private synchronized int count() {
		return lagsMs.size();
	}

	private float[] average(int type) {
		List<float[]> of = events.get(type);
		List<float[]> last = of.subList(Math.max(0, of.size() - AVERAGED), of.size());
		float[] sum = new float[3];
		for (float[] values : last) {
			for (int i = 0; i < 3; i++)
				sum[i] += values[i] / last.size();
		}
		return sum;
	}

	private float[] last(int type) {
		List<float[]> of = events.get(type);
		return of.get(of.size() - 1);
	}

	private static double norm(float[] values, int n) {
		double sum = 0;
		for (int i = 0; i < n; i++)
			sum += values[i] * values[i];
		return Math.sqrt(sum);
	}

	public void testTheList() {
		// other suites' test sensors, vendor "dine", stay in the VM
		List<Integer> types = manager.getSensorList(Sensor.TYPE_ALL).stream().filter(sensor -> !sensor.getVendor().equals("dine"))
		                          .map(Sensor::getType).collect(Collectors.toList());
		assertEquals(Arrays.asList(1, 4, 2, 9, 10, 11, 15, 3, 6, 19, 18), types);
	}

	public void testSixMotionSensorsAtOnce() throws Exception {
		for (int type : MOTION)
			assertTrue("type " + type, manager.registerListener(this, manager.getDefaultSensor(type), SensorManager.SENSOR_DELAY_GAME,
			                                                    new Handler(Looper.getMainLooper())));
		Thread.sleep(COLLECT_MS);
		manager.unregisterListener(this);
		Thread.sleep(QUIET_MS);
		int heard = count();
		Thread.sleep(QUIET_MS);
		assertEquals("events after the unregister", heard, count());

		synchronized (this) {
			assertEquals("the sensors that sent events", MOTION.length, events.size());
			// the median: one stall of the main thread delays a few events
			Collections.sort(lagsMs);
			assertTrue("the events' time stamps are " + lagsMs.get(lagsMs.size() / 2) + " ms off", lagsMs.get(lagsMs.size() / 2) <= 100);
			float[] accelerometer = average(Sensor.TYPE_ACCELEROMETER), gravity = average(Sensor.TYPE_GRAVITY),
			        linear = average(Sensor.TYPE_LINEAR_ACCELERATION), rotation = last(Sensor.TYPE_ROTATION_VECTOR);
			assertEquals("gravity", 9.81, norm(gravity, 3), 0.5);
			assertEquals("face up", 9.81, accelerometer[2], 1.5);
			for (int i = 0; i < 3; i++)
				assertEquals("accelerometer = gravity + linear acceleration, axis " + i, accelerometer[i], gravity[i] + linear[i], 1.0);
			assertEquals("the rotation vector's norm", 1, norm(rotation, 4), 0.01);

			float[] r = new float[9];
			SensorManager.getRotationMatrixFromVector(r, rotation);
			for (int i = 0; i < 3; i++)
				assertEquals("the rotation vector's up is gravity's, axis " + i, gravity[i] / norm(gravity, 3), r[6 + i], 0.05);
			// getOrientation's azimuth is TYPE_ORIENTATION's; its pitch and roll aren't: those are AOSP's OrientationSensor's
			double[] want = {Math.toDegrees(SensorManager.getOrientation(r, new float[3])[0]), Math.toDegrees(Math.atan2(-r[7], r[8])),
			                 Math.toDegrees(Math.asin(r[6]))};
			float[] orientation = last(Sensor.TYPE_ORIENTATION);
			for (int i = 0; i < 3; i++) {
				double error = Math.abs(orientation[i] - want[i]) % 360;
				assertEquals("TYPE_ORIENTATION, value " + i, 0, Math.min(error, 360 - error), 1);
			}
		}
	}
}

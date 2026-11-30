package dev.dine.device;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/* The sensors section: the list, the null answers of a machine without an accelerometer, and on
 * one with the motion sensors (the phone) their events, read lying still and face up:
 * device:main-ios grades the numbers. The azimuth is logged: a frame error hides at some headings. */
class Sensors implements SensorEventListener {
	private static final int COLLECT_MS = 1000;
	private static final int QUIET_MS = 500; // unregister stops events within it
	private static final int AVERAGED = 10; // the last events of each sensor

	private final SensorManager manager;
	private final Handler handler;
	private final Runnable next;
	private final List<float[]> accelerometer = new ArrayList<>(), gravity = new ArrayList<>(),
	                            linear = new ArrayList<>(), rotation = new ArrayList<>(),
	                            magnetic = new ArrayList<>(), orientation = new ArrayList<>();
	private final List<Long> lagsNs = new ArrayList<>(); // |elapsedRealtimeNanos at receipt - the event's timestamp|

	Sensors(Context context, Handler handler, Runnable next) {
		this.manager = (SensorManager)context.getSystemService(Context.SENSOR_SERVICE);
		this.handler = handler;
		this.next = next;
	}

	void run() {
		StringBuilder types = new StringBuilder();
		List<Sensor> list = manager.getSensorList(Sensor.TYPE_ALL);
		for (Sensor sensor : list)
			types.append(types.length() == 0 ? " " : ",").append(sensor.getType());
		MainActivity.log("sensors list " + list.size() + types);
		Sensor accel = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
		MainActivity.log("sensors register-null " + manager.registerListener(this, null, SensorManager.SENSOR_DELAY_NORMAL));
		if (accel == null) {
			MainActivity.log("sensors accelerometer null");
			next.run();
			return;
		}
		Sensor[] motion = {accel, manager.getDefaultSensor(Sensor.TYPE_GRAVITY),
		                   manager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION),
		                   manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR),
		                   manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD),
		                   manager.getDefaultSensor(Sensor.TYPE_ORIENTATION)};
		for (Sensor sensor : motion) {
			if (sensor != null)
				manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
		}
		handler.postDelayed(this::collected, COLLECT_MS);
	}

	@Override
	public void onSensorChanged(SensorEvent event) {
		List<float[]> into;
		switch (event.sensor.getType()) {
			case Sensor.TYPE_ACCELEROMETER:
				into = accelerometer;
				break;
			case Sensor.TYPE_GRAVITY:
				into = gravity;
				break;
			case Sensor.TYPE_LINEAR_ACCELERATION:
				into = linear;
				break;
			case Sensor.TYPE_ROTATION_VECTOR:
				into = rotation;
				break;
			case Sensor.TYPE_MAGNETIC_FIELD:
				into = magnetic;
				break;
			case Sensor.TYPE_ORIENTATION:
				into = orientation;
				break;
			default:
				return;
		}
		into.add(event.values.clone());
		lagsNs.add(Math.abs(SystemClock.elapsedRealtimeNanos() - event.timestamp));
	}

	@Override
	public void onAccuracyChanged(Sensor sensor, int accuracy) {}

	private static float[] average(List<float[]> events) {
		float[] sum = new float[3];
		int from = Math.max(0, events.size() - AVERAGED);
		for (float[] values : events.subList(from, events.size())) {
			for (int i = 0; i < 3; i++)
				sum[i] += values[i] / (events.size() - from);
		}
		return sum;
	}

	private static String format(String format, Object... args) {
		return String.format(Locale.ROOT, format, args);
	}

	private void collected() {
		manager.unregisterListener(this);
		MainActivity.log(format("sensors events accelerometer %d gravity %d linear %d rotation %d",
		                        accelerometer.size(), gravity.size(), linear.size(), rotation.size()));
		if (!gravity.isEmpty()) {
			float[] g = average(gravity);
			MainActivity.log(format("sensors gravity %.3f", Math.sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2])));
		}
		if (!rotation.isEmpty()) {
			float[] q = rotation.get(rotation.size() - 1);
			MainActivity.log(format("sensors rotation-norm %.4f", Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3])));
		}
		MainActivity.log(format("sensors events magnetic %d orientation %d", magnetic.size(), orientation.size()));
		if (!accelerometer.isEmpty())
			MainActivity.log(format("sensors accelerometer-z %.2f", average(accelerometer)[2]));
		if (!lagsNs.isEmpty()) {
			// the median: one stall of the main thread delays a few events
			java.util.Collections.sort(lagsNs);
			MainActivity.log(format("sensors stamp-lag-ms %d", lagsNs.get(lagsNs.size() / 2) / 1000000));
		}
		if (!magnetic.isEmpty()) {
			float[] b = average(magnetic);
			MainActivity.log(format("sensors magnetic-norm %.1f", Math.sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2])));
		}
		frame();
		if (!accelerometer.isEmpty() && !gravity.isEmpty() && !linear.isEmpty()) {
			float[] a = average(accelerometer), g = average(gravity), l = average(linear);
			float worst = 0;
			for (int i = 0; i < 3; i++)
				worst = Math.max(worst, Math.abs(a[i] - g[i] - l[i]));
			MainActivity.log(format("sensors sum-error %.3f", worst));
		}
		handler.postDelayed(() -> {
			int quiet = count();
			handler.postDelayed(() -> {
				MainActivity.log("sensors after-unregister " + (count() - quiet));
				next.run();
			}, QUIET_MS);
		}, QUIET_MS);
	}

	private int count() {
		return accelerometer.size() + gravity.size() + linear.size() + rotation.size() + magnetic.size() + orientation.size();
	}

	// the rotation vector's and the orientation sensor's frame against the one gravity and the
	// magnetic field give (SensorManager.getRotationMatrix)
	private void frame() {
		if (gravity.isEmpty() || magnetic.isEmpty())
			return;
		float[] r = new float[9];
		if (!SensorManager.getRotationMatrix(r, null, average(gravity), average(magnetic)))
			return;
		if (!rotation.isEmpty()) {
			float[] fromVector = new float[9];
			SensorManager.getRotationMatrixFromVector(fromVector, rotation.get(rotation.size() - 1));
			float worst = 0;
			for (int i = 0; i < 9; i++)
				worst = Math.max(worst, Math.abs(fromVector[i] - r[i]));
			MainActivity.log(format("sensors frame-error %.3f", worst));
		}
		// getOrientation's azimuth is TYPE_ORIENTATION's; its pitch and roll aren't, so those are
		// AOSP's OrientationSensor's on that frame
		double azimuth = Math.toDegrees(SensorManager.getOrientation(r, new float[3])[0]);
		azimuth = azimuth < 0 ? azimuth + 360 : azimuth;
		MainActivity.log(format("sensors azimuth %.0f", azimuth));
		if (!orientation.isEmpty()) {
			double[] want = {azimuth, Math.toDegrees(Math.atan2(-r[7], r[8])), Math.toDegrees(Math.asin(r[6]))};
			float[] got = orientation.get(orientation.size() - 1);
			double worst = 0;
			for (int i = 0; i < 3; i++) {
				double error = Math.abs(got[i] - want[i]);
				worst = Math.max(worst, Math.min(error, 360 - error));
			}
			MainActivity.log(format("sensors orientation-error %.1f", worst));
		}
	}
}

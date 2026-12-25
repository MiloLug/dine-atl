// SPDX-License-Identifier: MIT
package dev.dine.device;

import android.app.Activity;
import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Handler;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.HapticFeedbackConstants;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

/* For the checks a person makes on the phone (no row starts it): a 100 ms vibration and a key's
 * haptic on buttons, the default network's callbacks while Wi-Fi goes off and on, the motion
 * sensors' values on screen while the phone is tilted and turned, location fixes after the
 * location button's question (gps with Precise, network without), and air pressure and steps after
 * the motion sensors button (targetSdk 27 needs no permission for them; the activity recognition
 * button asks it first). Either button can bring iOS's one-time Motion prompt. Lines start
 * "device: by-hand ". */
public class ByHandActivity extends Activity implements SensorEventListener {
	private static final int SHOW_MS = 200;
	private static final int LOG_MS = 1000;

	private static final int LOCATION_REQUEST = 1;
	private static final int MOTION_REQUEST = 2;
	private SensorManager sensors;
	private LocationManager locations;
	private String location = "none";
	private String asked = "none";
	private int answers;
	private final LocationListener location_listener = new LocationListener() {
		@Override
		public void onLocationChanged(Location fix) {
			location = format("%s %.5f %.5f ±%.0f m", fix.getProvider(), fix.getLatitude(), fix.getLongitude(), fix.getAccuracy());
			log("location " + location);
		}

		@Override
		public void onProviderEnabled(String provider) {
			log("location enabled " + provider);
		}

		@Override
		public void onProviderDisabled(String provider) {
			location = provider + " disabled";
			log("location disabled " + provider);
		}
	};
	private ConnectivityManager connectivity;
	private ConnectivityManager.NetworkCallback callback;
	private final Handler handler = new Handler();
	private final float[] accelerometer = new float[3], gyroscope = new float[3], magnetic = new float[3],
	                      orientation = new float[3], rotation = new float[5];
	private float pressure = Float.NaN, steps = Float.NaN;
	private int detected;
	private TextView readout;
	private String network = "none";
	private int restrict = -1;
	private long lastLog;

	static void log(String line) {
		MainActivity.log("by-hand " + line);
	}

	private static String format(String format, Object... args) {
		return String.format(Locale.ROOT, format, args);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		LinearLayout layout = new LinearLayout(this);
		layout.setOrientation(LinearLayout.VERTICAL);
		Vibrator vibrator = (Vibrator)getSystemService(Context.VIBRATOR_SERVICE);
		Button vibrate = new Button(this);
		vibrate.setText("vibrate 100 ms");
		vibrate.setOnClickListener(v -> {
			vibrator.vibrate(VibrationEffect.createOneShot(100, VibrationEffect.DEFAULT_AMPLITUDE));
			log("vibrate 100");
		});
		Button haptic = new Button(this);
		haptic.setText("key haptic");
		haptic.setOnClickListener(v -> log("haptic " + v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)));
		Button locate = new Button(this);
		locate.setText("location");
		locate.setOnClickListener(v -> requestPermissions(new String[] {Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
		                                                  LOCATION_REQUEST));
		Button recognition = new Button(this);
		recognition.setText("activity recognition");
		recognition.setOnClickListener(v -> requestPermissions(new String[] {Manifest.permission.ACTIVITY_RECOGNITION}, MOTION_REQUEST));
		Button motion = new Button(this);
		motion.setText("motion sensors");
		motion.setOnClickListener(v -> {
			StringBuilder registered = new StringBuilder("motion registered");
			for (int type : new int[] {Sensor.TYPE_PRESSURE, Sensor.TYPE_STEP_COUNTER, Sensor.TYPE_STEP_DETECTOR}) {
				Sensor sensor = sensors.getDefaultSensor(type);
				registered.append(' ').append(type).append(' ').append(sensor != null && sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI));
			}
			log(registered.toString());
		});
		readout = new TextView(this);
		layout.addView(vibrate);
		layout.addView(haptic);
		layout.addView(locate);
		layout.addView(recognition);
		layout.addView(motion);
		layout.addView(readout);
		setContentView(layout);

		sensors = (SensorManager)getSystemService(Context.SENSOR_SERVICE);
		for (int type : new int[] {Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE, Sensor.TYPE_MAGNETIC_FIELD,
		                           Sensor.TYPE_ORIENTATION, Sensor.TYPE_ROTATION_VECTOR}) {
			Sensor sensor = sensors.getDefaultSensor(type);
			if (sensor != null)
				sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI);
		}

		locations = (LocationManager)getSystemService(Context.LOCATION_SERVICE);
		connectivity = (ConnectivityManager)getSystemService(Context.CONNECTIVITY_SERVICE);
		callback = new ConnectivityManager.NetworkCallback() {
			@Override
			public void onAvailable(Network n) {
				network = "available " + n;
				log("network available " + n);
			}

			@Override
			public void onLost(Network n) {
				network = "lost " + n;
				log("network lost " + n);
			}

			@Override
			public void onCapabilitiesChanged(Network n, NetworkCapabilities capabilities) {
				log("network capabilities " + n + " " + capabilities);
				int status = connectivity.getRestrictBackgroundStatus();
				if (status != restrict)
					log("network restrict-background " + status);
				restrict = status;
			}

			@Override
			public void onBlockedStatusChanged(Network n, boolean blocked) {
				log("network blocked " + n + " " + blocked);
			}
		};
		connectivity.registerDefaultNetworkCallback(callback, handler);
		handler.post(this::show);
		log("started");
	}

	@Override
	protected void onDestroy() {
		handler.removeCallbacksAndMessages(null);
		sensors.unregisterListener(this);
		locations.removeUpdates(location_listener);
		connectivity.unregisterNetworkCallback(callback);
		log("ended");
		super.onDestroy();
	}

	// numbered on screen: a request that never ends leaves the last number up
	private void answered(String answer) {
		asked = ++answers + " " + answer;
		log(answer);
	}

	@Override
	public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
		if (requestCode == MOTION_REQUEST) {
			answered("activity-recognition " + (checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED ? "granted" : "denied"));
			return;
		}
		String provider = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ? LocationManager.GPS_PROVIDER
		                  : checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ? LocationManager.NETWORK_PROVIDER
		                                                                                                                         : null;
		answered("location provider " + provider);
		if (provider == null)
			return;
		location = "waiting for " + provider;
		locations.requestLocationUpdates(provider, LOG_MS, 0, location_listener);
	}

	@Override
	public void onSensorChanged(SensorEvent event) {
		float[] into;
		switch (event.sensor.getType()) {
			case Sensor.TYPE_PRESSURE:
				pressure = event.values[0];
				return;
			case Sensor.TYPE_STEP_COUNTER:
				steps = event.values[0];
				log("step-counter " + steps);
				return;
			case Sensor.TYPE_STEP_DETECTOR:
				detected++;
				return;
			case Sensor.TYPE_ACCELEROMETER:
				into = accelerometer;
				break;
			case Sensor.TYPE_GYROSCOPE:
				into = gyroscope;
				break;
			case Sensor.TYPE_MAGNETIC_FIELD:
				into = magnetic;
				break;
			case Sensor.TYPE_ORIENTATION:
				into = orientation;
				break;
			case Sensor.TYPE_ROTATION_VECTOR:
				into = rotation;
				break;
			default:
				return;
		}
		System.arraycopy(event.values, 0, into, 0, Math.min(into.length, event.values.length));
	}

	@Override
	public void onAccuracyChanged(Sensor sensor, int accuracy) {
		log("accuracy " + sensor.getType() + " " + accuracy);
	}

	private static double degrees(double azimuth) {
		return azimuth < 0 ? azimuth + 360 : azimuth;
	}

	private void show() {
		float[] r = new float[9];
		SensorManager.getRotationMatrixFromVector(r, rotation);
		double vectorAzimuth = Math.toDegrees(SensorManager.getOrientation(r, new float[3])[0]);
		double fieldAzimuth = Double.NaN;
		if (SensorManager.getRotationMatrix(r, null, accelerometer, magnetic))
			fieldAzimuth = Math.toDegrees(SensorManager.getOrientation(r, new float[3])[0]);
		double norm = Math.sqrt(magnetic[0] * magnetic[0] + magnetic[1] * magnetic[1] + magnetic[2] * magnetic[2]);
		String text = format("accel x %+.2f y %+.2f z %+.2f\ngyro x %+.2f y %+.2f z %+.2f\n"
		                     + "field x %+.1f y %+.1f z %+.1f |B| %.0f\norientation azimuth %.0f pitch %+.0f roll %+.0f\n"
		                     + "rotation vector azimuth %.0f\nfield azimuth %.0f\nnetwork %s\nasked %s\nlocation %s\n"
		                     + "pressure %.2f hPa\nsteps %.0f, detected %d",
		                     accelerometer[0], accelerometer[1], accelerometer[2], gyroscope[0], gyroscope[1],
		                     gyroscope[2], magnetic[0], magnetic[1], magnetic[2], norm, orientation[0], orientation[1],
		                     orientation[2], degrees(vectorAzimuth), degrees(fieldAzimuth), network, asked, location,
		                     pressure, steps, detected);
		readout.setText(text);
		long now = System.currentTimeMillis();
		if (now - lastLog >= LOG_MS) {
			lastLog = now;
			log("sensors " + text.replace('\n', ' '));
		}
		handler.postDelayed(this::show, SHOW_MS);
	}
}

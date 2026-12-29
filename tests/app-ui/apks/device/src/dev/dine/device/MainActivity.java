// SPDX-License-Identifier: MIT
package dev.dine.device;

import android.Manifest;
import android.app.Activity;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;

import java.util.Arrays;

/* Asks for the sensors, the vibrator, the network and the location permission once each, for the lines of the none backend, the
 * permission's question and gtk's host, which refuses the location. */
public class MainActivity extends Activity {
	static void log(String line) {
		Log.i("device", "device: " + line);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		((SensorManager)getSystemService(SENSOR_SERVICE)).getSensorList(Sensor.TYPE_ALL);
		Vibrator vibrator = (Vibrator)getSystemService(VIBRATOR_SERVICE);
		vibrator.hasVibrator();
		vibrator.hasAmplitudeControl();
		vibrator.vibrate(VibrationEffect.createOneShot(20, VibrationEffect.DEFAULT_AMPLITUDE));
		vibrator.cancel();
		ConnectivityManager connectivity = (ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
		Network network = connectivity.getActiveNetwork();
		log("network " + network + " metered " + connectivity.isActiveNetworkMetered() + " " + connectivity.getNetworkCapabilities(network));
		requestPermissions(new String[] {Manifest.permission.ACCESS_FINE_LOCATION}, 1);
	}

	@Override
	public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
		log("location result " + Arrays.toString(results));
		finish();
	}
}

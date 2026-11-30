package dev.dine.device;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;

/* For the device:* rows: each section logs "device: <feature> <step> <result>", then "device done",
 * and the only activity finishes. */
public class MainActivity extends Activity {
	private static final String TAG = "device";

	static void log(String line) {
		Log.i(TAG, "device: " + line);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		Handler handler = new Handler();
		new Sensors(this, handler, () -> new Vibration(this, () -> new Connectivity(this, handler, () -> {
			Log.i(TAG, "device done");
			finish();
		}).run()).run()).run();
	}
}

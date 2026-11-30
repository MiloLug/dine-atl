package dev.dine.device;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;

/* For the device:* rows: logs "device done", then the only activity finishes. */
public class MainActivity extends Activity {
	private static final String TAG = "device";

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		Log.i(TAG, "device done");
		finish();
	}
}

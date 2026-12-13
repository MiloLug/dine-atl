package dev.dine.media;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;

/* For the media:* rows: each section logs "media: <feature> <step> <result>", then "media done",
 * and MainActivity finishes. */
public class MainActivity extends Activity {
	private static final String TAG = "media";

	static void log(String line) {
		Log.i(TAG, "media: " + line);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		Handler handler = new Handler();
		new Sounds(this, handler, () -> new AudioOut((android.media.AudioManager)getSystemService(AUDIO_SERVICE), handler, () -> new Volume(this, () -> {
			Log.i(TAG, "media done");
			finish();
		}).run()).run()).run();
	}
}

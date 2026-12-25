// SPDX-License-Identifier: MIT
package dev.dine.media;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/* For the media:* rows: each section logs "media: <feature> <step> <result>", then "media done",
 * and MainActivity finishes. */
public class MainActivity extends Activity {
	private static final String TAG = "media";
	Microphone microphone;

	static byte[] bytes(Context context, int resource) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (InputStream in = context.getResources().openRawResource(resource)) {
			byte[] part = new byte[8192];
			for (int n; (n = in.read(part)) > 0;)
				out.write(part, 0, n);
		}
		return out.toByteArray();
	}

	static void log(String line) {
		Log.i(TAG, "media: " + line);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		Handler handler = new Handler();
		new Microphone(this, () -> new Sounds(this, handler, () -> new AudioOut((android.media.AudioManager)getSystemService(AUDIO_SERVICE), handler, () -> new Volume(this, () -> {
			Log.i(TAG, "media done");
			finish();
		}).run()).run()).run()).run();
	}

	@Override
	public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
		if (requestCode == Microphone.REQUEST)
			microphone.result(grantResults);
	}
}

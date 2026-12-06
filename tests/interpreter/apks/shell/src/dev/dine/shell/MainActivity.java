package dev.dine.shell;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;

/* For the shell:* rows: each section logs "shell: <feature> <step> <result>", then "shell done", and
 * MainActivity finishes. */
public class MainActivity extends Activity {
	private static final String TAG = "shell";
	private Open open;

	static void log(String line) {
		Log.i(TAG, "shell: " + line);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		open = new Open(this, new Handler(), () -> {
			Log.i(TAG, "shell done");
			finish();
		});
		new Handler().post(open::run);
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		open.result(requestCode, resultCode, data);
	}
}

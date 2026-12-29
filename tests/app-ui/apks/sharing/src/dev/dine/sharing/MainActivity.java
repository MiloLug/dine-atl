// SPDX-License-Identifier: MIT
package dev.dine.sharing;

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
	private Pick pick;

	static void log(String line) {
		Log.i(TAG, "shell: " + line);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		pick = new Pick(this, new Handler(), () -> {
			Log.i(TAG, "shell done");
			finish();
		});
		Mime mime = new Mime(this, new Handler(), pick::run);
		Share share = new Share(this, new Handler(), mime::run);
		open = new Open(this, new Handler(), share::run);
		new Handler().post(open::run);
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		if (requestCode == Pick.CODE)
			pick.result(resultCode, data);
		else
			open.result(requestCode, resultCode, data);
	}
}

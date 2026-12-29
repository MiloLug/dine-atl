// SPDX-License-Identifier: MIT
package dev.dine.accounts;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipDescription;
import android.os.Handler;
import android.util.Log;

/* For the system:* rows: each section logs "system: <feature> <step> <result>", then "system done",
 * and MainActivity finishes. The sections start in the first onWindowFocusChanged(true): a read
 * needs the app's focus. */
public class MainActivity extends Activity {
	private static final String TAG = "system";
	private boolean started;

	static void log(String line) {
		Log.i(TAG, "system: " + line);
	}

	/* label|text|html|uri|intent of the first item|mime types, "null" for each absent part */
	static String describe(ClipData clip) {
		if (clip == null)
			return "null";
		ClipDescription description = clip.getDescription();
		ClipData.Item item = clip.getItemAt(0);
		StringBuilder types = new StringBuilder();
		for (int i = 0; i < description.getMimeTypeCount(); i++)
			types.append(i > 0 ? "," : "").append(description.getMimeType(i));
		return description.getLabel() + "|" + item.getText() + "|" + item.getHtmlText() + "|" + item.getUri() + "|"
		    + (item.getIntent() != null ? item.getIntent().toUri(0) : null) + "|" + types + " items " + clip.getItemCount();
	}

	@Override
	public void onWindowFocusChanged(boolean hasFocus) {
		super.onWindowFocusChanged(hasFocus);
		if (!hasFocus || started)
			return;
		started = true;
		Handler handler = new Handler();
		Runnable done = () -> {
			Log.i(TAG, "system done");
			finish();
		};
		Runnable push = () -> new Push(this, handler, done).run();
		Runnable wallpaper = () -> new Wallpaper(this, push).run();
		Runnable accounts = () -> new Accounts(this, wallpaper).run();
		new Clipboard(this, handler, () -> new Keystore(accounts).run()).run();
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.dialogs;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.widget.FrameLayout;
import android.widget.TextView;

// an app's own content in place of an alert that is up
public class ReplacedActivity extends Activity {
	private static final String TAG = "dialog";

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(new FrameLayout(this));
		final Handler handler = new Handler();
		handler.post(new Runnable() {
			public void run() {
				final AlertDialog dialog = new AlertDialog.Builder(ReplacedActivity.this).setTitle("Replaced").setMessage("old").show();
				TextView text = new TextView(ReplacedActivity.this);
				text.setText("own content");
				dialog.setContentView(text);
				Log.i(TAG, "replaced showing " + dialog.isShowing());
				handler.postDelayed(new Runnable() {
					public void run() {
						dialog.dismiss();
						Log.i(TAG, "replaced dismissed");
						finish();
					}
				}, 300);
			}
		});
	}
}

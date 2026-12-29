// SPDX-License-Identifier: MIT
package dev.dine.dialogs;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.view.View;
import android.widget.TextView;

/* An alert that stays while other windows come over it: "Count" counts its taps, "Done"
 * ends the app. */
public class OverActivity extends Activity {
	private static final String TAG = "dialog";
	private int count;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(new TextView(this));
		new Handler().post(new Runnable() {
			public void run() {
				show();
			}
		});
	}

	private void show() {
		final AlertDialog alert = new AlertDialog.Builder(this)
		                              .setTitle("Over test")
		                              .setPositiveButton("Count", null)
		                              .setNegativeButton("Done", new DialogInterface.OnClickListener() {
			                              public void onClick(DialogInterface d, int which) {
				                              Log.i(TAG, "over done");
				                              finish();
			                              }
		                              })
		                              .create();
		alert.setOnShowListener(new DialogInterface.OnShowListener() {
			public void onShow(DialogInterface d) {
				alert.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
					public void onClick(View v) {
						Log.i(TAG, "over count " + ++count);
					}
				});
				Log.i(TAG, "over shown");
			}
		});
		alert.show();
	}
}

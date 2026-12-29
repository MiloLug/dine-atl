// SPDX-License-Identifier: MIT
package dev.dine.dialogs;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

/* Opens a list in its first onStop, while the app is in the back. "Odd": a valid pair among lone surrogates and
 * U+0000. */
public class InBackActivity extends Activity {
	private static final String TAG = "dialog";
	private boolean stopped;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		TextView text = new TextView(this);
		text.setText("in back");
		setContentView(text);
	}

	@Override
	protected void onStop() {
		super.onStop();
		if (stopped)
			return;
		stopped = true;
		new AlertDialog.Builder(this)
		    .setTitle("Back list")
		    .setItems(new CharSequence[] {"Close", "Odd \uD83D\u0000\uD83D\uDE00\uDC00\uD83D"}, new DialogInterface.OnClickListener() {
			    public void onClick(DialogInterface dialog, int which) {
				    Log.i(TAG, "back list " + which);
			    }
		    })
		    .setOnCancelListener(new DialogInterface.OnCancelListener() {
			    public void onCancel(DialogInterface dialog) {
				    Log.i(TAG, "back list canceled");
			    }
		    })
		    .show();
		Log.i(TAG, "back list asked");
	}
}

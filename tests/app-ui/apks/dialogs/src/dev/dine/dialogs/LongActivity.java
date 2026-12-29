// SPDX-License-Identifier: MIT
package dev.dine.dialogs;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.CheckBox;
import android.widget.FrameLayout;

/* An alert whose message is too long for the screen, with a view under it: the message scrolls, the view and
 * the button keep their room. "long content <height> of <what it asks for>" at each height the view gets. */
public class LongActivity extends Activity {
	private static final String TAG = "dialog";

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(new FrameLayout(this));
		new Handler().post(new Runnable() {
			public void run() {
				show();
			}
		});
	}

	private void show() {
		StringBuilder message = new StringBuilder();
		for (int i = 0; i < 120; i++) // over 4 KB: an agent's request sends the whole label
			message.append("A line of a long message that wraps. ");
		final CheckBox box = new CheckBox(this);
		box.setText("keep");
		box.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
			private int logged = -1;

			public void onGlobalLayout() {
				if (box.getHeight() == logged)
					return;
				logged = box.getHeight();
				box.measure(View.MeasureSpec.makeMeasureSpec(box.getWidth(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
				Log.i(TAG, "long content " + logged + " of " + box.getMeasuredHeight());
			}
		});
		new AlertDialog.Builder(this)
		    .setTitle("Long")
		    .setMessage(message)
		    .setView(box)
		    .setPositiveButton("Close", new DialogInterface.OnClickListener() {
			    public void onClick(DialogInterface d, int which) {
				    Log.i(TAG, "long closed");
			    }
		    })
		    .show();
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.graphics;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/* "move" moves the text above it by half of the window's width with offsetLeftAndRight, half a second after the tap, when
 * the button's own press and release have drawn: nothing else asks for a frame then. The text logs a tap. */
public class FramesActivity extends Activity {
	private static final String TAG = "graphics";

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		TextView text = new TextView(this);
		text.setText("target text");
		text.setOnClickListener(view -> Log.i(TAG, "frames tapped"));
		Button move = new Button(this);
		move.setText("move");
		LinearLayout column = new LinearLayout(this);
		column.setOrientation(LinearLayout.VERTICAL);
		column.addView(text, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		column.addView(move);
		setContentView(column);
		move.setOnClickListener(view -> view.postDelayed(() -> {
			text.offsetLeftAndRight(getResources().getDisplayMetrics().widthPixels / 2);
			Log.i(TAG, "frames moved");
		}, 500));
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.screen;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import dev.dine.helpers.LoggingActivity;
import java.util.Arrays;
import java.util.Collections;

/* Takes the gestures back along 150 dp of its right edge, 200 dp down, until "free"; "dialog" opens one at the same edge,
 * 450 dp down, that does so along all of its own. Both log a finger that crosses them, "edges <who> drag <px>", and the
 * dialog its share of the insets. */
public class EdgesActivity extends LoggingActivity {
	private static final String TAG = "screen";

	public EdgesActivity() {
		super("E");
	}

	private int px(int dp) {
		return Math.round(dp * getResources().getDisplayMetrics().density);
	}

	private static View.OnTouchListener drags(String who) {
		return new View.OnTouchListener() {
			private float from;

			public boolean onTouch(View view, MotionEvent event) {
				if (event.getAction() == MotionEvent.ACTION_DOWN)
					from = event.getRawX();
				else if (event.getAction() == MotionEvent.ACTION_UP)
					Log.i(TAG, "edges " + who + " drag " + Math.round(event.getRawX() - from));
				else if (event.getAction() == MotionEvent.ACTION_CANCEL)
					Log.i(TAG, "edges " + who + " canceled drag");
				return true;
			}
		};
	}

	private Button button(LinearLayout column, String label, View.OnClickListener listener) {
		Button button = new Button(this);
		button.setText(label);
		button.setOnClickListener(listener);
		column.addView(button);
		return button;
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		((ViewGroup)content.getParent()).removeView(content);
		FrameLayout frame = new FrameLayout(this);
		frame.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
		LinearLayout column = new LinearLayout(this);
		column.setOrientation(LinearLayout.VERTICAL);
		button(column, "dialog", view -> showDialog());
		button(column, "free", view -> content.setSystemGestureExclusionRects(Collections.emptyList()));
		frame.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
		setContentView(frame);
		content.setOnTouchListener(drags("window"));
		int width = getResources().getDisplayMetrics().widthPixels;
		content.setSystemGestureExclusionRects(Arrays.asList(new Rect(width - px(40), px(200), width, px(350))));
	}

	private void showDialog() {
		Dialog dialog = new Dialog(this);
		dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.WHITE));
		WindowManager.LayoutParams params = dialog.getWindow().getAttributes();
		params.gravity = Gravity.RIGHT | Gravity.TOP;
		params.y = px(450);
		dialog.getWindow().setAttributes(params);
		dialog.getWindow().setLayout(px(200), px(100));
		View area = new View(this);
		area.setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, px(200), px(100))));
		area.setOnTouchListener(drags("dialog"));
		area.setOnApplyWindowInsetsListener((view, insets) -> {
			Insets gestures = insets.getSystemGestureInsets();
			Log.i(TAG, "edges dialog insets " + gestures.left + " " + gestures.top + " " + gestures.right + " " + gestures.bottom);
			return insets;
		});
		dialog.setContentView(area);
		dialog.setOnCancelListener(d -> Log.i(TAG, "edges dialog canceled"));
		dialog.show();
	}
}

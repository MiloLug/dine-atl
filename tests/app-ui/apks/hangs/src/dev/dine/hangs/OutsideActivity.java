// SPDX-License-Identifier: MIT
package dev.dine.hangs;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

/* A popup that hears of touches beside it, where a text whose selection is the platform's takes them. */
public class OutsideActivity extends Activity {
	private FrameLayout content;

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		content = new FrameLayout(this);
		TextView beside = new TextView(this);
		beside.setText("beside");
		beside.setTextIsSelectable(true);
		content.addView(beside, new FrameLayout.LayoutParams(600, 150, Gravity.CENTER));
		setContentView(content);
	}

	@Override
	protected void onPostResume() {
		super.onPostResume();
		TextView text = new TextView(this);
		text.setText("popup");
		PopupWindow popup = new PopupWindow(text, 300, 100);
		popup.setOutsideTouchable(true);
		popup.setTouchInterceptor((view, event) -> {
			if (event.getActionMasked() == MotionEvent.ACTION_OUTSIDE)
				Hang.here("a touch outside");
			return false;
		});
		content.post(() -> {
			popup.showAtLocation(content, Gravity.TOP | Gravity.LEFT, 0, 0);
			Hang.log("ready");
		});
	}
}

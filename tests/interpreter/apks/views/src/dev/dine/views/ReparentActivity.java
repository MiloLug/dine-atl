// SPDX-License-Identifier: MIT
package dev.dine.views;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

/* For the interpreter suite's views:reparent on gtk: views taken out of a hidden parent, then put
 * back once it shows, into another parent, a window or a popup, or back while it is still hidden. */
public class ReparentActivity extends Activity {
	private LinearLayout root;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		root = column();
		final ScrollView scroll = new ScrollView(this);
		final LinearLayout menu = column();
		menu.addView(text("scrolled"));
		menu.addView(disabled("scrolled off"));
		scroll.addView(menu);
		root.addView(scroll);
		final LinearLayout group = column();
		final View grouped = text("grouped");
		group.addView(grouped);
		root.addView(group);
		final LinearLayout source = column();
		final View moved = text("moved");
		final View off = disabled("off");
		final View later = disabled("enabled later");
		final View windowed = text("window");
		final View popped = text("popup");
		final View covered = text("under hidden");
		for (View view : new View[] {moved, off, later, windowed, popped, covered})
			source.addView(view);
		root.addView(source);
		setContentView(root);
		root.postDelayed(new Runnable() {
			public void run() {
				scroll.setVisibility(View.INVISIBLE);
				scroll.removeView(menu);
				scroll.setVisibility(View.VISIBLE);
				scroll.addView(menu);

				group.setVisibility(View.GONE);
				group.removeView(grouped);
				group.setVisibility(View.VISIBLE);
				group.addView(grouped);

				source.setVisibility(View.INVISIBLE);
				source.removeAllViews();
				root.addView(moved);
				root.addView(off);
				root.addView(later);
				later.setEnabled(true);
				source.addView(covered);
				WindowManager.LayoutParams params = new WindowManager.LayoutParams(200, 40,
				        WindowManager.LayoutParams.TYPE_APPLICATION_PANEL, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, -3);
				params.gravity = Gravity.LEFT | Gravity.TOP;
				params.y = 300;
				getWindowManager().addView(windowed, params);
				new PopupWindow(popped, 200, 40).showAtLocation(root, Gravity.LEFT | Gravity.TOP, 0, 400);
				root.postDelayed(new Runnable() {
					public void run() {
						Log.i("views", "views reparented");
					}
				}, 300);
			}
		}, 300);
	}

	private LinearLayout column() {
		LinearLayout column = new LinearLayout(this);
		column.setOrientation(LinearLayout.VERTICAL);
		return column;
	}

	private TextView text(String label) {
		TextView text = new TextView(this);
		text.setText(label);
		return text;
	}

	private TextView disabled(String label) {
		TextView text = text(label);
		text.setEnabled(false);
		return text;
	}
}

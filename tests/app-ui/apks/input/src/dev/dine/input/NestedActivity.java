// SPDX-License-Identifier: MIT
package dev.dine.input;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/* A row that scrolls sideways and a view that keeps its drags, as a map or a slider does, in a page that scrolls
 * up. "nested <inner|outer> scrolled" at the first scroll of each since the last finger went down; the keeper logs
 * each gesture's end with how far it saw the finger go up: "nested keep <up|cancel> <dp>". */
public class NestedActivity extends Activity {
	private static final String TAG = "input";
	private boolean inner, outer;

	private int dp(int value) {
		return (int)(value * getResources().getDisplayMetrics().density);
	}

	private class Keeper extends TextView {
		private float down;

		Keeper(Context context) {
			super(context);
		}

		@Override
		public boolean onTouchEvent(MotionEvent event) {
			switch (event.getActionMasked()) {
				case MotionEvent.ACTION_DOWN:
					getParent().requestDisallowInterceptTouchEvent(true);
					down = event.getRawY();
					break;
				case MotionEvent.ACTION_UP:
				case MotionEvent.ACTION_CANCEL:
					Log.i(TAG, "nested keep " + (event.getActionMasked() == MotionEvent.ACTION_UP ? "up " : "cancel ") + Math.round((down - event.getRawY()) / getResources().getDisplayMetrics().density));
					break;
			}
			return true;
		}
	}

	@Override
	public boolean dispatchTouchEvent(MotionEvent event) {
		if (event.getActionMasked() == MotionEvent.ACTION_DOWN)
			inner = outer = false;
		return super.dispatchTouchEvent(event);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		LinearLayout tiles = new LinearLayout(this);
		for (int i = 0; i < 20; i++) {
			TextView tile = new TextView(this);
			tile.setText("tile " + i);
			tiles.addView(tile, new LinearLayout.LayoutParams(dp(80), dp(100)));
		}
		HorizontalScrollView row = new HorizontalScrollView(this);
		row.addView(tiles);
		row.setOnScrollChangeListener(new View.OnScrollChangeListener() {
			public void onScrollChange(View v, int x, int y, int oldX, int oldY) {
				if (!inner)
					Log.i(TAG, "nested inner scrolled");
				inner = true;
			}
		});
		Keeper keep = new Keeper(this);
		keep.setText("keep");
		keep.setBackgroundColor(0xffbbdefb);
		LinearLayout page = new LinearLayout(this);
		page.setOrientation(LinearLayout.VERTICAL);
		page.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(100)));
		page.addView(keep, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(400)));
		page.addView(new View(this), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1000)));
		ScrollView scroll = new ScrollView(this);
		scroll.addView(page);
		scroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
			public void onScrollChange(View v, int x, int y, int oldX, int oldY) {
				if (!outer)
					Log.i(TAG, "nested outer scrolled");
				outer = true;
			}
		});
		setContentView(scroll);
	}
}

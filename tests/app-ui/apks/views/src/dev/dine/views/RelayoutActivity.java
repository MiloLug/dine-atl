// SPDX-License-Identifier: MIT
package dev.dine.views;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.FrameLayout;

/* A child that an OnLayoutChangeListener lays out again with new bounds: they are logged at once,
 * then its onLayout count twice, a second apart, to show the listener's layout() didn't loop. */
public class RelayoutActivity extends Activity {
	static class Counting extends View {
		int layouts;

		Counting(Context context) {
			super(context);
		}

		@Override
		protected void onLayout(boolean changed, int l, int t, int r, int b) {
			layouts++;
		}
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		final FrameLayout root = new FrameLayout(this);
		final Counting child = new Counting(this);
		child.setBackgroundColor(Color.BLUE);
		child.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
			boolean moved;

			public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
				if (moved)
					return;
				moved = true;
				v.layout(10, 20, 50, 60);
				Log.i("views", "views relayout " + v.getLeft() + "," + v.getTop() + "," + v.getRight() + "," + v.getBottom());
				root.postDelayed(new Runnable() {
					public void run() {
						final int first = child.layouts;
						root.postDelayed(new Runnable() {
							public void run() {
								Log.i("views", "views relayout layouts " + first + " " + child.layouts);
							}
						}, 1000);
					}
				}, 500);
			}
		});
		root.addView(child, new FrameLayout.LayoutParams(30, 30));
		setContentView(root);
	}
}

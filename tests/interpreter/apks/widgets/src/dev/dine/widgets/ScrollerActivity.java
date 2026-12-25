// SPDX-License-Identifier: MIT
package dev.dine.widgets;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Scroller;

/* Two Scroller animations of 600 px in 400 ms, each stepped from computeScroll: "stepping" draws and
 * asks for its next step with invalidate(), "quiet" draws nothing and asks with
 * postInvalidateOnAnimation(). After 1500 ms each logs "scroller <name> at <scrollX> after <steps>
 * steps", and it finishes. */
public class ScrollerActivity extends Activity {
	private static final String TAG = "widgets";

	private class Scrolled extends FrameLayout {
		final String name;
		final Scroller scroller;
		int steps;

		Scrolled(Context context, String name) {
			super(context);
			this.name = name;
			scroller = new Scroller(context);
			View wide = new View(context);
			wide.setBackgroundColor(0xff2196f3);
			addView(wide, new FrameLayout.LayoutParams(2000, ViewGroup.LayoutParams.MATCH_PARENT));
		}

		void next() {
			invalidate();
		}

		@Override
		public void computeScroll() {
			if (scroller.computeScrollOffset()) {
				steps++;
				scrollTo(scroller.getCurrX(), scroller.getCurrY());
				next();
			}
		}

		void start() {
			scroller.startScroll(0, 0, 600, 0, 400);
			next();
		}

		void report() {
			Log.i(TAG, "scroller " + name + " at " + getScrollX() + " after " + steps + " steps");
		}
	}

	private class Stepping extends Scrolled {
		Stepping(Context context) {
			super(context, "stepping");
		}

		@Override
		public void onDraw(Canvas canvas) {
			canvas.drawColor(0xff00ff00);
		}
	}

	private class Quiet extends Scrolled {
		Quiet(Context context) {
			super(context, "quiet");
		}

		@Override
		void next() {
			postInvalidateOnAnimation();
		}
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		LinearLayout root = new LinearLayout(this);
		root.setOrientation(LinearLayout.VERTICAL);
		final Scrolled stepping = new Stepping(this), quiet = new Quiet(this);
		root.addView(stepping, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
		root.addView(quiet, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
		setContentView(root);
		root.post(new Runnable() {
			public void run() {
				stepping.start();
				quiet.start();
			}
		});
		root.postDelayed(new Runnable() {
			public void run() {
				stepping.report();
				quiet.report();
				finish();
			}
		}, 1500);
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.graphics;

import android.app.Activity;
import android.graphics.Canvas;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewTreeObserver;

/* The canceled frames of AOSP's ViewRootImpl, as the draws' display lists show them: an OnPreDrawListener cancels the first three
 * frames, then one of an invalidate alone. */
public class PassesActivity extends Activity {
	private static final String TAG = "graphics";

	private int preDraws, invalidatePreDraws;
	private int stage = 1;

	private final class Drawing extends View {
		Drawing(Activity activity) {
			super(activity);
		}

		@Override
		public void onDraw(Canvas canvas) {
			canvas.drawColor(0xff00ff00);
			if (stage == 1) {
				Log.i(TAG, "passes drawn after " + preDraws + " calls");
				stage = 2;
				post(new Runnable() {
					public void run() {
						invalidateOnly(Drawing.this);
					}
				});
			} else if (stage == 2) {
				Log.i(TAG, "passes invalidate drawn after " + invalidatePreDraws + " calls");
				finish();
			}
		}
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		final View view = new Drawing(this);
		setContentView(view);
		view.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
			public boolean onPreDraw() {
				boolean proceed = ++preDraws > 3;
				Log.i(TAG, "passes predraw " + preDraws + (proceed ? " go" : " cancel"));
				if (proceed)
					view.getViewTreeObserver().removeOnPreDrawListener(this);
				return proceed;
			}
		});
	}

	// a draw pass with no layout asked for: the listener cancels the first
	private void invalidateOnly(final View view) {
		view.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
			public boolean onPreDraw() {
				boolean proceed = ++invalidatePreDraws > 1;
				Log.i(TAG, "passes invalidate predraw " + invalidatePreDraws + (proceed ? " go" : " cancel"));
				if (proceed)
					view.getViewTreeObserver().removeOnPreDrawListener(this);
				return proceed;
			}
		});
		view.invalidate();
	}
}

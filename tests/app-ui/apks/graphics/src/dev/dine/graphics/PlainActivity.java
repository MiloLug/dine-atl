// SPDX-License-Identifier: MIT
package dev.dine.graphics;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

/* A window in which nothing draws. Once its first pass is over, an invalidate still brings one, with its pre-draw
 * listeners; one of a hidden view, asked for by such a listener, brings none, and a new layout brings one, not two.
 * Then it finishes. */
public class PlainActivity extends Activity {
	private static final String TAG = "graphics";

	private FrameLayout content, child, hidden;
	private int passes;

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		content = new FrameLayout(this);
		child = new FrameLayout(this);
		hidden = new FrameLayout(this);
		hidden.setVisibility(View.GONE);
		content.addView(child, 100, 100);
		content.addView(hidden, 100, 100);
		setContentView(content);
		content.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
			@Override
			public void onGlobalLayout() {
				content.getViewTreeObserver().removeOnGlobalLayoutListener(this);
				content.postDelayed(PlainActivity.this::invalidateOnly, 300);
			}
		});
	}

	private void invalidateOnly() {
		content.getViewTreeObserver().addOnPreDrawListener(() -> {
			passes++;
			hidden.invalidate();
			return true;
		});
		content.invalidate();
		content.postDelayed(() -> {
			say("invalidated");
			child.setLayoutParams(new FrameLayout.LayoutParams(200, 200));
			content.postDelayed(() -> {
				say("resized");
				finish();
			}, 300);
		}, 300);
	}

	private void say(String what) {
		Log.i(TAG, "plain " + what + ": " + (passes == 0 ? "no pass" : passes == 1 ? "one pass" : "more passes"));
		passes = 0;
	}
}

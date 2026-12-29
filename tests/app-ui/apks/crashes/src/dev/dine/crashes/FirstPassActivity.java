// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Activity;
import android.graphics.Canvas;
import android.os.Bundle;
import android.view.View;

/* A view's first pass throws in the callback that the subclass names. */
abstract class FirstPassActivity extends Activity {
	private final String where;

	FirstPassActivity(String where) {
		this.where = where;
	}

	private void crash(String callback) {
		if (callback.equals(where))
			throw new IllegalStateException("crash in " + where);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.begin();
		setContentView(new View(this) {
			@Override
			protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
				crash("onMeasure");
				super.onMeasure(widthMeasureSpec, heightMeasureSpec);
			}

			@Override
			public void onDraw(Canvas canvas) {
				crash("onDraw");
			}
		});
	}
}

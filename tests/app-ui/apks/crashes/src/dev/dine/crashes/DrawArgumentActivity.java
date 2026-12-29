// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Activity;
import android.graphics.Canvas;
import android.os.Bundle;
import android.util.Log;
import android.view.View;

public class DrawArgumentActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.begin();
		setContentView(new View(this) {
			@Override
			public void onDraw(Canvas canvas) {
				postDelayed(() -> Log.i("crash", "crash draws on"), 1000);
				throw new IllegalArgumentException("crash in onDraw");
			}
		});
	}
}

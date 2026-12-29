// SPDX-License-Identifier: MIT
package dev.dine.hangs;

import android.app.Activity;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;

public class TouchActivity extends Activity {
	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		View view = new View(this) {
			@Override
			public boolean onTouchEvent(MotionEvent event) {
				Hang.here("onTouchEvent");
				return true;
			}
		};
		setContentView(view);
	}

	@Override
	protected void onPostResume() {
		super.onPostResume();
		Hang.log("ready");
	}
}

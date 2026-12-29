// SPDX-License-Identifier: MIT
package dev.dine.crashesnative;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.widget.TextView;

public class NextActivity extends Activity {
	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		TextView view = new TextView(this);
		view.setText("next");
		setContentView(view);
	}

	@Override
	protected void onResume() {
		super.onResume();
		new Handler().post(() -> MainActivity.log("ready next"));
	}

	@Override
	public void onBackPressed() {
		setResult(RESULT_OK);
		super.onBackPressed();
	}
}

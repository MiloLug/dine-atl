// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Button;

public class HangActivity extends Activity {
	static void hang() {
		for (;;)
			SystemClock.sleep(1000);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.begin();
		Button button = new Button(this);
		button.setText("hang");
		button.setOnClickListener(v -> hang());
		setContentView(button);
	}

	@Override
	protected void onPostResume() {
		super.onPostResume();
		Log.i("crash", "crash hang ready");
	}
}

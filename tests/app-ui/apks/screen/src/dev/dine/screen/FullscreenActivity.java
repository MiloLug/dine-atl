// SPDX-License-Identifier: MIT
package dev.dine.screen;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.WindowManager;
import android.widget.TextView;

/* A window with FLAG_FULLSCREEN, which it clears after 5 s. */
public class FullscreenActivity extends Activity {
	private static final String TAG = "screen";

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		final TextView state = new TextView(this);
		state.setText("screen fullscreen");
		setContentView(state);
		getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
		new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
			public void run() {
				getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
				state.setText("screen windowed");
				Log.i(TAG, "screen fullscreen off");
			}
		}, 5000);
	}

	@Override
	protected void onResume() {
		super.onResume();
		Log.i(TAG, "screen shown");
	}
}

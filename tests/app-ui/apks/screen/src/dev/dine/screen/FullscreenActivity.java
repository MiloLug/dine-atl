// SPDX-License-Identifier: MIT
package dev.dine.screen;

import android.app.Activity;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Button;

/* A window with FLAG_FULLSCREEN; its button clears the flag and sets it again. */
public class FullscreenActivity extends Activity {
	private boolean fullscreen = true;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		Button state = new Button(this);
		state.setText("screen fullscreen");
		state.setOnClickListener(view -> {
			fullscreen = !fullscreen;
			if (fullscreen)
				getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
			else
				getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
			state.setText(fullscreen ? "screen fullscreen" : "screen windowed");
		});
		setContentView(state);
		getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
	}
}

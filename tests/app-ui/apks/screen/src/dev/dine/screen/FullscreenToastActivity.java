// SPDX-License-Identifier: MIT
package dev.dine.screen;

import android.widget.Toast;

/* A toast over a window with FLAG_FULLSCREEN. */
public class FullscreenToastActivity extends FullscreenActivity {
	@Override
	protected void onPostResume() {
		super.onPostResume();
		Toast.makeText(this, "screen toast", Toast.LENGTH_LONG).show();
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.hangs;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/* Starts the activity whose start hangs, and stays under it. */
public class SplashActivity extends Activity {
	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		startActivity(new Intent(this, CreateActivity.class));
	}
}

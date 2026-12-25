// SPDX-License-Identifier: MIT
package dev.dine.framework.shell;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

// the app's own links; the last start's intent, for the test to read
public class Links extends Activity {
	static volatile Intent started;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		started = getIntent();
		finish();
	}
}

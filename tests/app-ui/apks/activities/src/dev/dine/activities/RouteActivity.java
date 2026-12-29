// SPDX-License-Identifier: MIT
package dev.dine.activities;

import android.content.Intent;
import android.os.Bundle;
import dev.dine.helpers.LoggingActivity;

// N: starts K over itself; a new intent finishes it, after a start of E when the intent asks for one
public class RouteActivity extends LoggingActivity {
	public RouteActivity() {
		super("N");
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		button("on", () -> startActivity(new Intent(this, ReturnActivity.class)));
	}

	@Override
	protected void onNewIntent(Intent intent) {
		super.onNewIntent(intent);
		log("onNewIntent");
		if (intent.getBooleanExtra("start", false))
			startActivity(new Intent(this, EndActivity.class));
		finish();
	}
}

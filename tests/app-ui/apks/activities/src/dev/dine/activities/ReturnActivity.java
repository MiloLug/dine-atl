// SPDX-License-Identifier: MIT
package dev.dine.activities;

import android.content.Intent;
import android.os.Bundle;
import dev.dine.helpers.LoggingActivity;

// K: brings N below it a new intent, or with "return anew" a new N; either closes K
public class ReturnActivity extends LoggingActivity {
	public ReturnActivity() {
		super("K");
	}

	private void clearTop(int flags, boolean start) {
		startActivity(new Intent(this, RouteActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | flags).putExtra("start", start));
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		button("return", () -> clearTop(Intent.FLAG_ACTIVITY_SINGLE_TOP, false));
		button("return and start", () -> clearTop(Intent.FLAG_ACTIVITY_SINGLE_TOP, true));
		button("return anew", () -> clearTop(0, false));
	}
}

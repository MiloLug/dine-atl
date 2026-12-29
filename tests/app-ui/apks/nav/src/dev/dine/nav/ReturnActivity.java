// SPDX-License-Identifier: MIT
package dev.dine.nav;

import android.content.Intent;
import android.os.Bundle;

// K: brings N below it a new intent, which closes K
public class ReturnActivity extends LoggingActivity {
	public ReturnActivity() {
		super("K");
	}

	private void clearTop(boolean start) {
		startActivity(new Intent(this, RouteActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("start", start));
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		button("return", () -> clearTop(false));
		button("return and start", () -> clearTop(true));
	}
}

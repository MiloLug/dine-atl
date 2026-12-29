// SPDX-License-Identifier: MIT
package dev.dine.permissionslegacy;

import android.app.Activity;
import android.content.Intent;
import android.os.Handler;

/* A splash that hands over to Main right after its resume, under the review's question. */
public class Splash extends Activity {
	@Override
	protected void onResume() {
		super.onResume();
		Main.log("splash resumed");
		new Handler().post(() -> {
			startActivity(new Intent(this, Main.class));
			finish();
		});
	}
}

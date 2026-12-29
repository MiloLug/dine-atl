// SPDX-License-Identifier: MIT
package dev.dine.hangs;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;

/* The person's answer comes without another input. */
public class PickActivity extends Activity {
	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		try {
			ATLTestHooks.takeShell();
		} catch (InterruptedException e) {
			throw new IllegalStateException(e);
		}
		startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 1);
	}

	@Override
	protected void onActivityResult(int request, int result, Intent data) {
		Hang.here("onActivityResult");
	}

	@Override
	protected void onPostResume() {
		super.onPostResume();
		Hang.log("ready");
		new Thread(() -> {
			SystemClock.sleep(500);
			ATLTestHooks.shellAnswerPick(new String[0]);
		}).start();
	}
}

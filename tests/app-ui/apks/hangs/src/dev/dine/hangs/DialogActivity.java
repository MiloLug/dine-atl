// SPDX-License-Identifier: MIT
package dev.dine.hangs;

import android.app.Activity;
import android.app.AlertDialog;

public class DialogActivity extends Activity {
	@Override
	protected void onPostResume() {
		super.onPostResume();
		new AlertDialog.Builder(this).setTitle("Hang test").setPositiveButton("Yes", (dialog, which) -> Hang.here("a dialog button")).show();
		Hang.log("ready");
	}
}

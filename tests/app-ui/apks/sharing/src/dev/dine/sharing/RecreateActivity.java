// SPDX-License-Identifier: MIT
package dev.dine.sharing;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;

/* Starts a pick, then is recreated while the pick waits: the new instance gets the result. */
public class RecreateActivity extends Activity {
	static String[] answer;
	private static int instances;
	private int count;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		count = ++instances;
		if (count == 1) {
			startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 5);
			recreate();
		} else {
			new Handler().post(() -> ATLTestHooks.shellAnswerPick(answer));
		}
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		Pick.recreated(this, count, requestCode, resultCode, data);
	}
}

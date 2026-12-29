// SPDX-License-Identifier: MIT
package dev.dine.shell;

import android.app.Activity;
import android.os.Bundle;

/* A SEND target of the app's own, which the host's share sheet comes before: no row starts it. */
public class ShareTarget extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		MainActivity.log("share target started " + getIntent());
		finish();
	}
}

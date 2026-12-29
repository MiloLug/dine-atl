// SPDX-License-Identifier: MIT
package dev.dine.sharing;

import android.app.Activity;
import android.os.Bundle;

/* The app's own links and its custom scheme: reports the start to the open section and finishes. */
public class LinkActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		Open.started(getIntent());
		finish();
	}
}

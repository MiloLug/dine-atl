// SPDX-License-Identifier: MIT
package dev.dine.appcode.helpers;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

// counts its instances and the intents it takes again
public class TopActivity extends Activity {
	public static volatile int created;
	public static volatile TopActivity latest;
	public volatile int new_intents;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		latest = this;
		created++;
	}

	@Override
	protected void onNewIntent(Intent intent) {
		super.onNewIntent(intent);
		new_intents++;
	}
}

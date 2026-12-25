// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

// ContextTest's FLAG_ACTIVITY_CLEAR_TOP target: counts its instances and the intents it takes again
public class TopActivity extends Activity {
	static volatile int created;
	volatile int new_intents;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		created++;
	}

	@Override
	protected void onNewIntent(Intent intent) {
		super.onNewIntent(intent);
		new_intents++;
	}
}

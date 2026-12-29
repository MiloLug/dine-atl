// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Activity;
import android.content.Context;

public class AttachActivity extends Activity {
	@Override
	protected void attachBaseContext(Context base) {
		super.attachBaseContext(base);
		throw new IllegalStateException("crash in attachBaseContext");
	}
}

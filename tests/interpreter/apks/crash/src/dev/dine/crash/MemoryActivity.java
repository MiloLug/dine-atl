// SPDX-License-Identifier: MIT
package dev.dine.crash;

import android.app.Activity;
import android.os.Bundle;

public class MemoryActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.begin();
		long[] more = new long[Integer.MAX_VALUE];
		more[0] = 1;
	}
}

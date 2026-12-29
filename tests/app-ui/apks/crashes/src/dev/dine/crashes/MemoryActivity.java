// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Activity;
import android.os.Bundle;

public class MemoryActivity extends Activity {
	static void fill() {
		long[] more = new long[Integer.MAX_VALUE];
		more[0] = 1;
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.begin();
		fill();
	}
}

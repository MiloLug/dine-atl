// SPDX-License-Identifier: MIT
package dev.dine.isolationinitializers;

import android.app.Activity;
import android.os.Bundle;

public class MainActivity extends Activity {
	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		finish();
	}
}

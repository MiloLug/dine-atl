// SPDX-License-Identifier: MIT
package dev.dine.hang;

import android.app.Activity;
import android.os.Bundle;

public class CreateActivity extends Activity {
	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		Hang.here("onCreate");
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.os.Bundle;

public class ReferencesActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		CreateActivity.begin();
		ATLTestHooks.leakGlobals(51201);
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.appcode.screen;

import dev.dine.appcode.helpers.PlainActivity;

public class ResumeHookActivity extends PlainActivity {
	Runnable hook; // for the next onResume

	@Override
	protected void onResume() {
		super.onResume();
		if (hook != null)
			hook.run();
		hook = null;
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.framework.windows;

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

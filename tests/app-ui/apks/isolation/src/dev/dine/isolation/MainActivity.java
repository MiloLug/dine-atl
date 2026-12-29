// SPDX-License-Identifier: MIT
package dev.dine.isolation;

import android.app.Activity;
import android.atl.ATLLoadedApp;
import android.atl.ATLLoadedAppManager;
import android.atl.ATLTestHooks;
import android.util.Log;

public class MainActivity extends Activity {
	private static String name(ATLLoadedApp app) {
		return app == null ? "no app" : app.pkg.packageName;
	}

	@Override
	public void onWindowFocusChanged(boolean hasFocus) {
		if (!hasFocus || isFinishing())
			return;
		Log.i("process", "process one-process " + ATLLoadedAppManager.isOneProcess());
		Log.i("process", "process attached thread: " + name(ATLTestHooks.attachedApp()));
		finish();
	}
}

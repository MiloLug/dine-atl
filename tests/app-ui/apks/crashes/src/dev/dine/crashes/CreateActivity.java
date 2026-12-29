// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import dalvik.system.VMRuntime;

public class CreateActivity extends Activity {
	// the positive control of the crash scenarios' "no CheckJNI abort"
	static void logCheckJni() {
		Log.i("crash", "crash checkjni " + VMRuntime.getRuntime().isCheckJniEnabled());
	}

	/* Before a crash: a thread that only the app's end stops. The bystander APK's "left" looks for its name. */
	static void begin() {
		logCheckJni();
		new Thread("crash-loop") {
			@Override
			public void run() {
				for (long i = 0;; i++)
					if (i < 0)
						Log.i("crash", "crash overflow");
			}
		}.start();
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		begin();
		throw new IllegalStateException("crash in onCreate");
	}
}

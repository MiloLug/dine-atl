// SPDX-License-Identifier: MIT
package dev.dine.hangs;

import android.atl.ATLTestHooks;
import android.os.SystemClock;
import android.util.Log;

final class Hang {
	private Hang() {}

	static void log(String line) {
		Log.i("hang", "hang " + line);
	}

	/** Until the bystander APK's "release". */
	static void here(String where) {
		log("in " + where);
		while (ATLTestHooks.shared.remove("hang") == null)
			SystemClock.sleep(20);
		log("went on");
	}
}

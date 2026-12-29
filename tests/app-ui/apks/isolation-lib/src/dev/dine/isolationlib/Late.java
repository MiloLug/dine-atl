// SPDX-License-Identifier: MIT
package dev.dine.isolationlib;

import android.util.Log;

/** First used once the other app has ended. */
public class Late {
	public static void log() {
		Log.i("code", "late class of " + Late.class.getClassLoader().getClass().getSimpleName());
	}
}

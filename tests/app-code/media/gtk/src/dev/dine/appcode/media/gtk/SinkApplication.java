// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.gtk;

import android.app.Application;
import android.system.ErrnoException;
import android.system.Os;

/* The test sink plays in real time, silent. Its variable is read once, at the process's first sound. */
public class SinkApplication extends Application {
	@Override
	public void onCreate() {
		super.onCreate();
		try {
			Os.setenv("ATL_TEST_MEDIA_SINK", "realtime", true);
		} catch (ErrnoException e) {
			throw new RuntimeException(e);
		}
	}
}

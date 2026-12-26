// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.atl.ATLLoadedApp;
import android.content.pm.ApplicationInfo;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;

public class MessageTest extends android.test.InstrumentationTestCase {
	private static boolean recycleThrows(Message message) {
		try {
			message.recycle();
			return false;
		} catch (IllegalStateException expected) {
			return true;
		}
	}

	public void testRecyclingAMessageInUseThrowsFromTarget21On() throws Exception {
		Handler handler = new Handler(Looper.getMainLooper());
		final Message queued = handler.obtainMessage(1);
		handler.sendMessageDelayed(queued, 60 * 1000);
		ApplicationInfo info = ATLLoadedApp.ofCurrentThread().pkg.applicationInfo;
		int target = info.targetSdkVersion;
		final boolean[] threw = new boolean[1];
		try {
			info.targetSdkVersion = 20;
			assertFalse(recycleThrows(queued));
			// libcore's hidden constructor for a thread of no app
			Thread ofNoApp = new Thread(new Runnable() {
				public void run() {
					threw[0] = ATLLoadedApp.ofCurrentThread() == null && recycleThrows(queued);
				}
			}, "no app", 0);
			ofNoApp.start();
			ofNoApp.join();
			assertTrue("on a thread of no app", threw[0]);
			info.targetSdkVersion = 21;
			assertTrue(recycleThrows(queued));
		} finally {
			info.targetSdkVersion = target;
			handler.removeMessages(1);
		}
	}
}

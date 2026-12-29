// SPDX-License-Identifier: MIT
package dev.dine.appcode.background.nonotifications;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;

// A host that shows no notifications: the app sees what Android says of one whose notifications the person blocked
public class BlockedTest extends android.test.InstrumentationTestCase {
	public void testNotificationsAreOffAndCallsGoNowhere() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		NotificationManager manager = (NotificationManager)context.getSystemService(NotificationManager.class);
		assertFalse(manager.areNotificationsEnabled());
		manager.notify("tag", 1, new Notification.Builder(context).setSmallIcon(android.R.drawable.ic_dialog_info).build());
		manager.cancel("tag", 1);
		manager.cancelAll();
	}
}

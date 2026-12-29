// SPDX-License-Identifier: MIT
package dev.dine.appcode.background.nopush;

import android.content.Context;
import android.content.Intent;

import java.util.concurrent.TimeUnit;

import dev.dine.appcode.helpers.PushReceiver;

/* No distributor is installed: nothing takes an app's registration. A Linux desktop may have one, which would keep it. */
public class NoDistributorTest extends android.test.InstrumentationTestCase {
	private static final String REGISTER = "org.unifiedpush.android.distributor.REGISTER";

	public void testNothingAnswers() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		assertTrue(context.getPackageManager().queryBroadcastReceivers(new Intent(REGISTER), 0).isEmpty());
		context.sendBroadcast(new Intent(REGISTER).putExtra("token", "dine-register").putExtra("application", context.getPackageName()));
		assertNull(PushReceiver.heard.poll(500, TimeUnit.MILLISECONDS));
	}
}

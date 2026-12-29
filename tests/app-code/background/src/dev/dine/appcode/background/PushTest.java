// SPDX-License-Identifier: MIT
package dev.dine.appcode.background;

import android.atl.ATLTestHooks;
import android.content.Context;

import java.util.concurrent.TimeUnit;

import dev.dine.appcode.helpers.PushReceiver;

/* UnifiedPush: a distributor's calls reach the app's receiver. */
public class PushTest extends android.test.InstrumentationTestCase {
	private Context context;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		PushReceiver.heard.clear();
	}

	// off the main thread, as a distributor's calls come
	public void testADistributorsCallsReachTheReceiver() throws Exception {
		String pkg = context.getPackageName();
		ATLTestHooks.pushEndpoint(pkg, "dine", "https://push.example/dine");
		ATLTestHooks.pushMessage(pkg, "dine", new byte[] {0, 1, (byte)0xff});
		assertEquals("dine endpoint https://push.example/dine", PushReceiver.heard.poll(5, TimeUnit.SECONDS));
		assertEquals("dine message [0, 1, -1]", PushReceiver.heard.poll(5, TimeUnit.SECONDS));
	}
}

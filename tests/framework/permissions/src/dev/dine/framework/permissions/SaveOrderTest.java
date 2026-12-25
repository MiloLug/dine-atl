// SPDX-License-Identifier: MIT
package dev.dine.framework.permissions;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.os.Bundle;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

// here for this APK's target: from 28 on the state is saved after onStop, below it before
public class SaveOrderTest extends android.test.InstrumentationTestCase {
	public void testTheStateIsSavedAfterOnStop() throws Exception {
		Intent intent = new Intent(getInstrumentation().getTargetContext(), AskActivity.class);
		Activity below = getInstrumentation().startActivitySync(intent);
		final List<String> calls = new ArrayList<>();
		final CountDownLatch done = new CountDownLatch(2);
		below.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
			private void add(String call) {
				calls.add(call);
				done.countDown();
			}

			public void onActivityStopped(Activity a) {
				add("stopped");
			}

			public void onActivitySaveInstanceState(Activity a, Bundle b) {
				add("saved");
			}

			public void onActivityCreated(Activity a, Bundle b) {}
			public void onActivityStarted(Activity a) {}
			public void onActivityResumed(Activity a) {}
			public void onActivityPaused(Activity a) {}
			public void onActivityDestroyed(Activity a) {}
		});
		Activity above = getInstrumentation().startActivitySync(intent);
		assertTrue(done.await(5, TimeUnit.SECONDS));
		assertEquals("[stopped, saved]", calls.toString());
		above.finish();
		below.finish();
		getInstrumentation().waitForIdleSync();
	}
}

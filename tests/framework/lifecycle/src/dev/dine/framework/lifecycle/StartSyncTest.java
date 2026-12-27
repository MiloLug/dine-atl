// SPDX-License-Identifier: MIT
package dev.dine.framework.lifecycle;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

// startActivitySync returns an activity or throws, as AOSP's, with its messages and the cause of a failed start
public class StartSyncTest extends android.test.InstrumentationTestCase {
	private RuntimeException startFailure(Intent intent) {
		try {
			getInstrumentation().startActivitySync(intent);
		} catch (RuntimeException e) {
			return e;
		}
		fail("startActivitySync returned for " + intent);
		return null;
	}

	// AOSP throws "Unable to resolve activity for: " here, as no manifest activity matches (:=bug-tracker::ATL-181=:)
	public void testAClassThatIsMissingThrowsWithItsCause() {
		Intent intent = new Intent().setClassName(getInstrumentation().getTargetContext(), "dev.dine.framework.lifecycle.MissingActivity");
		RuntimeException failure = startFailure(intent);
		assertTrue(failure.getMessage(), failure.getMessage().startsWith("Unable to instantiate activity ComponentInfo{"));
		assertTrue("cause: " + failure.getCause(), failure.getCause() instanceof ClassNotFoundException);
	}

	public void testAnIntentNothingResolvesThrows() {
		RuntimeException failure = startFailure(new Intent("dev.dine.framework.lifecycle.NOTHING"));
		assertTrue(failure.getMessage(), failure.getMessage().startsWith("Unable to resolve activity for: "));
	}

	public void testAComponentOfAnotherPackageThrows() {
		RuntimeException failure = startFailure(new Intent().setClassName("dev.dine.other", "dev.dine.other.Main"));
		assertTrue(failure.getMessage(), failure.getMessage().contains("resolved to different process dev.dine.other"));
	}

	public void testAnIntentAFilterMatchesStartsItsActivity() {
		Activity activity = getInstrumentation().startActivitySync(new Intent("dev.dine.framework.lifecycle.PLAIN"));
		assertTrue(String.valueOf(activity), activity instanceof PlainActivity);
		assertEquals(PlainActivity.class.getName(), activity.getIntent().getComponent().getClassName());
		activity.finish();
		getInstrumentation().waitForIdleSync();
	}

	public static class HandlerActivity extends Activity {
		final Looper looper = new Handler().getLooper();
	}

	public void testNewActivityIsMadeOnTheMainThreadWithAWindow() throws Exception {
		final Intent intent = new Intent("made");
		final Activity activity = getInstrumentation().newActivity(HandlerActivity.class, getInstrumentation().getTargetContext(), null, null,
		                                                           intent, new ActivityInfo(), "title", null, null, null);
		assertSame(Looper.getMainLooper(), ((HandlerActivity)activity).looper);
		assertNotNull(activity.getWindow());
		assertEquals("title", activity.getTitle());
		assertSame(intent, activity.getIntent());
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				getInstrumentation().callActivityOnCreate(activity, null);
				activity.setContentView(new View(activity));
			}
		});
	}

	public void testAStartedActivityIsMadeOnTheMainThread() {
		HandlerActivity activity = (HandlerActivity)getInstrumentation().startActivitySync(
		    new Intent(getInstrumentation().getTargetContext(), HandlerActivity.class));
		assertSame(Looper.getMainLooper(), activity.looper);
		activity.finish();
		getInstrumentation().waitForIdleSync();
	}
}

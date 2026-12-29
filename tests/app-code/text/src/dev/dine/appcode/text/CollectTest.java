// SPDX-License-Identifier: MIT
package dev.dine.appcode.text;

import android.content.Intent;
import android.widget.EditText;
import android.widget.FrameLayout;
import dev.dine.appcode.helpers.WindowActivity;
import java.lang.ref.WeakReference;

// no native reference keeps a discarded text field alive
public class CollectTest extends android.test.InstrumentationTestCase {
	private WindowActivity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		Intent intent = new Intent(getInstrumentation().getTargetContext(), WindowActivity.class);
		activity = (WindowActivity)getInstrumentation().startActivitySync(intent);
	}

	private void onMain(Runnable runnable) {
		getInstrumentation().runOnMainSync(runnable);
		getInstrumentation().waitForIdleSync();
	}

	private static boolean collected(WeakReference<?> ref) throws InterruptedException {
		for (int i = 0; i < 50 && ref.get() != null; i++) {
			Runtime.getRuntime().gc();
			System.runFinalization();
			Thread.sleep(20);
		}
		return ref.get() == null;
	}

	public void testRemovedEditTextIsCollected() throws InterruptedException {
		final WeakReference<?>[] ref = new WeakReference<?>[1];
		final FrameLayout[] content = new FrameLayout[1];
		onMain(new Runnable() {
			public void run() {
				content[0] = new FrameLayout(activity);
				activity.setContentView(content[0]);
				EditText field = new EditText(activity);
				content[0].addView(field);
				ref[0] = new WeakReference<EditText>(field);
			}
		});
		onMain(new Runnable() {
			public void run() {
				content[0].removeAllViews();
			}
		});
		assertTrue(collected(ref[0]));
	}
}

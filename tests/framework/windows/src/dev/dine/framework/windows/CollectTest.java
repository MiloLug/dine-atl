// SPDX-License-Identifier: MIT
package dev.dine.framework.windows;

import android.content.Intent;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import java.lang.ref.WeakReference;

// no native reference keeps a closed popup or a discarded text field alive
public class CollectTest extends android.test.InstrumentationTestCase {
	private PlainActivity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		Intent intent = new Intent(getInstrumentation().getTargetContext(), PlainActivity.class);
		activity = (PlainActivity)getInstrumentation().startActivitySync(intent);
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

	public void testDismissedPopupIsCollected() throws InterruptedException {
		final WeakReference<?>[] popupRef = new WeakReference<?>[1];
		final WeakReference<?>[] contentRef = new WeakReference<?>[1];
		final PopupWindow[] popup = new PopupWindow[1];
		onMain(new Runnable() {
			public void run() {
				FrameLayout root = new FrameLayout(activity);
				activity.setContentView(root);
				TextView text = new TextView(activity);
				text.setText("popup");
				popup[0] = new PopupWindow(text, 100, 40);
				popup[0].showAtLocation(root, 0, 0, 0);
				popupRef[0] = new WeakReference<PopupWindow>(popup[0]);
				contentRef[0] = new WeakReference<TextView>(text);
			}
		});
		onMain(new Runnable() {
			public void run() {
				popup[0].dismiss();
				popup[0] = null;
			}
		});
		assertTrue("popup", collected(popupRef[0]));
		assertTrue("its content", collected(contentRef[0]));
	}
}

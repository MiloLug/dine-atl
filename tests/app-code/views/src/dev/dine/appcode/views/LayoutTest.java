// SPDX-License-Identifier: MIT
package dev.dine.appcode.views;

import android.content.Intent;
import android.view.View;
import android.widget.FrameLayout;
import dev.dine.appcode.helpers.WindowActivity;
import java.util.ArrayList;
import java.util.List;

// AOSP's View.layout: any frame change runs onLayout; offsets move without layout()
public class LayoutTest extends android.test.InstrumentationTestCase {
	static class Probe extends View {
		final List<String> calls = new ArrayList<>();

		Probe(android.content.Context context) {
			super(context);
		}

		@Override
		public void layout(int l, int t, int r, int b) {
			calls.add("layout " + l + "," + t);
			super.layout(l, t, r, b);
		}

		@Override
		protected void onLayout(boolean changed, int l, int t, int r, int b) {
			calls.add("onLayout " + changed + " " + l + "," + t + "," + r + "," + b);
		}
	}

	private WindowActivity start() {
		Intent intent = new Intent(getInstrumentation().getTargetContext(), WindowActivity.class);
		return (WindowActivity)getInstrumentation().startActivitySync(intent);
	}

	public void testAMoveRunsOnLayout() {
		final WindowActivity activity = start();
		final Probe[] probe = new Probe[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				probe[0] = new Probe(activity);
				activity.root.addView(probe[0], new FrameLayout.LayoutParams(40, 30));
			}
		});
		getInstrumentation().waitForIdleSync();
		final List<String> calls = new ArrayList<>();
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				probe[0].calls.clear();
				probe[0].layout(10, 20, 50, 50);
				calls.addAll(probe[0].calls);
			}
		});
		assertEquals("[layout 10,20, onLayout true 10,20,50,50]", calls.toString());
	}

	public void testOffsetsDontCallLayout() {
		final WindowActivity activity = start();
		final Probe[] probe = new Probe[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				probe[0] = new Probe(activity);
				activity.root.addView(probe[0], new FrameLayout.LayoutParams(40, 30));
			}
		});
		getInstrumentation().waitForIdleSync();
		final Object[] got = new Object[3];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				probe[0].calls.clear();
				int top = probe[0].getTop(), left = probe[0].getLeft();
				probe[0].offsetTopAndBottom(7);
				probe[0].offsetLeftAndRight(3);
				got[0] = probe[0].calls.toString();
				got[1] = probe[0].getTop() - top;
				got[2] = probe[0].getLeft() - left;
			}
		});
		assertEquals("[]", got[0]);
		assertEquals(7, got[1]);
		assertEquals(3, got[2]);
	}

	// a parent's layout pass lays an unmoved, unmeasured child out again without onLayout: AOSP's
	// layout() runs it only for a changed frame or a measure
	public void testParentPassKeepsAnUnmovedChildUnchanged() throws InterruptedException {
		final WindowActivity activity = start();
		final Probe[] probe = new Probe[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				probe[0] = new Probe(activity);
				activity.root.addView(probe[0], new FrameLayout.LayoutParams(40, 30));
			}
		});
		getInstrumentation().waitForIdleSync();
		// gtk lays out on its own frame, after the looper is idle: poll as CTS's PollingCheck does
		for (int i = 0; i < 250 && probe[0].getWidth() == 0; i++)
			Thread.sleep(20);
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				probe[0].calls.clear();
				activity.root.requestLayout();
			}
		});
		final List<String> calls = new ArrayList<>();
		for (int i = 0; i < 250 && calls.isEmpty(); i++) {
			Thread.sleep(20);
			getInstrumentation().runOnMainSync(new Runnable() {
				public void run() {
					calls.addAll(probe[0].calls);
				}
			});
		}
		assertFalse("the parent's pass never reached the child", calls.isEmpty());
		for (String call : calls)
			assertFalse(calls.toString(), call.startsWith("onLayout"));
	}

	// a listener that lays the notified view out again: the new frame reads back at once, and the
	// nested call with an unchanged frame runs no second onLayout (AOSP clears PFLAG_LAYOUT_REQUIRED
	// before the listeners)
	public void testLayoutFromALayoutChangeListener() throws InterruptedException {
		final WindowActivity activity = start();
		final Probe[] probe = new Probe[1];
		final List<String> seen = new ArrayList<>();
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				probe[0] = new Probe(activity);
				probe[0].addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
					int depth;

					public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
						if (depth == 3)
							return;
						depth++;
						v.layout(10, 20, 50, 60);
						seen.add(v.getLeft() + "," + v.getTop() + "," + v.getRight() + "," + v.getBottom());
						depth--;
					}
				});
				activity.root.addView(probe[0], new FrameLayout.LayoutParams(40, 30));
			}
		});
		getInstrumentation().waitForIdleSync();
		for (int i = 0; i < 250 && seen.isEmpty(); i++)
			Thread.sleep(20);
		final int[] onLayouts = new int[2];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				for (String call : probe[0].calls)
					if (call.startsWith("onLayout"))
						onLayouts[0]++;
			}
		});
		Thread.sleep(300);
		getInstrumentation().waitForIdleSync();
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				for (String call : probe[0].calls)
					if (call.startsWith("onLayout"))
						onLayouts[1]++;
			}
		});
		assertFalse("the listener ran", seen.isEmpty());
		assertEquals("10,20,50,60", seen.get(0));
		assertEquals(probe[0].calls.toString(), 2, onLayouts[0]);
		assertEquals("no further layout", onLayouts[0], onLayouts[1]);
	}

	// an ancestor's listener moves a child while the ancestor is still in layout
	public void testLayoutOfAChildFromTheParentsListener() throws InterruptedException {
		final WindowActivity activity = start();
		final String[] bounds = new String[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				final FrameLayout group = new FrameLayout(activity);
				final View child = new View(activity);
				group.addView(child, new FrameLayout.LayoutParams(20, 20));
				group.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
					public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
						child.layout(5, 6, 25, 26);
						bounds[0] = child.getLeft() + "," + child.getTop() + "," + child.getRight() + "," + child.getBottom();
					}
				});
				activity.root.addView(group, new FrameLayout.LayoutParams(60, 60));
			}
		});
		getInstrumentation().waitForIdleSync();
		for (int i = 0; i < 250 && bounds[0] == null; i++)
			Thread.sleep(20);
		assertEquals("5,6,25,26", bounds[0]);
	}
}

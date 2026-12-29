// SPDX-License-Identifier: MIT
package dev.dine.appcode.input;

import android.content.Intent;
import android.view.View;
import android.view.ViewTreeObserver;
import dev.dine.appcode.helpers.InputActivity;

@SuppressWarnings("deprecation")
public class ObserverTest extends android.test.InstrumentationTestCase {
	// a view without a window keeps one floating observer, merged into the window's on attach
	public void testFloatingObserverKeepsItsListeners() {
		Intent intent = new Intent(getInstrumentation().getTargetContext(), InputActivity.class);
		final InputActivity activity = (InputActivity)getInstrumentation().startActivitySync(intent);
		final View[] view = new View[1];
		final ViewTreeObserver[] observers = new ViewTreeObserver[2];
		final int[] layouts = new int[1];
		Input.onMain(getInstrumentation(), new Runnable() {
			public void run() {
				view[0] = new View(activity);
				observers[0] = view[0].getViewTreeObserver();
				observers[0].addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
					public void onGlobalLayout() {
						layouts[0]++;
					}
				});
				observers[1] = view[0].getViewTreeObserver();
				activity.root.addView(view[0]);
			}
		});
		Input.settle(getInstrumentation(), 100);
		assertSame(observers[0], observers[1]);
		assertTrue("the listener hears the window's layout", layouts[0] > 0);
	}

	// frames that only draw are no layout passes, though the pre-draw listener hears them
	public void testDrawingIsNoLayout() {
		Intent intent = new Intent(getInstrumentation().getTargetContext(), InputActivity.class);
		final InputActivity activity = (InputActivity)getInstrumentation().startActivitySync(intent);
		final int[] layouts = new int[1], draws = new int[1];
		final View[] view = new View[1];
		Input.onMain(getInstrumentation(), new Runnable() {
			public void run() {
				view[0] = new View(activity) {
					@Override
					protected void onDraw(android.graphics.Canvas canvas) {
						canvas.drawColor(0xff00ff00);
					}
				};
				activity.root.addView(view[0]);
			}
		});
		Input.settle(getInstrumentation(), 300);
		Input.onMain(getInstrumentation(), new Runnable() {
			public void run() {
				ViewTreeObserver observer = activity.root.getViewTreeObserver();
				observer.addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
					public void onGlobalLayout() {
						layouts[0]++;
					}
				});
				observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
					public boolean onPreDraw() {
						draws[0]++;
						return true;
					}
				});
			}
		});
		Input.settle(getInstrumentation(), 100);
		final int[] before = new int[2];
		for (int i = 0; i < 10; i++) {
			final boolean first = i == 0;
			Input.onMain(getInstrumentation(), new Runnable() {
				public void run() {
					if (first) {
						before[0] = layouts[0];
						before[1] = draws[0];
					}
					view[0].invalidate();
				}
			});
			Input.settle(getInstrumentation(), 40);
		}
		int drawn = draws[0] - before[1], laid_out = layouts[0] - before[0];
		assertTrue(drawn + " frames", drawn >= 5);
		assertTrue(laid_out + " layouts in " + drawn + " frames", laid_out <= 2); // a toolkit window may still settle
	}
}

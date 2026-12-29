// SPDX-License-Identifier: MIT
package dev.dine.appcode.input;

import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.VelocityTracker;

public class GestureMathTest extends android.test.InstrumentationTestCase {
	private static MotionEvent event(int action, long time, int[] ids, float... xy) {
		MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[ids.length];
		MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[ids.length];
		for (int i = 0; i < ids.length; i++) {
			properties[i] = new MotionEvent.PointerProperties();
			properties[i].id = ids[i];
			coords[i] = new MotionEvent.PointerCoords();
			coords[i].x = xy[i * 2];
			coords[i].y = xy[i * 2 + 1];
		}
		return MotionEvent.obtain(1000, time, action, ids.length, properties, coords, 0, 0, 1, 1, 0, 0, 0, 0);
	}

	private static final int SECOND = 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;

	// 1 px a ms right with the first finger, 2 px a ms down with the second
	public void testVelocityOfEachPointer() {
		VelocityTracker tracker = VelocityTracker.obtain();
		int[] one = {0}, two = {0, 1};
		tracker.addMovement(event(MotionEvent.ACTION_DOWN, 1000, one, 0, 0));
		tracker.addMovement(event(MotionEvent.ACTION_POINTER_DOWN | SECOND, 1010, two, 10, 0, 50, 0));
		for (int t = 20; t <= 60; t += 10)
			tracker.addMovement(event(MotionEvent.ACTION_MOVE, 1000 + t, two, t, 0, 50, 2 * (t - 10)));
		tracker.computeCurrentVelocity(1000);
		assertEquals(1000, tracker.getXVelocity(0), 5);
		assertEquals(2000, tracker.getYVelocity(1), 5);
		assertEquals("the first finger stays the active one", 1000, tracker.getXVelocity(), 5);
		tracker.computeCurrentVelocity(1000, 500);
		assertEquals(500, tracker.getXVelocity(), 0);
		tracker.addMovement(event(MotionEvent.ACTION_POINTER_UP, 1070, two, 60, 0, 50, 100));
		for (int t = 80; t <= 100; t += 10)
			tracker.addMovement(event(MotionEvent.ACTION_MOVE, 1000 + t, new int[] {1}, 50, 2 * (t - 10)));
		tracker.computeCurrentVelocity(1000);
		assertEquals("the one left takes over", 2000, tracker.getYVelocity(), 5);
	}

	public void testPinchScales() {
		final float[] scale = {1};
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				ScaleGestureDetector detector = new ScaleGestureDetector(getInstrumentation().getTargetContext(), new ScaleGestureDetector.SimpleOnScaleGestureListener() {
					@Override
					public boolean onScale(ScaleGestureDetector detector) {
						scale[0] *= detector.getScaleFactor();
						return true;
					}
				});
				int[] two = {0, 1};
				float dp = getInstrumentation().getTargetContext().getResources().getDisplayMetrics().density; // the smallest span is a length
				detector.onTouchEvent(event(MotionEvent.ACTION_DOWN, 1000, new int[] {0}, 300 * dp, 300 * dp));
				detector.onTouchEvent(event(MotionEvent.ACTION_POINTER_DOWN | SECOND, 1010, two, 300 * dp, 300 * dp, 500 * dp, 300 * dp));
				for (int i = 1; i <= 20; i++)
					detector.onTouchEvent(event(MotionEvent.ACTION_MOVE, 1010 + i * 10, two, (300 - i * 5) * dp, 300 * dp, (500 + i * 5) * dp, 300 * dp));
			}
		});
		// the detector starts once the fingers moved the slop, so somewhat under 2
		assertTrue("scale " + scale[0], scale[0] > 1.3f && scale[0] < 2.1f);
	}
}

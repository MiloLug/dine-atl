// SPDX-License-Identifier: MIT
package dev.dine.appcode.graphics;

import android.content.Intent;
import android.graphics.Matrix;
import android.view.View;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.AnimationSet;
import android.view.animation.LinearInterpolator;
import android.view.animation.RotateAnimation;
import android.view.animation.Transformation;
import android.widget.FrameLayout;
import dev.dine.appcode.helpers.WindowActivity;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

// No view draws an animation frame by frame: each runs to its end once started (general-todo ATL-292)
public class AnimationTest extends android.test.InstrumentationTestCase {
	private static final long WAIT_S = 5;

	private final List<String> log = new ArrayList<String>();
	private final CountDownLatch ended = new CountDownLatch(1);
	private final CountDownLatch started = new CountDownLatch(1);

	private final Animation.AnimationListener listener = new Animation.AnimationListener() {
		public void onAnimationStart(Animation animation) {
			synchronized (log) {
				log.add("start");
			}
			started.countDown();
		}

		public void onAnimationRepeat(Animation animation) {
			synchronized (log) {
				log.add("repeat");
			}
		}

		public void onAnimationEnd(Animation animation) {
			synchronized (log) {
				log.add("end");
			}
			ended.countDown();
		}
	};

	private String log() {
		synchronized (log) {
			return log.toString();
		}
	}

	private void onMain(Runnable runnable) {
		getInstrumentation().runOnMainSync(runnable);
	}

	public void testAViewsAnimationStartsAndEnds() throws Exception {
		Intent intent = new Intent(getInstrumentation().getTargetContext(), WindowActivity.class);
		final WindowActivity activity = (WindowActivity)getInstrumentation().startActivitySync(intent);
		getInstrumentation().waitForIdleSync();
		onMain(new Runnable() {
			public void run() {
				View view = new View(activity);
				activity.root.addView(view, new FrameLayout.LayoutParams(40, 30));
				Animation animation = new AlphaAnimation(0f, 1f);
				animation.setDuration(100);
				animation.setAnimationListener(listener);
				view.startAnimation(animation);
			}
		});
		assertTrue(log(), ended.await(WAIT_S, TimeUnit.SECONDS));
		assertEquals("[start, end]", log());
		activity.finish();
	}

	public void testAViewsSetStartsAndEndsOnce() throws Exception {
		Intent intent = new Intent(getInstrumentation().getTargetContext(), WindowActivity.class);
		final WindowActivity activity = (WindowActivity)getInstrumentation().startActivitySync(intent);
		getInstrumentation().waitForIdleSync();
		onMain(new Runnable() {
			public void run() {
				View view = new View(activity);
				activity.root.addView(view, new FrameLayout.LayoutParams(40, 30));
				AnimationSet animation = new AnimationSet(true);
				animation.addAnimation(new AlphaAnimation(0f, 1f));
				animation.addAnimation(new RotateAnimation(0f, 90f));
				animation.setDuration(100);
				animation.setAnimationListener(listener);
				view.startAnimation(animation);
			}
		});
		assertTrue(log(), ended.await(WAIT_S, TimeUnit.SECONDS));
		Thread.sleep(200); // a second end would come late
		assertEquals("[start, end]", log());
		activity.finish();
	}

	public void testAListenerSetAfterStartHearsIt() throws Exception {
		onMain(new Runnable() {
			public void run() {
				Animation animation = new AlphaAnimation(0f, 1f);
				animation.setDuration(100);
				animation.start();
				animation.setAnimationListener(listener);
			}
		});
		assertTrue(log(), ended.await(WAIT_S, TimeUnit.SECONDS));
		assertEquals("[start, end]", log());
	}

	public void testASetStartedWithoutAViewEnds() throws Exception {
		onMain(new Runnable() {
			public void run() {
				AnimationSet set = new AnimationSet(true);
				set.addAnimation(new AlphaAnimation(0f, 1f));
				set.setDuration(100);
				set.setAnimationListener(listener);
				set.start();
			}
		});
		assertTrue(log(), ended.await(WAIT_S, TimeUnit.SECONDS));
		assertEquals("[start, end]", log());
	}

	public void testEachRepeatIsHeard() throws Exception {
		onMain(new Runnable() {
			public void run() {
				Animation animation = new AlphaAnimation(0f, 1f);
				animation.setDuration(100);
				animation.setRepeatCount(2);
				animation.setAnimationListener(listener);
				animation.start();
			}
		});
		assertTrue(log(), ended.await(WAIT_S, TimeUnit.SECONDS));
		assertEquals("[start, repeat, repeat, end]", log());
	}

	public void testAnEndlessAnimationEndsOnCancel() throws Exception {
		final Animation animation = new AlphaAnimation(0f, 1f);
		onMain(new Runnable() {
			public void run() {
				animation.setDuration(100);
				animation.setRepeatCount(Animation.INFINITE);
				animation.setAnimationListener(listener);
				animation.start();
			}
		});
		assertTrue(log(), started.await(WAIT_S, TimeUnit.SECONDS));
		getInstrumentation().waitForIdleSync();
		assertEquals("[start]", log());
		onMain(new Runnable() {
			public void run() {
				animation.cancel();
			}
		});
		assertEquals("[start, end]", log());
	}

	public void testAnEndlessAnimationOfNoDurationOnlyStarts() throws Exception {
		onMain(new Runnable() {
			public void run() {
				Animation animation = new AlphaAnimation(0f, 1f);
				animation.setRepeatCount(Animation.INFINITE);
				animation.setAnimationListener(listener);
				animation.start();
			}
		});
		assertTrue(log(), started.await(WAIT_S, TimeUnit.SECONDS));
		getInstrumentation().waitForIdleSync();
		assertEquals("[start]", log());
	}

	public void testARotationTurnsByItsAngle() {
		final float[] values = new float[9];
		onMain(new Runnable() {
			public void run() {
				RotateAnimation animation = new RotateAnimation(0f, 90f);
				animation.setInterpolator(new LinearInterpolator());
				animation.setDuration(100);
				animation.initialize(10, 10, 10, 10);
				animation.setStartTime(1000);
				Transformation transformation = new Transformation();
				animation.getTransformation(1050, transformation);
				transformation.getMatrix().getValues(values);
			}
		});
		float c = (float)Math.cos(Math.PI / 4);
		assertEquals(c, values[Matrix.MSCALE_X], 1e-4f);
		assertEquals(-c, values[Matrix.MSKEW_X], 1e-4f);
		assertEquals(c, values[Matrix.MSKEW_Y], 1e-4f);
	}
}

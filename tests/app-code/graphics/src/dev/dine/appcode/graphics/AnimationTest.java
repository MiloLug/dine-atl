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

// An animation runs in its view's draw passes (AOSP: Animation.getTransformation calls the listener)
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

	private WindowActivity startOnAView(Animation animation) {
		Intent intent = new Intent(getInstrumentation().getTargetContext(), WindowActivity.class);
		WindowActivity activity = (WindowActivity)getInstrumentation().startActivitySync(intent);
		getInstrumentation().waitForIdleSync();
		onMain(() -> {
			View view = new View(activity);
			activity.root.addView(view, new FrameLayout.LayoutParams(40, 30));
			view.startAnimation(animation);
			animation.setAnimationListener(listener); // after the start, before the first draw
		});
		return activity;
	}

	public void testAListenerSetAfterStartHearsIt() throws Exception {
		Animation animation = new AlphaAnimation(0f, 1f);
		animation.setDuration(100);
		WindowActivity activity = startOnAView(animation);
		assertTrue(log(), ended.await(WAIT_S, TimeUnit.SECONDS));
		assertEquals("[start, end]", log());
		activity.finish();
	}

	// an expected failure (:=general-todo::ATL-292=:)
	public void testNothingRunsWithoutAView() throws Exception {
		onMain(() -> {
			Animation alone = new AlphaAnimation(0f, 1f);
			alone.setDuration(100);
			alone.setAnimationListener(listener);
			alone.start();
			AnimationSet set = new AnimationSet(true);
			set.addAnimation(new AlphaAnimation(0f, 1f));
			set.setDuration(100);
			set.setAnimationListener(listener);
			set.start();
		});
		Thread.sleep(500);
		assertEquals("[]", log());
	}

	public void testEachRepeatIsHeard() throws Exception {
		Animation animation = new AlphaAnimation(0f, 1f);
		animation.setDuration(100);
		animation.setRepeatCount(2);
		WindowActivity activity = startOnAView(animation);
		assertTrue(log(), ended.await(WAIT_S, TimeUnit.SECONDS));
		assertEquals("[start, repeat, repeat, end]", log());
		activity.finish();
	}

	public void testAnEndlessAnimationEndsOnCancel() throws Exception {
		Animation animation = new AlphaAnimation(0f, 1f);
		animation.setDuration(60_000);
		animation.setRepeatCount(Animation.INFINITE);
		WindowActivity activity = startOnAView(animation);
		assertTrue(log(), started.await(WAIT_S, TimeUnit.SECONDS));
		getInstrumentation().waitForIdleSync();
		assertEquals("[start]", log());
		onMain(animation::cancel);
		assertEquals("[start, end]", log());
		activity.finish();
	}

	// each draw is a repeat
	public void testAnEndlessAnimationOfNoDurationRepeats() throws Exception {
		Animation animation = new AlphaAnimation(0f, 1f);
		animation.setRepeatCount(Animation.INFINITE);
		WindowActivity activity = startOnAView(animation);
		assertTrue(log(), started.await(WAIT_S, TimeUnit.SECONDS));
		for (long end = System.currentTimeMillis() + 5000; !log().startsWith("[start, repeat, repeat") && System.currentTimeMillis() < end;)
			Thread.sleep(10);
		assertTrue(log(), log().startsWith("[start, repeat, repeat"));
		activity.finish();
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

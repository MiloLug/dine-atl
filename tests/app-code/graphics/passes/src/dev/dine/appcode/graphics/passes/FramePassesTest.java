// SPDX-License-Identifier: MIT
package dev.dine.appcode.graphics.passes;

import android.content.Intent;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import dev.dine.appcode.helpers.WindowActivity;

/* The frames of AOSP's ViewRootImpl; GTK's frame clock paces its own, and no cancel stops one. */
public class FramePassesTest extends android.test.InstrumentationTestCase {
	private static final int WAIT_MS = 5000, SETTLE_MS = 300;

	private final List<String> log = Collections.synchronizedList(new ArrayList<>());
	private WindowActivity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		activity = (WindowActivity)getInstrumentation().startActivitySync(
		    new Intent(getInstrumentation().getTargetContext(), WindowActivity.class));
		getInstrumentation().waitForIdleSync();
	}

	@Override
	protected void tearDown() throws Exception {
		activity.finish();
		getInstrumentation().waitForIdleSync();
		super.tearDown();
	}

	private View drawing(CountDownLatch drawn) {
		return new View(activity) {
			@Override
			public void onDraw(Canvas canvas) {
				canvas.drawColor(0xff00ff00);
				log.add("drawn");
				drawn.countDown();
			}
		};
	}

	private void cancelFrames(View view, int count) {
		view.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
			private int calls;

			@Override
			public boolean onPreDraw() {
				boolean go = ++calls > count;
				log.add(go ? "go" : "cancel");
				if (go)
					view.getViewTreeObserver().removeOnPreDrawListener(this);
				return go;
			}
		});
	}

	private void assertLogged(String... want) throws InterruptedException {
		for (int waited = 0; log.size() < want.length && waited < WAIT_MS; waited += 20)
			Thread.sleep(20);
		assertEquals(Arrays.asList(want), new ArrayList<>(log).subList(0, Math.min(log.size(), want.length)));
	}

	public void testACanceledFrameDrawsLater() throws Exception {
		getInstrumentation().runOnMainSync(() -> {
			View view = drawing(new CountDownLatch(1));
			activity.root.addView(view, new FrameLayout.LayoutParams(40, 30));
			cancelFrames(view, 3);
		});
		assertLogged("cancel", "cancel", "cancel", "go", "drawn");
	}

	// a draw pass with no layout asked for
	public void testACanceledInvalidateDrawsLater() throws Exception {
		View[] view = new View[1];
		CountDownLatch shown = new CountDownLatch(1);
		getInstrumentation().runOnMainSync(() -> {
			view[0] = drawing(shown);
			activity.root.addView(view[0], new FrameLayout.LayoutParams(40, 30));
		});
		assertTrue(shown.await(WAIT_MS, TimeUnit.MILLISECONDS));
		Thread.sleep(SETTLE_MS);
		getInstrumentation().runOnMainSync(() -> {
			log.clear();
			cancelFrames(view[0], 1);
			view[0].invalidate();
		});
		assertLogged("cancel", "go", "drawn");
	}

	// AOSP's requestLayoutDuringLayout: a request made in a layout gets a second one, then the listeners are told once
	public void testALayoutAskedForInALayoutIsDoneInThePass() throws Exception {
		CountDownLatch drawn = new CountDownLatch(1);
		getInstrumentation().runOnMainSync(() -> {
			View child = new View(activity) {
				@Override
				protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
					log.add("child");
				}
			};
			FrameLayout parent = new FrameLayout(activity) {
				private boolean asked;

				@Override
				protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
					super.onLayout(changed, left, top, right, bottom);
					if (!asked)
						child.requestLayout();
					asked = true;
				}
			};
			parent.addView(child);
			activity.root.addView(parent, new FrameLayout.LayoutParams(40, 30));
			ViewTreeObserver observer = activity.root.getViewTreeObserver();
			observer.addOnGlobalLayoutListener(() -> log.add("global"));
			observer.addOnPreDrawListener(() -> {
				log.add("draw");
				drawn.countDown();
				return true;
			});
		});
		assertTrue(drawn.await(WAIT_MS, TimeUnit.MILLISECONDS));
		assertEquals(Arrays.asList("child", "child", "global", "draw"), log.subList(0, log.indexOf("draw") + 1));
	}

	// performTraversals draws after the listeners: their request is the next traversal's, behind that frame's callbacks
	public void testALayoutAListenerAsksForWaitsForTheNextFrame() throws Exception {
		CountDownLatch end = new CountDownLatch(1);
		getInstrumentation().runOnMainSync(() -> {
			View view = activity.root;
			view.getViewTreeObserver().addOnPreDrawListener(() -> {
				log.add("draw");
				return true;
			});
			view.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
				private int calls;

				@Override
				public void onGlobalLayout() {
					log.add("layout " + ++calls);
					if (calls == 1) {
						Choreographer.getInstance().postFrameCallback(time -> log.add("frame"));
						view.requestLayout();
					} else {
						view.getViewTreeObserver().removeOnGlobalLayoutListener(this);
						end.countDown();
					}
				}
			});
			view.requestLayout();
		});
		assertTrue(end.await(WAIT_MS, TimeUnit.MILLISECONDS));
		assertEquals(Arrays.asList("layout 1", "draw", "frame", "layout 2"), new ArrayList<>(log).subList(0, 4));
	}

	// one layout a frame; a message behind them still runs in time
	public void testLayoutsWithoutEndComeAtTheFrameRate() throws Exception {
		int[] passes = {0}, frames = {0};
		long[] ms = {0};
		CountDownLatch end = new CountDownLatch(1);
		getInstrumentation().runOnMainSync(() -> {
			View view = activity.root;
			ViewTreeObserver.OnGlobalLayoutListener again = () -> {
				passes[0]++;
				view.requestLayout();
			};
			Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
				@Override
				public void doFrame(long time) {
					frames[0]++;
					if (end.getCount() > 0)
						Choreographer.getInstance().postFrameCallback(this);
				}
			});
			view.getViewTreeObserver().addOnGlobalLayoutListener(again);
			view.requestLayout();
			long start = SystemClock.uptimeMillis();
			view.postDelayed(() -> {
				view.getViewTreeObserver().removeOnGlobalLayoutListener(again);
				ms[0] = SystemClock.uptimeMillis() - start;
				end.countDown();
			}, 500);
		});
		assertTrue(end.await(WAIT_MS, TimeUnit.MILLISECONDS));
		String what = passes[0] + " layouts and " + frames[0] + " frames in " + ms[0] + " ms";
		assertTrue(what, passes[0] >= 20 && passes[0] <= frames[0] + 2);
		assertTrue(what, ms[0] < 700);
	}
}

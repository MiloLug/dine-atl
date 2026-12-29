// SPDX-License-Identifier: MIT
package dev.dine.appcode.graphics;

import android.content.Intent;
import android.graphics.Canvas;
import android.os.Handler;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import dev.dine.appcode.helpers.WindowActivity;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// what onDraw asks of a view in a group that draws later: the group stays in the frame
@SuppressWarnings("deprecation")
public class DrawRequestTest extends android.test.InstrumentationTestCase {
	private WindowActivity activity;
	private Handler handler;
	private Runnable request; // the first view's next draw runs it
	private final List<String> log = Collections.synchronizedList(new ArrayList<String>());

	private class Probe extends View {
		private final String name;

		Probe(String name) {
			super(activity);
			this.name = name;
		}

		@Override
		protected void onMeasure(int widthSpec, int heightSpec) {
			super.onMeasure(widthSpec, heightSpec);
			log.add(name + " measured");
		}

		@Override
		public void onDraw(Canvas canvas) {
			log.add(name + " drawn");
			if (request != null && name.equals("first")) {
				Runnable run = request;
				request = null;
				run.run();
				handler.postAtFrontOfQueue(new Runnable() {
					public void run() {
						log.add("frame done");
					}
				});
			}
		}
	}

	private Probe first, second, third;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		Intent intent = new Intent(getInstrumentation().getTargetContext(), WindowActivity.class);
		activity = (WindowActivity)getInstrumentation().startActivitySync(intent);
	}

	private Probe add(ViewGroup parent, String name, int visibility) {
		Probe probe = new Probe(name);
		probe.setVisibility(visibility);
		parent.addView(probe, new FrameLayout.LayoutParams(40, 30));
		return probe;
	}

	private void show(final int secondVisibility) throws Exception {
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				handler = new Handler();
				first = add(activity.root, "first", View.VISIBLE);
				FrameLayout group = new FrameLayout(activity);
				activity.root.addView(group);
				second = add(group, "second", secondVisibility);
				third = add(group, "third", View.VISIBLE);
			}
		});
		waitFor("third drawn", 0);
		waitForQuiet(); // the start's further frames
	}

	private void waitForQuiet() throws Exception {
		int size = -1;
		for (int i = 0, quiet = 0; i < 200; i++) {
			quiet = log.size() == size ? quiet + 1 : 0;
			if (quiet == 10)
				return;
			size = log.size();
			Thread.sleep(50);
		}
		fail("the log never rests: " + log);
	}

	private int waitFor(String entry, int from) throws Exception {
		for (int i = 0; i < 100; i++) {
			synchronized (log) {
				int at = log.subList(from, log.size()).indexOf(entry);
				if (at >= 0)
					return from + at;
			}
			Thread.sleep(50);
		}
		fail("no '" + entry + "' in " + log);
		return -1;
	}

	private void requestInADraw(final Runnable run) {
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				log.clear();
				request = run;
				first.invalidate();
				second.invalidate();
				third.invalidate();
			}
		});
	}

	private void assertInTheFrame(String entry) throws Exception {
		int done = waitFor("frame done", 0);
		assertTrue(entry + ", then the frame's end: " + log, log.subList(0, done).contains(entry));
	}

	public void testALayoutRequest() throws Exception {
		show(View.VISIBLE);
		requestInADraw(new Runnable() {
			public void run() {
				second.requestLayout();
			}
		});
		assertInTheFrame("second drawn");
		assertInTheFrame("third drawn");
		waitFor("second measured", waitFor("frame done", 0));
	}

	public void testAHide() throws Exception {
		show(View.VISIBLE);
		requestInADraw(new Runnable() {
			public void run() {
				second.setVisibility(View.GONE);
			}
		});
		assertInTheFrame("third drawn");
		assertFalse("a hidden view drew: " + log, log.contains("second drawn"));
	}

	public void testAShow() throws Exception {
		show(View.GONE);
		requestInADraw(new Runnable() {
			public void run() {
				second.setVisibility(View.VISIBLE);
			}
		});
		assertInTheFrame("third drawn");
		waitFor("second drawn", waitFor("second measured", 0));
		assertEquals(40, second.getWidth());
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.appcode.screen;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.InsetDrawable;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import dev.dine.appcode.helpers.PlainActivity;
import java.util.Arrays;

// the shown activity's bar flags reach its app's frame; its views hear of a change
public class SystemUiTest extends android.test.InstrumentationTestCase {
	private PlainActivity activity;
	private volatile int heard = -1;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		Intent intent = new Intent(getInstrumentation().getTargetContext(), PlainActivity.class);
		activity = (PlainActivity)getInstrumentation().startActivitySync(intent);
	}

	@Override
	protected void tearDown() throws Exception {
		activity.finish();
		getInstrumentation().waitForIdleSync();
		super.tearDown();
	}

	// fullscreen, cover top, hide navigation, immersive, after the flags and the cutout mode
	private String frame(final int flags, final int cutout) {
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				WindowManager.LayoutParams params = activity.getWindow().getAttributes();
				params.layoutInDisplayCutoutMode = cutout;
				activity.getWindow().setAttributes(params);
				activity.getWindow().getDecorView().setSystemUiVisibility(flags);
			}
		});
		getInstrumentation().waitForIdleSync();
		return Arrays.toString(ATLTestHooks.frame(activity));
	}

	public void testFlags() {
		assertEquals("[false, true, true, true]", frame(View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY,
		                                                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT));
		assertEquals("[false, false, false, false]", frame(0, WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT));
	}

	// the user's choice: a window without the status bar takes the notch when its mode asks
	public void testCoverTopByCutoutMode() {
		assertEquals("[true, false, false, false]", frame(View.SYSTEM_UI_FLAG_FULLSCREEN, WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT));
		assertEquals("[true, true, false, false]", frame(View.SYSTEM_UI_FLAG_FULLSCREEN, WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES));
		assertEquals("[false, false, false, false]", frame(View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN, WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER));
	}

	public void testWindowFlagsAndListener() {
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				View content = activity.findViewById(android.R.id.content);
				content.setOnSystemUiVisibilityChangeListener(new View.OnSystemUiVisibilityChangeListener() {
					public void onSystemUiVisibilityChange(int visibility) {
						heard = visibility;
					}
				});
				activity.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE);
			}
		});
		getInstrumentation().runOnMainSync(new Runnable() { // after the posted dispatch
			public void run() {}
		});
		assertEquals(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION, heard); // of SYSTEM_UI_CLEARABLE_FLAGS only
		assertEquals(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE, activity.findViewById(android.R.id.content).getWindowSystemUiVisibility());
	}

	// what shows where the window's root doesn't reach: its background's color, else the theme's
	public void testBackground() {
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				activity.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xff123456));
			}
		});
		assertEquals(0xff123456, ATLTestHooks.frameBackground(activity));
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				activity.getWindow().setBackgroundDrawable(null);
			}
		});
		android.content.res.TypedArray a = activity.obtainStyledAttributes(new int[] {android.R.attr.colorBackground});
		int theme = a.getColor(0, 0);
		a.recycle();
		assertEquals(theme, ATLTestHooks.frameBackground(activity));
	}

	public void testInsetsController() {
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				activity.getWindow().getInsetsController().setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
				activity.getWindow().getInsetsController().hide(android.view.WindowInsets.Type.navigationBars());
			}
		});
		getInstrumentation().waitForIdleSync();
		assertEquals("[false, false, true, true]", Arrays.toString(ATLTestHooks.frame(activity)));
	}

	private boolean lightStatusBar() throws ReflectiveOperationException {
		Object controller = activity.getWindow().getInsetsController();
		java.lang.reflect.Method light = controller.getClass().getDeclaredMethod("lightStatusBar");
		light.setAccessible(true);
		return (Boolean)light.invoke(controller);
	}

	// what the window tells the host
	public void testLightStatusBarFlag() throws ReflectiveOperationException {
		frame(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR, 0);
		assertTrue(lightStatusBar());
		frame(0, 0);
		assertFalse(lightStatusBar());
	}

	private static final int GTK_FRAMES_MS = 200; // its passes come from its frame clock, not from the loop
	private volatile int dispatches, layouts;
	private boolean counting;

	private void onMain(Runnable body) {
		getInstrumentation().runOnMainSync(body);
		getInstrumentation().waitForIdleSync();
		getInstrumentation().waitForIdleSync(); // past a dispatch the first pass posted
	}

	// the dispatches and layout passes that body causes in a window with a listener that repeats body
	private String passes(final Runnable body) throws InterruptedException {
		final View content = new View(activity) {
			@Override
			protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
				layouts++;
			}
		};
		onMain(new Runnable() {
			public void run() {
				activity.setContentView(content);
				content.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
					public WindowInsets onApplyWindowInsets(View view, WindowInsets insets) {
						if (++dispatches < 20 && counting)
							body.run();
						return insets;
					}
				});
			}
		});
		for (int i = 0; i < 100 && layouts == 0; i++)
			Thread.sleep(50);
		Thread.sleep(GTK_FRAMES_MS); // the first layout's own passes
		onMain(new Runnable() {
			public void run() {
				dispatches = layouts = 0;
				counting = true;
				body.run();
			}
		});
		Thread.sleep(GTK_FRAMES_MS);
		counting = false;
		return dispatches + " dispatches, " + layouts + " layouts";
	}

	public void testBarsThatStayDispatchNoInsets() throws InterruptedException {
		final WindowInsetsController[] controller = new WindowInsetsController[1];
		onMain(new Runnable() {
			public void run() {
				controller[0] = activity.getWindow().getInsetsController();
				controller[0].hide(WindowInsets.Type.statusBars());
				controller[0].setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
			}
		});
		assertEquals("0 dispatches, 0 layouts", passes(new Runnable() {
			public void run() {
				controller[0].hide(WindowInsets.Type.statusBars());
				controller[0].show(WindowInsets.Type.navigationBars());
				controller[0].setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
			}
		}));
		assertEquals("0 dispatches, 0 layouts", passes(new Runnable() {
			public void run() {
				controller[0].setSystemBarsAppearance(WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
			}
		}));
	}

	private ResumeHookActivity startHooked() {
		Intent intent = new Intent(getInstrumentation().getTargetContext(), ResumeHookActivity.class);
		return (ResumeHookActivity)getInstrumentation().startActivitySync(intent);
	}

	// on a return no dispatch from the activity's creation is left to come
	private void returnTo(ResumeHookActivity hooked, Runnable hook) {
		getInstrumentation().waitForIdleSync();
		Activity other = getInstrumentation().startActivitySync(new Intent(getInstrumentation().getTargetContext(), PlainActivity.class));
		hooked.hook = hook;
		other.finish();
		getInstrumentation().waitForIdleSync();
	}

	public void testABarHiddenInOnResumeReachesTheInsets() {
		final ResumeHookActivity hiding = startHooked();
		returnTo(hiding, new Runnable() {
			public void run() {
				hiding.getWindow().getInsetsController().hide(WindowInsets.Type.statusBars());
			}
		});
		final boolean[] visible = {true};
		onMain(new Runnable() {
			public void run() {
				visible[0] = hiding.getWindow().getDecorView().getRootWindowInsets().isVisible(WindowInsets.Type.statusBars());
				hiding.finish();
			}
		});
		assertFalse(visible[0]);
	}

	public void testContentSetInOnResumeGetsTheInsets() {
		final ResumeHookActivity hooked = startHooked();
		final boolean[] applied = new boolean[1];
		returnTo(hooked, new Runnable() {
			public void run() {
				View content = new FrameLayout(hooked);
				content.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
					public WindowInsets onApplyWindowInsets(View view, WindowInsets insets) {
						applied[0] = true;
						return insets;
					}
				});
				hooked.setContentView(content);
			}
		});
		hooked.finish();
		assertTrue(applied[0]);
	}

	// android.R.id.content is the root here
	public void testAPlainBackgroundLeavesTheContentsPadding() {
		final int[] left = new int[3];
		onMain(new Runnable() {
			public void run() {
				View content = activity.findViewById(android.R.id.content);
				content.setPadding(7, 0, 0, 0);
				activity.getWindow().setBackgroundDrawable(new ColorDrawable(0xff336699));
				left[0] = content.getPaddingLeft();
				activity.getWindow().setBackgroundDrawable(new InsetDrawable(new ColorDrawable(0xff336699), 9));
				left[1] = content.getPaddingLeft();
				activity.getWindow().setBackgroundDrawable(null);
				left[2] = content.getPaddingLeft();
			}
		});
		assertEquals("[7, 9, 0]", Arrays.toString(left));
	}

	// Android has the window's background on another view than the content
	public void testABackgroundWithTheSamePaddingLeavesTheContents() {
		final String[] padding = new String[4];
		onMain(new Runnable() {
			public void run() {
				View content = activity.findViewById(android.R.id.content);
				content.setPadding(7, 6, 5, 4);
				activity.getWindow().setBackgroundDrawable(new InsetDrawable(new ColorDrawable(0xff336699), 0) {
					@Override
					public boolean getPadding(Rect padding) {
						padding.setEmpty();
						return true;
					}
				});
				padding[0] = paddingOf(content);
				content.setPaddingRelative(3, 2, 1, 8);
				activity.getWindow().setBackgroundDrawable(new ColorDrawable(0xff336699));
				padding[1] = paddingOf(content) + content.isPaddingRelative();
				activity.getWindow().setBackgroundDrawable(new InsetDrawable(new ColorDrawable(0xff336699), 9));
				padding[2] = paddingOf(content);
				content.setPadding(7, 6, 5, 4);
				activity.getWindow().setBackgroundDrawable(new InsetDrawable(new ColorDrawable(0xff996633), 9));
				padding[3] = paddingOf(content);
			}
		});
		assertEquals("[7 6 5 4 , 3 2 1 8 true, 9 9 9 9 , 7 6 5 4 ]", Arrays.toString(padding));
	}

	private static String paddingOf(View view) {
		return view.getPaddingLeft() + " " + view.getPaddingTop() + " " + view.getPaddingRight() + " " + view.getPaddingBottom() + " ";
	}

	// inside the pass a listener's requestLayout can get lost
	public void testTheFirstLayoutDispatchesNoInsetsItself() throws InterruptedException {
		Intent intent = new Intent(getInstrumentation().getTargetContext(), FirstLayoutActivity.class);
		final FirstLayoutActivity first = (FirstLayoutActivity)getInstrumentation().startActivitySync(intent);
		for (int i = 0; i < 100 && !first.hidden; i++)
			Thread.sleep(50);
		first.finish();
		assertTrue("dispatched", first.hidden);
		assertFalse("in the layout pass", first.inLayout);
	}

	// the listener hides them again, which changes nothing: the window settles
	public void testAHiddenBarDispatchesInsetsOnce() throws InterruptedException {
		String passes = passes(new Runnable() {
			public void run() {
				activity.getWindow().getInsetsController().hide(WindowInsets.Type.statusBars());
			}
		});
		assertTrue(passes, passes.startsWith("1 dispatches, "));
	}

	// waits: gtk lays out from its frame clock, which an idle loop doesn't mean
	private void assertExcluded(String when, String expected) throws Exception {
		java.lang.reflect.Field rects = activity.getWindow().getClass().getDeclaredField("exclusion_rects");
		rects.setAccessible(true);
		String excluded = null;
		for (int i = 0; i < 100 && !expected.equals(excluded); i++) {
			Thread.sleep(i == 0 ? 0 : 50);
			excluded = Arrays.toString((int[])rects.get(activity.getWindow()));
		}
		assertEquals(when, expected, excluded);
	}

	private void setVisibility(final View view, final int visibility) {
		onMain(new Runnable() {
			public void run() {
				view.setVisibility(visibility);
			}
		});
	}

	// neither a view that isn't shown nor one in a parent that isn't
	public void testAnInvisibleViewExcludesNoGestures() throws Exception {
		final View view = new View(activity);
		final FrameLayout parent = new FrameLayout(activity);
		onMain(new Runnable() {
			public void run() {
				view.setSystemGestureExclusionRects(java.util.Collections.singletonList(new Rect(0, 0, 10, 10)));
				parent.addView(view, new FrameLayout.LayoutParams(20, 20));
				activity.setContentView(parent);
			}
		});
		String shown = "[0, 0, 10, 10]";
		assertExcluded("shown", shown);
		setVisibility(view, View.GONE);
		assertExcluded("GONE", "[]");
		setVisibility(view, View.VISIBLE);
		assertExcluded("shown", shown);
		setVisibility(parent, View.INVISIBLE);
		assertExcluded("INVISIBLE parent", "[]");
		setVisibility(parent, View.VISIBLE);
		assertExcluded("shown", shown);
	}

	// androidx's ViewCompat listener below API 30: insets that differ from the last ones ask for another dispatch
	public void testInsetsThatStayTheSameEndTheRequests() throws Exception {
		int[] dispatches = {0};
		getInstrumentation().runOnMainSync(() -> {
			FrameLayout content = new FrameLayout(activity);
			WindowInsets[] last = new WindowInsets[1];
			content.setOnApplyWindowInsetsListener((view, insets) -> {
				dispatches[0]++;
				if (!insets.equals(last[0])) {
					last[0] = insets;
					view.requestApplyInsets();
				}
				return insets;
			});
			activity.setContentView(content);
		});
		Thread.sleep(1000);
		int first = dispatches[0];
		Thread.sleep(500);
		assertTrue(first + " dispatches", first >= 2);
		assertEquals("the dispatches go on", first, dispatches[0]);
	}
}

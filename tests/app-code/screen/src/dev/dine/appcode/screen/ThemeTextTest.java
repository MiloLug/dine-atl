// SPDX-License-Identifier: MIT
package dev.dine.appcode.screen;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.view.ContextThemeWrapper;
import dev.dine.appcode.helpers.PlainActivity;

// the frame has the shown activity's primary text color, bright exactly in a dark theme
public class ThemeTextTest extends android.test.InstrumentationTestCase {
	public static class DarkActivity extends PlainActivity {}
	public static class LightActivity extends PlainActivity {}
	public static class DayNightActivity extends PlainActivity {}
	public static class RepaintedActivity extends PlainActivity {}
	public static class UnsetColorsActivity extends PlainActivity {}
	public static class NotColorsActivity extends PlainActivity {}

	private static boolean bright(int color) {
		assertTrue("no text color", color != 0);
		return Color.red(color) + Color.green(color) + Color.blue(color) > 3 * 0x80;
	}

	private Context target() {
		return getInstrumentation().getTargetContext();
	}

	private Activity start(Class<? extends Activity> activity) {
		return getInstrumentation().startActivitySync(new Intent(target(), activity));
	}

	private void waitForText(String what, boolean bright) throws InterruptedException {
		for (int i = 0; i < 100 && bright(ATLTestHooks.frameText(target())) != bright; i++)
			Thread.sleep(50);
		assertEquals(what, bright, bright(ATLTestHooks.frameText(target())));
	}

	private void checkThemes(boolean dark, String... themes) {
		for (String name : themes) {
			int theme = target().getResources().getIdentifier(name, "style", "android");
			assertTrue(name, theme != 0);
			TypedArray a = new ContextThemeWrapper(target(), theme).obtainStyledAttributes(new int[] {android.R.attr.textColorPrimary});
			assertEquals(name, dark, bright(a.getColor(0, 0)));
			a.recycle();
		}
	}

	public void testPlatformThemes() {
		checkThemes(true, "Theme", "Theme.Black", "Theme.NoTitleBar", "Theme.Dialog", "Theme.Holo", "Theme.Holo.Dialog",
		            "Theme.Material", "Theme.Material.Dialog", "Theme.DeviceDefault", "Theme.DeviceDefault.Dialog");
		checkThemes(false, "Theme.Light", "Theme.Light.NoTitleBar", "Theme.Holo.Light",
		            "Theme.Holo.Light.DarkActionBar", "Theme.Holo.Light.Dialog", "Theme.Material.Light",
		            "Theme.Material.Light.DarkActionBar", "Theme.DeviceDefault.Light", "Theme.DeviceDefault.Light.Dialog");
	}

	public void testTheShownActivitysTheme() throws InterruptedException {
		Activity dark = start(DarkActivity.class);
		waitForText("dark", true);
		Activity light = start(LightActivity.class);
		waitForText("light over dark", false);
		light.finish();
		waitForText("dark again", true);
		dark.finish();
	}

	public void testAnAppsOwnColorsOverALightParent() throws InterruptedException {
		Activity light = start(LightActivity.class);
		waitForText("light", false);
		Activity repainted = start(RepaintedActivity.class);
		waitForText("repainted", true);
		repainted.finish();
		light.finish();
	}

	private void checkNoColors(Class<? extends Activity> broken) throws InterruptedException {
		Activity light = start(LightActivity.class);
		waitForText("light", false);
		assertTrue("no background", ATLTestHooks.frameBackground(target()) != 0);
		Activity activity = start(broken);
		for (int i = 0; i < 100 && ATLTestHooks.frameText(target()) != 0; i++)
			Thread.sleep(50);
		assertEquals("text", 0, ATLTestHooks.frameText(target()));
		assertEquals("background", 0, ATLTestHooks.frameBackground(target()));
		activity.finish();
		light.finish();
	}

	// the colors are a hint for the host: an app whose theme has none starts all the same
	public void testAThemeWithUnsetColors() throws InterruptedException {
		checkNoColors(UnsetColorsActivity.class);
	}

	public void testAThemeWhoseColorsAreNone() throws InterruptedException {
		checkNoColors(NotColorsActivity.class);
	}

	private int night() {
		return target().getApplicationContext().getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
	}

	private void night(int night) throws InterruptedException {
		ATLTestHooks.setNight(target(), night);
		for (int i = 0; i < 100 && night() != night; i++)
			Thread.sleep(50);
		assertEquals(night, night());
	}

	public void testDayNight() throws InterruptedException {
		int original = night();
		try {
			for (boolean dark : new boolean[] {true, false, true}) {
				night(dark ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
				Activity activity = start(DayNightActivity.class);
				waitForText("night " + dark, dark);
				activity.finish();
				getInstrumentation().waitForIdleSync();
			}
		} finally {
			night(original);
		}
	}
}

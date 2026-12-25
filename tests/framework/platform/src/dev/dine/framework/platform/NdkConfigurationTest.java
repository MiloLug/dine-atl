// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import java.util.Locale;

// AConfiguration_fromAssetManager reads what the activity's Java side sees
public class NdkConfigurationTest extends android.test.InstrumentationTestCase {
	private Activity activity;
	private Configuration original;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		Intent intent = new Intent(getInstrumentation().getTargetContext(), ConfigActivity.class);
		activity = getInstrumentation().startActivitySync(intent);
		original = new Configuration(activity.getResources().getConfiguration());
	}

	@Override
	protected void tearDown() throws Exception {
		ATLTestHooks.setNight(activity, original.uiMode & Configuration.UI_MODE_NIGHT_MASK);
		awaitNight(original.uiMode & Configuration.UI_MODE_NIGHT_MASK);
		update(original);
		activity.finish();
		super.tearDown();
	}

	private void update(final Configuration config) {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				Resources resources = activity.getResources();
				resources.updateConfiguration(config, resources.getDisplayMetrics());
			}
		});
	}

	private void awaitNight(int night) throws Exception {
		for (long end = System.currentTimeMillis() + 5000; System.currentTimeMillis() < end; Thread.sleep(20)) {
			if ((activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == night)
				break;
		}
		getInstrumentation().waitForIdleSync();
	}

	// the public ACONFIGURATION_* values of configuration.h are Configuration's, less their shifts
	private static String expected(Configuration config) {
		boolean soft = config.keyboardHidden == Configuration.KEYBOARDHIDDEN_NO && config.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_YES;
		return "mcc=" + config.mcc + " mnc=" + config.mnc
		    + " language=" + config.locale.getLanguage() + " country=" + config.locale.getCountry()
		    + " orientation=" + config.orientation + " touchscreen=" + config.touchscreen + " density=" + config.densityDpi
		    + " keyboard=" + config.keyboard + " navigation=" + config.navigation + " keysHidden=" + (soft ? 3 : config.keyboardHidden)
		    + " sdkVersion=" + Build.VERSION.SDK_INT
		    + " screenSize=" + (config.screenLayout & Configuration.SCREENLAYOUT_SIZE_MASK)
		    + " screenLong=" + ((config.screenLayout & Configuration.SCREENLAYOUT_LONG_MASK) >> 4)
		    + " layoutDirection=" + ((config.screenLayout & Configuration.SCREENLAYOUT_LAYOUTDIR_MASK) >> 6)
		    + " uiModeType=" + (config.uiMode & Configuration.UI_MODE_TYPE_MASK)
		    + " uiModeNight=" + ((config.uiMode & Configuration.UI_MODE_NIGHT_MASK) >> 4)
		    + " screenWidthDp=" + config.screenWidthDp + " screenHeightDp=" + config.screenHeightDp
		    + " smallestScreenWidthDp=" + config.smallestScreenWidthDp;
	}

	private void check() {
		assertEquals(expected(activity.getResources().getConfiguration()), ATLTestHooks.ndkConfiguration(activity.getAssets()));
	}

	public void testAsStarted() {
		check();
	}

	public void testAfterARotation() {
		Configuration rotated = new Configuration(original);
		rotated.orientation = original.orientation == Configuration.ORIENTATION_LANDSCAPE ? Configuration.ORIENTATION_PORTRAIT : Configuration.ORIENTATION_LANDSCAPE;
		rotated.screenWidthDp = original.screenHeightDp;
		rotated.screenHeightDp = original.screenWidthDp;
		update(rotated);
		assertEquals(rotated.orientation, activity.getResources().getConfiguration().orientation);
		check();
	}

	public void testAfterANightChange() throws Exception {
		for (int night : new int[] {Configuration.UI_MODE_NIGHT_YES, Configuration.UI_MODE_NIGHT_NO}) {
			ATLTestHooks.setNight(activity, night);
			awaitNight(night);
			assertEquals(night, activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK);
			check();
		}
	}

	public void testLocale() {
		Configuration config = new Configuration(original);
		config.setLocale(new Locale("de", "AT"));
		update(config);
		check();
	}
}

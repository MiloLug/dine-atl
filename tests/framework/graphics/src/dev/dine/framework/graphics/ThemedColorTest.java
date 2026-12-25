// SPDX-License-Identifier: MIT
package dev.dine.framework.graphics;

import android.content.Context;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

public class ThemedColorTest extends android.test.InstrumentationTestCase {
	private Resources resources() {
		return getInstrumentation().getTargetContext().getResources();
	}

	private Resources.Theme theme(int... styles) {
		Resources.Theme theme = resources().newTheme();
		for (int style : styles)
			theme.applyStyle(style, false);
		return theme;
	}

	private static int foreground(Resources.Theme theme) {
		TypedArray a = theme.obtainStyledAttributes(new int[] {android.R.attr.colorForeground});
		int color = a.getColor(0, 0);
		a.recycle();
		return color;
	}

	private int drawnForeground(Resources.Theme theme) {
		return drawn(R.drawable.themed_shape, theme);
	}

	private int drawn(int id, Resources.Theme theme) {
		Drawable drawable = resources().getDrawable(id, theme);
		Bitmap bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		drawable.setBounds(0, 0, 4, 4);
		drawable.draw(new Canvas(bitmap));
		return bitmap.getPixel(2, 2);
	}

	public void testContextColorsUseTheTheme() {
		Context context = getInstrumentation().getTargetContext();
		TypedArray a = context.getTheme().obtainStyledAttributes(new int[] {android.R.attr.colorForeground});
		int foreground = a.getColor(0, 0);
		a.recycle();
		assertTrue(foreground != 0);
		assertEquals(foreground, context.getColorStateList(R.color.themed).getDefaultColor());
		assertEquals(foreground, context.getColor(R.color.themed));
	}

	public void testEachThemeHasItsOwnDrawable() {
		assertEquals(0xffff0000, drawnForeground(theme(R.style.Red)));
		assertEquals(0xff0000ff, drawnForeground(theme(R.style.Blue)));
	}

	/* The theme has the key of one that reads the style in the app's own manager, and other values. */
	public void testAThemeOfAnotherManager() {
		AssetManager assets = new AssetManager();
		assertTrue(assets.addAssetPath(getInstrumentation().getTargetContext().getPackageCodePath()) != 0);
		Configuration config = new Configuration(resources().getConfiguration());
		config.uiMode = Configuration.UI_MODE_TYPE_NORMAL | Configuration.UI_MODE_NIGHT_YES;
		Resources.Theme night = new Resources(assets, resources().getDisplayMetrics(), config).newTheme();
		night.applyStyle(R.style.Night, false);
		config.uiMode = Configuration.UI_MODE_TYPE_NORMAL | Configuration.UI_MODE_NIGHT_NO;
		Configuration original = new Configuration(resources().getConfiguration());
		try {
			resources().updateConfiguration(config, null);
			Resources.Theme day = theme(R.style.Night);
			assertEquals(0xff000000, drawn(R.drawable.themed_shape, night));
			assertEquals(0xffffffff, drawn(R.drawable.themed_shape, day));
			assertEquals(0xff000000, drawn(R.drawable.themed_shape, night));
			assertEquals(0xff000000, resources().getColor(R.color.themed, night));
			assertEquals(0xffffffff, resources().getColor(R.color.themed, day));
			assertEquals(0xff000000, resources().getColor(R.color.themed, night));
		} finally {
			resources().updateConfiguration(original, null);
		}
	}

	public void testASelectorsItemsGetTheTheme() {
		assertEquals(0xffff0000, drawn(R.drawable.themed_selector, theme(R.style.Red)));
		assertEquals(0xff0000ff, drawn(R.drawable.themed_selector, theme(R.style.Blue)));
	}

	// a style that isn't forced overrides nothing, also when it is applied again
	public void testAStyleAppliedTwice() {
		Resources.Theme red = theme(R.style.Red, R.style.Blue, R.style.Red);
		Resources.Theme blue = theme(R.style.Blue, R.style.Red);
		assertEquals(0xffff0000, drawnForeground(red));
		assertEquals(0xff0000ff, drawnForeground(blue));
		red.rebase();
		assertEquals(0xffff0000, foreground(red));
	}

	public void testRebaseFollowsTheConfiguration() {
		Resources.Theme theme = theme(R.style.Night);
		Configuration original = new Configuration(resources().getConfiguration());
		Configuration config = new Configuration(original);
		try {
			config.uiMode = Configuration.UI_MODE_TYPE_NORMAL | Configuration.UI_MODE_NIGHT_NO;
			resources().updateConfiguration(config, null);
			theme.rebase();
			assertEquals(0xffffffff, foreground(theme));
			config.uiMode = Configuration.UI_MODE_TYPE_NORMAL | Configuration.UI_MODE_NIGHT_YES;
			resources().updateConfiguration(config, null);
			theme.rebase();
			assertEquals(0xff000000, foreground(theme));
		} finally {
			resources().updateConfiguration(original, null);
		}
	}
}

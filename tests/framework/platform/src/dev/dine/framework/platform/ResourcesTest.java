// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.util.DisplayMetrics;
import android.view.View;
import java.util.Locale;

public class ResourcesTest extends android.test.InstrumentationTestCase {
	private Resources app() {
		return getInstrumentation().getTargetContext().getResources();
	}

	/* The new instance configures the manager that it shares with the app's, so the app's goes last. */
	private Resources make(DisplayMetrics metrics, Configuration config) {
		Resources made = new Resources(app().getAssets(), metrics, config);
		app().updateConfiguration(null, null);
		return made;
	}

	public void testANullConfiguration() {
		Resources resources = make(null, null);
		assertEquals(Locale.getDefault(), resources.getConfiguration().locale);
		assertEquals("1 apple", resources.getQuantityString(R.plurals.apples, 1, 1));
		assertEquals("2 apples", resources.getQuantityString(R.plurals.apples, 2, 2));
	}

	public void testCopiesWhatItIsMadeFrom() {
		DisplayMetrics metrics = new DisplayMetrics();
		metrics.setTo(app().getDisplayMetrics());
		Configuration config = new Configuration(app().getConfiguration());
		config.fontScale = 2;
		Resources resources = make(metrics, config);
		int width = metrics.widthPixels;
		metrics.widthPixels = 1;
		config.fontScale = 3;
		assertEquals(width, resources.getDisplayMetrics().widthPixels);
		assertEquals(2f, resources.getConfiguration().fontScale);
	}

	public void testTheFontScale() {
		Configuration config = new Configuration(app().getConfiguration());
		config.fontScale = 2;
		Resources resources = make(app().getDisplayMetrics(), config);
		DisplayMetrics metrics = resources.getDisplayMetrics();
		assertEquals(2 * metrics.density, metrics.scaledDensity);
		resources.getConfiguration().fontScale = 0; // apps write into the live object
		resources.updateConfiguration(null, null);
		app().updateConfiguration(null, null);
		assertEquals(metrics.density, metrics.scaledDensity);
	}

	public void testAStyledString() {
		CharSequence text = app().getText(R.string.styled);
		assertTrue(text instanceof Spanned);
		Spanned styled = (Spanned)text;
		StyleSpan[] spans = styled.getSpans(0, styled.length(), StyleSpan.class);
		assertEquals(1, spans.length);
		assertEquals(Typeface.BOLD, spans[0].getStyle());
		assertEquals(2, styled.getSpanStart(spans[0]));
		assertEquals(6, styled.getSpanEnd(spans[0]));
		assertEquals("a bold word", app().getString(R.string.styled));
	}

	public void testAFileThatIsNoDrawableThrows() {
		try {
			app().getDrawable(R.raw.digits);
			fail("no exception");
		} catch (Resources.NotFoundException e) {
		}
	}

	public void testAnIconThatCantBeDecoded() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		PackageManager pm = context.getPackageManager();
		assertNull(pm.getDrawable(context.getPackageName(), R.raw.digits, null));
		final Drawable fallback = new ColorDrawable(0);
		ApplicationInfo info = new ApplicationInfo(context.getApplicationInfo()) {
			@Override
			protected Drawable loadDefaultIcon(PackageManager pm) {
				return fallback;
			}
		};
		info.icon = R.raw.digits;
		assertSame(fallback, info.loadIcon(pm));
		assertSame(fallback, pm.getApplicationIcon(info));
		pm.getApplicationIcon(context.getPackageName()); // the app has no icon
	}

	public void testTheLocaleOfAConfiguration() {
		Configuration config = new Configuration();
		assertNull(config.locale);
		assertTrue(config.getLocales().isEmpty());
		config.setLocale(new Locale("iw"));
		assertEquals(config.locale, config.getLocales().get(0));
		assertEquals(View.LAYOUT_DIRECTION_RTL, config.getLayoutDirection());
	}

	public void testAnUpdateKeepsWhatItLeavesUndefined() {
		Configuration config = new Configuration();
		config.uiMode = Configuration.UI_MODE_TYPE_NORMAL | Configuration.UI_MODE_NIGHT_YES;
		Configuration delta = new Configuration();
		delta.uiMode = Configuration.UI_MODE_TYPE_NORMAL;
		config.updateFrom(delta);
		assertEquals(Configuration.UI_MODE_NIGHT_YES, config.uiMode & Configuration.UI_MODE_NIGHT_MASK);
		delta = new Configuration();
		delta.fontScale = 2;
		assertEquals(ActivityInfo.CONFIG_FONT_SCALE, config.updateFrom(delta));
	}
}

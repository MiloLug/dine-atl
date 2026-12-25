// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.content.res.Configuration;
import android.content.res.Resources;
import java.util.Locale;

// the configuration's locale picks the resources
public class LocaleResourcesTest extends android.test.InstrumentationTestCase {
	private Resources resources;
	private Configuration original;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		resources = getInstrumentation().getTargetContext().getResources();
		original = new Configuration(resources.getConfiguration());
	}

	@Override
	protected void tearDown() throws Exception {
		resources.updateConfiguration(original, resources.getDisplayMetrics());
		super.tearDown();
	}

	private String greeting(Locale locale) {
		Configuration config = new Configuration(original);
		config.setLocale(locale);
		resources.updateConfiguration(config, resources.getDisplayMetrics());
		return resources.getString(R.string.greeting);
	}

	public void testTranslations() {
		assertEquals("hallo", greeting(Locale.GERMAN));
		assertEquals("values-de for a region of it", "hallo", greeting(new Locale("de", "AT")));
		assertEquals("hello", greeting(Locale.ENGLISH));
		assertEquals("no translation", "hello", greeting(new Locale("fr", "FR")));
	}

	// resources use the old codes, Locale.toLanguageTag the new ones
	public void testOldLanguageCodes() {
		assertEquals("שלום", greeting(new Locale("iw")));
		assertEquals("שלום", greeting(new Locale("he", "IL")));
	}
}

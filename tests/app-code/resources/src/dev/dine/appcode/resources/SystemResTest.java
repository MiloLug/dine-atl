// SPDX-License-Identifier: MIT
package dev.dine.appcode.resources;

import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.os.Build;
import org.xmlpull.v1.XmlPullParser;

public class SystemResTest extends android.test.InstrumentationTestCase {
	public void testGestureNavigation() {
		Resources system = Resources.getSystem();
		int mode = system.getIdentifier("config_navBarInteractionMode", "integer", "android");
		int inset = system.getIdentifier("config_backGestureInset", "dimen", "android");
		assertTrue(mode != 0 && inset != 0);
		assertEquals(2, system.getInteger(mode));
		assertEquals(Math.round(20 * system.getDisplayMetrics().density), system.getDimensionPixelSize(inset));
	}

	public void testApiLevel() {
		assertEquals(29, Build.VERSION.SDK_INT);
		assertEquals("from values-v24", getInstrumentation().getTargetContext().getString(R.string.level));
	}

	// SystemApplication reads the framework's manifest this way
	public void testCookieOneOpensTheFrameworksManifest() throws Exception {
		XmlResourceParser parser = Resources.getSystem().getAssets().openXmlResourceParser(1, "AndroidManifest.xml");
		try {
			while (parser.next() != XmlPullParser.START_TAG)
				;
			assertEquals("android", parser.getAttributeValue(null, "package"));
		} finally {
			parser.close();
		}
	}
}

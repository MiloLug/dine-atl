// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.atl.ATLTestHooks;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.util.TypedValue;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import org.xmlpull.v1.XmlPullParser;

// res/raw/digits.txt holds "0123456789"
public class AssetManagerTest extends android.test.InstrumentationTestCase {
	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	private static String manifestPackage(XmlResourceParser parser) throws Exception {
		try {
			while (parser.next() != XmlPullParser.START_TAG)
				;
			assertEquals("manifest", parser.getName());
			return parser.getAttributeValue(null, "package");
		} finally {
			parser.close();
		}
	}

	// AssetInputStream seeks with AOSP's whence: 0 from the current place, -1 from the start
	public void testSkipMarkAndResetReadTheRightBytes() throws Exception {
		try (InputStream in = context().getResources().openRawResource(R.raw.digits)) {
			assertTrue(in instanceof AssetManager.AssetInputStream);
			assertTrue(in.markSupported());
			assertEquals(10, in.available());
			assertEquals('0', in.read());
			assertEquals(3, in.skip(3));
			assertEquals('4', in.read());
			in.mark(10);
			assertEquals('5', in.read());
			in.reset();
			assertEquals('5', in.read());
			assertEquals(4, in.skip(100));
			assertEquals(-1, in.read());
			in.reset();
			assertEquals(5, in.available());
			byte[] rest = new byte[10];
			assertEquals(5, in.read(rest));
			assertEquals("56789", new String(rest, 0, 5, "US-ASCII"));
		}
	}

	/** What works on an AssetManager's native part, each with what it reads. */
	private static final class Users {
		final Resources.Theme theme;
		final XmlResourceParser parser;
		final InputStream stream;

		Users(Context context) throws Exception {
			AssetManager assets = AssetManager.class.newInstance();
			assertTrue(assets.addAssetPath(context.getPackageCodePath()) != 0);
			Resources resources = new Resources(assets, null, null);
			theme = resources.newTheme();
			theme.applyStyle(android.R.style.Theme_Material, true);
			parser = resources.getXml(R.xml.sample);
			stream = resources.openRawResource(R.raw.digits);
			assets.close();
		}

		void read() throws Exception {
			TypedValue value = new TypedValue();
			theme.applyStyle(android.R.style.Theme_Material_Light, true);
			assertTrue(theme.resolveAttribute(android.R.attr.textColorPrimary, value, true));
			while (parser.next() != XmlPullParser.START_TAG)
				;
			assertEquals("root", parser.getName());
			assertEquals('0', stream.read());
		}
	}

	private static void collect() throws Exception {
		Runtime.getRuntime().gc();
		System.runFinalization();
		Thread.sleep(20);
	}

	public void testThemeParserAndStreamOutliveClose() throws Exception {
		Users[] users = new Users[20];
		for (int i = 0; i < users.length; i++)
			users[i] = new Users(context());
		for (int i = 0; i < 5; i++)
			collect();
		for (Users one : users)
			one.read();
	}

	private static Object[] parts(Context context) throws Exception {
		Users users = new Users(context);
		return new Object[] {users.theme, users.parser, users.stream};
	}

	public void testEachUserAloneKeepsTheManager() throws Exception {
		Resources.Theme[] themes = new Resources.Theme[20];
		XmlResourceParser[] parsers = new XmlResourceParser[20];
		for (int i = 0; i < 20; i++) {
			themes[i] = (Resources.Theme)parts(context())[0];
			parsers[i] = (XmlResourceParser)parts(context())[1];
		}
		for (int i = 0; i < 5; i++)
			collect();
		TypedValue value = new TypedValue();
		for (int i = 0; i < 20; i++) {
			themes[i].applyStyle(android.R.style.Theme_Material_Light, true);
			assertTrue(themes[i].resolveAttribute(android.R.attr.textColorPrimary, value, true));
			while (parsers[i].next() != XmlPullParser.START_TAG)
				;
			assertEquals("root", parsers[i].getName());
		}
	}

	// the themes and parsers go in the same collection as their managers, in no order
	public void testManagersThatNobodyHoldsAreFreed() throws Exception {
		collect();
		int before = AssetManager.getGlobalAssetManagerCount();
		for (int i = 0; i < 50; i++)
			new Users(context()).read();
		int left = 50;
		for (int i = 0; i < 100 && left >= 10; i++) {
			collect();
			left = AssetManager.getGlobalAssetManagerCount() - before;
		}
		assertTrue(left + " of 50 are left", left < 10);
	}

	// one of the app's native threads may use it, also after the app's end
	public void testAManagerGivenToNativeCodeStays() throws Exception {
		collect();
		int before = AssetManager.getGlobalAssetManagerCount();
		for (int i = 0; i < 20; i++)
			assertNotNull(ATLTestHooks.ndkConfiguration(AssetManager.class.newInstance()));
		for (int i = 0; i < 10; i++)
			collect();
		assertEquals(20, AssetManager.getGlobalAssetManagerCount() - before);
	}

	public void testMissingFilesThrowFileNotFound() throws Exception {
		AssetManager assets = context().getAssets();
		try {
			assets.open("missing.txt");
			fail();
		} catch (FileNotFoundException e) {
		}
		try {
			assets.openFd("missing.txt");
			fail();
		} catch (FileNotFoundException e) {
		}
		try {
			assets.openNonAsset("res/raw/missing.txt");
			fail();
		} catch (FileNotFoundException e) {
		}
		try {
			assets.openNonAssetFd("res/raw/missing.txt");
			fail();
		} catch (FileNotFoundException e) {
		}
	}

	// C's extract_from_apk (ATL's) passes any target name, a one-letter one included
	public void testExtractingToAShortName() throws Exception {
		ApplicationInfo info = context().getApplicationInfo();
		Method extract = AssetManager.class.getMethod("extractFromAPK", String.class, String.class, String.class);
		extract.invoke(null, info.sourceDir, "res/raw/digits.txt", "x");
		File out = new File(info.dataDir, "x");
		try (InputStream in = new FileInputStream(out)) {
			byte[] digits = new byte[16];
			assertEquals(10, in.read(digits));
			assertEquals("0123456789", new String(digits, 0, 10, "US-ASCII"));
		} finally {
			out.delete();
		}
	}

	// a resource's cookie names the APK it came from, even when another one holds the same name
	public void testACookieOpensItsOwnApk() throws Exception {
		Resources resources = context().getResources();
		TypedValue value = new TypedValue();
		resources.getValue(android.R.string.ok, value, true);
		int framework = value.assetCookie;
		resources.getValue(R.string.greeting, value, true);
		int own = value.assetCookie;
		assertTrue(framework > 0 && own > 0 && framework != own);
		AssetManager assets = resources.getAssets();
		assertEquals("android", manifestPackage(assets.openXmlResourceParser(framework, "AndroidManifest.xml")));
		assertEquals("dev.dine.framework.platform", manifestPackage(assets.openXmlResourceParser(own, "AndroidManifest.xml")));
	}

	private void assertValue(int id, boolean resolve, int type, int resourceId) {
		TypedValue value = new TypedValue();
		context().getResources().getValue(id, value, resolve);
		assertEquals(type, value.type);
		assertEquals(resourceId, value.resourceId);
	}

	// resourceId is the resource that held the value: the last one a reference led to
	public void testAValueNamesTheResourceItCameFrom() {
		assertValue(R.string.greeting, true, TypedValue.TYPE_STRING, R.string.greeting);
		assertValue(R.string.alias, true, TypedValue.TYPE_STRING, R.string.greeting);
		assertValue(R.string.alias_of_alias, true, TypedValue.TYPE_STRING, R.string.greeting);
		assertValue(R.string.alias, false, TypedValue.TYPE_REFERENCE, R.string.alias);
		assertEquals("hello", context().getString(R.string.alias_of_alias));
	}

	// res/values-de
	public void testLocalesAreThoseOfTheResources() {
		List<String> locales = Arrays.asList(context().getAssets().getLocales());
		assertTrue(locales.toString(), locales.contains("de"));
		assertFalse(locales.toString(), locales.contains(null));
	}
}

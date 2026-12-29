// SPDX-License-Identifier: MIT
package dev.dine.appcode.isolation;

import android.animation.ValueAnimator;
import android.atl.ATLLoadedAppManager;
import android.graphics.Bitmap;
import android.os.LocaleList;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Choreographer;
import dalvik.system.VMRuntime;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.io.PrintStream;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.FileNameMap;
import java.net.HttpURLConnection;
import java.net.ProxySelector;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.sql.DriverManager;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.Callable;
import java.util.logging.Level;
import java.util.logging.LogManager;
import java.util.logging.Logger;
import java.util.prefs.Preferences;
import java.util.prefs.PreferencesFactory;

/**
 * What shared classes keep in static fields for the app. The two isolation apps with other values each run it, side by side in one VM
 * with --one-vm and on the phone: an app then finds its own values once both have set theirs, and a thread of no app neither's.
 */
public abstract class SharedStatics extends android.test.InstrumentationTestCase {
	private static final boolean ONE_PROCESS = ATLLoadedAppManager.isOneProcess();

	private final int number, target;
	private final Locale locale, second;
	private final String zone, other;

	protected SharedStatics(int number, int target, Locale locale, Locale second, String zone, String other) {
		this.number = number;
		this.target = target;
		this.locale = locale;
		this.second = second;
		this.zone = zone;
		this.other = "dev.dine.appcode.isolation." + other;
	}

	/** On a thread that belongs to no app, though an app's code runs on it. */
	private static <T> T ofNoApp(Callable<T> body) throws Exception {
		Object[] result = new Object[1];
		Throwable[] thrown = new Throwable[1];
		Thread thread = new Thread(() -> {
			try {
				result[0] = body.call();
			} catch (Throwable e) {
				thrown[0] = e;
			}
		}, "no app", 0);
		thread.start();
		thread.join();
		if (thrown[0] != null)
			throw new Exception(thrown[0]);
		@SuppressWarnings("unchecked") T value = (T)result[0];
		return value;
	}

	/** Until the other app has set its values too. */
	private void meet() throws Exception {
		if (!ONE_PROCESS)
			return;
		String name = getInstrumentation().getTargetContext().getPackageName();
		ofNoApp(() -> System.setProperty("dine.statics." + name, "set"));
		for (int i = 0; ofNoApp(() -> System.getProperty("dine.statics." + other)) == null; i++) {
			assertTrue("the two isolation apps run together; not there: " + other, i < 1200);
			Thread.sleep(50);
		}
	}

	// before anything here sets a list: what a thread of no app sets reaches no app
	private void keepsTheVmsLocaleList() throws Exception {
		if (!ONE_PROCESS || number != 1)
			return;
		LocaleList ofVm = LocaleList.getDefault(), before = ofNoApp(LocaleList::getDefault);
		ofNoApp(() -> {
			LocaleList.setDefault(new LocaleList(Locale.CANADA, Locale.TAIWAN));
			return null;
		});
		try {
			assertEquals(Locale.CANADA, ofNoApp(Locale::getDefault));
			assertEquals(ofVm, LocaleList.getDefault());
			assertEquals(ofVm.get(0), Locale.getDefault());
		} finally {
			ofNoApp(() -> {
				LocaleList.setDefault(before);
				return null;
			});
		}
	}

	public void testEachAppHasItsOwn() throws Exception {
		keepsTheVmsLocaleList();
		Locale.setDefault(locale);

		LocaleList list = new LocaleList(second, locale);
		PrintStream out = new PrintStream(System.out, true), err = new PrintStream(System.err, true);
		InputStream in = new ByteArrayInputStream(new byte[] {(byte)number});
		CookieManager cookies = new CookieManager();
		ProxySelector proxies = ProxySelector.getDefault();
		FileNameMap types = file -> "dine/" + number;
		int[] wtf = new int[1], scaled = new int[1];
		ValueAnimator.DurationScaleChangeListener listener = scale -> scaled[0]++;
		Logger global = Logger.getGlobal();

		LocaleList.setDefault(list, 1);
		Locale.setDefault(Locale.Category.FORMAT, second);
		TimeZone.setDefault(TimeZone.getTimeZone(zone));
		System.setProperty("dine.statics", "" + number);
		System.setOut(out);
		System.setErr(err);
		System.setIn(in);
		URL.setURLStreamHandlerFactory(protocol -> null);
		URLConnection.setFileNameMap(types);
		HttpURLConnection.setFollowRedirects(number == 2);
		CookieHandler.setDefault(cookies);
		Authenticator.setDefault(new Authenticator() {});
		DriverManager.setLoginTimeout(number);
		global.setLevel(number == 1 ? Level.FINE : Level.SEVERE);
		Log.setWtfHandler((tag, what, system) -> wtf[0]++);
		Bitmap.setDefaultDensity(100 + number);
		Choreographer.setFrameDelay(20 + number);
		assertTrue(ValueAnimator.registerDurationScaleChangeListener(listener));
		ValueAnimator.setDurationScale(2 + number);
		meet();

		Map<String, Object> wanted = new LinkedHashMap<>(), found = values(), ofNoApp = ofNoApp(SharedStatics::values);
		wanted.put("locales", list);
		wanted.put("adjusted locales", new LocaleList(locale, list));
		wanted.put("locale", locale);
		wanted.put("display locale", locale);
		wanted.put("format locale", second);
		wanted.put("ICU's locale", locale.toString());
		wanted.put("zone", zone);
		wanted.put("ICU's zone", zone);
		wanted.put("property", "" + number);
		wanted.put("out", out);
		wanted.put("err", err);
		wanted.put("in", in);
		wanted.put("file names", types);
		wanted.put("redirects", number == 2);
		wanted.put("cookies", cookies);
		wanted.put("login timeout", number);
		wanted.put("global level", number == 1 ? Level.FINE : Level.SEVERE);
		wanted.put("density", 100 + number);
		wanted.put("frame delay", (long)(20 + number));
		wanted.put("duration scale", (float)(2 + number));
		for (Map.Entry<String, Object> entry : wanted.entrySet()) {
			assertEquals(entry.getKey(), entry.getValue(), found.get(entry.getKey()));
			boolean same = entry.getValue().equals(ofNoApp.get(entry.getKey()));
			if (ONE_PROCESS && entry.getKey().equals("redirects") && number == 2)
				continue; // the VM's default too
			assertEquals(entry.getKey() + " on a thread of no app: " + ofNoApp.get(entry.getKey()), !ONE_PROCESS, same);
		}
		assertSame(proxies, ProxySelector.getDefault());
		if (ONE_PROCESS)
			assertEquals(DisplayMetrics.DENSITY_DEVICE, ofNoApp.get("density"));

		Log.wtf("statics", "a wtf of app " + number);
		assertEquals("its own wtf handler", 1, wtf[0]);
		ValueAnimator.setDurationScale(1);
		assertEquals("its own scale's changes", 2, scaled[0]);
		assertTrue(ValueAnimator.unregisterDurationScaleChangeListener(listener));

		// the default locale moves to the front of the list that was set, or it is the first already
		Locale.setDefault(Locale.CHINA);
		assertEquals(new LocaleList(Locale.CHINA, second, locale), LocaleList.getDefault());
		Locale.setDefault(second);
		assertEquals(new LocaleList(second, locale), LocaleList.getDefault());
		assertEquals(LocaleList.getDefault(), LocaleList.getAdjustedDefault());
	}

	private static Map<String, Object> values() {
		Map<String, Object> values = new LinkedHashMap<>();
		values.put("locales", LocaleList.getDefault());
		values.put("adjusted locales", LocaleList.getAdjustedDefault());
		values.put("locale", Locale.getDefault());
		values.put("display locale", Locale.getDefault(Locale.Category.DISPLAY));
		values.put("format locale", Locale.getDefault(Locale.Category.FORMAT));
		values.put("ICU's locale", android.icu.util.ULocale.getDefault().toString());
		values.put("zone", TimeZone.getDefault().getID());
		values.put("ICU's zone", android.icu.util.TimeZone.getDefault().getID());
		values.put("property", System.getProperty("dine.statics"));
		values.put("out", System.out);
		values.put("err", System.err);
		values.put("in", System.in);
		values.put("file names", URLConnection.getFileNameMap());
		values.put("redirects", HttpURLConnection.getFollowRedirects());
		values.put("cookies", CookieHandler.getDefault());
		values.put("login timeout", DriverManager.getLoginTimeout());
		values.put("global level", Logger.getGlobal().getLevel());
		values.put("density", Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).mDensity);
		values.put("frame delay", Choreographer.getFrameDelay());
		values.put("duration scale", ValueAnimator.getDurationScale());
		return values;
	}

	/** Per process an expected failure (:=bug-tracker::ART-72=:). */
	public void testTargetSdk() throws Exception {
		assertEquals(target, VMRuntime.getRuntime().getTargetSdkVersion());
		assertTrue(!ONE_PROCESS || (int)ofNoApp(() -> VMRuntime.getRuntime().getTargetSdkVersion()) != target);
	}

	public static class Factory implements PreferencesFactory {
		static int asked;

		@Override public Preferences systemRoot() {
			return null;
		}

		@Override public Preferences userRoot() {
			asked++;
			return null;
		}
	}

	/** Android has made its factory before any app starts (ZygoteInit preloads the class); an expected failure (:=bug-tracker::ART-100=:). */
	public void testAPreferencesFactoryOfTheAppComesTooLate() throws Exception {
		System.setProperty("java.util.prefs.PreferencesFactory", Factory.class.getName());
		Preferences.userRoot();
		assertEquals(0, Factory.asked);
	}

	public static class LogConfiguration {
		static int made;

		public LogConfiguration() {
			made++;
		}
	}

	/**
	 * LogManager.getClassInstance asks the context class loader, which is the app's (LoadedApk.initializeJavaContextClassLoader).
	 * Per process an expected failure (:=bug-tracker::ATL-485=:).
	 */
	public void testALogConfigurationClassOfTheApp() throws Exception {
		LogManager manager = LogManager.getLogManager();
		System.setProperty("java.util.logging.config.class", LogConfiguration.class.getName());
		try {
			manager.readConfiguration();
		} finally {
			System.clearProperty("java.util.logging.config.class");
		}
		assertEquals(1, LogConfiguration.made);
	}

	/** Per process an expected failure (:=bug-tracker::ART-72=:). */
	public void testTemporaryFiles() throws Exception {
		File made = File.createTempFile("statics", null), byPath = Files.createTempFile("statics", null).toFile();
		assertTrue(made.delete());
		assertTrue(byPath.delete());
		File cache = getInstrumentation().getTargetContext().getCacheDir();
		assertEquals(cache, made.getParentFile());
		assertEquals(cache, byPath.getParentFile());
	}
}

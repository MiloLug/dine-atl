// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.atl.ATLLoadedApp;
import android.content.ContentResolver;
import android.content.Context;
import android.location.LocationManager;
import android.provider.Settings;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.FutureTask;

public class SettingsTest extends android.test.InstrumentationTestCase {
	private ContentResolver resolver;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		resolver = getInstrumentation().getTargetContext().getContentResolver();
	}

	public void testDefaults() throws Exception {
		assertEquals(1, Settings.System.getInt(resolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 0));
		assertEquals(1f, Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE));
		assertEquals(1f, Settings.System.getFloat(resolver, Settings.System.FONT_SCALE));
		assertEquals(1, Settings.Global.getInt(resolver, Settings.Global.DEVICE_PROVISIONED));
		assertEquals(1, Settings.Secure.getInt(resolver, "user_setup_complete", 0));
		assertEquals("", Settings.Secure.getString(resolver, Settings.Secure.DEFAULT_INPUT_METHOD));
		assertEquals("", Settings.Secure.getString(resolver, Settings.Secure.ENABLED_INPUT_METHODS));
		assertEquals(60000L, Settings.System.getLong(resolver, Settings.System.SCREEN_OFF_TIMEOUT));
	}

	@SuppressWarnings("unchecked")
	public void testInputMethods() throws Exception {
		InputMethodManager manager =
			(InputMethodManager)getInstrumentation().getTargetContext().getSystemService(Context.INPUT_METHOD_SERVICE);
		Field field = InputMethodManager.class.getDeclaredField("input_method_list");
		field.setAccessible(true);
		List<InputMethodInfo> methods = (List<InputMethodInfo>)field.get(manager);
		methods.add(new InputMethodInfo("a.b/.One"));
		methods.add(new InputMethodInfo("a.b/.Two"));
		try {
			assertEquals("a.b/.One", Settings.Secure.getString(resolver, Settings.Secure.DEFAULT_INPUT_METHOD));
			assertEquals("a.b/.One:a.b/.Two", Settings.Secure.getString(resolver, Settings.Secure.ENABLED_INPUT_METHODS));
		} finally {
			methods.clear();
		}
	}

	// as a native thread that attaches without a group, where the VM has several apps
	public void testInputMethodsOnAThreadOfNoApp() throws Exception {
		ThreadGroup root = Thread.currentThread().getThreadGroup();
		while (root.getParent() != null)
			root = root.getParent();
		FutureTask<String> read = new FutureTask<>(() -> {
			assertNull(ATLLoadedApp.ofCurrentThread());
			return Settings.Secure.getString(resolver, Settings.Secure.DEFAULT_INPUT_METHOD)
				+ "|" + Settings.Secure.getString(resolver, Settings.Secure.ENABLED_INPUT_METHODS);
		});
		new Thread(root, read).start();
		assertEquals("|", read.get());
	}

	public void testNoValue() {
		assertNull(Settings.System.getString(resolver, "dine_none"));
		assertNull(Settings.Secure.getString(resolver, "dine_none"));
		assertNull(Settings.Global.getString(resolver, "dine_none"));
		assertEquals(5, Settings.Secure.getInt(resolver, "dine_none", 5));
		assertEquals(5L, Settings.Global.getLong(resolver, "dine_none", 5));
		try {
			Settings.Secure.getInt(resolver, "dine_none");
		} catch (Settings.SettingNotFoundException e) {
			assertEquals("dine_none", e.getMessage());
			return;
		}
		fail("a value");
	}

	public void testMovedNames() {
		assertEquals("1.0", Settings.System.getString(resolver, Settings.Global.WINDOW_ANIMATION_SCALE));
		assertEquals("1", Settings.Secure.getString(resolver, Settings.Global.DEVICE_PROVISIONED));
		assertEquals("content://settings/global/airplane_mode_on",
		             Settings.System.getUriFor(Settings.Global.AIRPLANE_MODE_ON).toString());
	}

	public void testUris() {
		assertEquals("content://settings/system/ringtone", Settings.System.DEFAULT_RINGTONE_URI.toString());
		assertEquals("content://settings/system/notification_sound", Settings.System.DEFAULT_NOTIFICATION_URI.toString());
		assertEquals("content://settings/system/alarm_alert", Settings.System.DEFAULT_ALARM_ALERT_URI.toString());
		assertEquals("content://settings/secure/x", Settings.Secure.getUriFor("x").toString());
		assertEquals("content://settings/global/x", Settings.Global.getUriFor("x").toString());
	}

	public void testAndroidId() {
		String id = Settings.Secure.getString(resolver, Settings.Secure.ANDROID_ID);
		assertTrue(id, id.matches("[0-9a-f]{16}"));
		assertEquals(id, Settings.Secure.getString(resolver, Settings.Secure.ANDROID_ID));
		assertEquals(id, Settings.System.getString(resolver, Settings.Secure.ANDROID_ID));
	}

	public void testLocationProviderEnabled() {
		LocationManager manager = (LocationManager)getInstrumentation().getTargetContext().getSystemService(Context.LOCATION_SERVICE);
		assertEquals(manager.isProviderEnabled(LocationManager.PASSIVE_PROVIDER),
		             Settings.Secure.isLocationProviderEnabled(resolver, LocationManager.PASSIVE_PROVIDER));
		assertFalse(Settings.Secure.isLocationProviderEnabled(resolver, "none"));
	}

	public void testAppsCannotWrite() {
		assertFalse(Settings.System.canWrite(getInstrumentation().getTargetContext()));
		try {
			Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 1);
			fail("written");
		} catch (SecurityException e) {
		}
		try {
			Settings.Secure.putString(resolver, "x", "1");
			fail("written");
		} catch (SecurityException e) {
		}
		try {
			Settings.Global.putFloat(resolver, "x", 1);
			fail("written");
		} catch (SecurityException e) {
		}
		assertEquals(102, Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 0));
	}
}

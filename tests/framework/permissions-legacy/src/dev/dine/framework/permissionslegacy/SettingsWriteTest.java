// SPDX-License-Identifier: MIT
package dev.dine.framework.permissionslegacy;

import android.Manifest;
import android.atl.ATLLoadedApp;
import android.content.ContentResolver;
import android.content.Context;
import android.provider.Settings;
import java.util.List;

// targetSdk 22 with WRITE_SETTINGS, which Android grants at install: a write answers false and stores nothing
public class SettingsWriteTest extends android.test.InstrumentationTestCase {
	public void testSystemAnswersFalse() {
		Context context = getInstrumentation().getTargetContext();
		ContentResolver resolver = context.getContentResolver();
		assertFalse(Settings.System.canWrite(context));
		assertFalse(Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 1));
		assertFalse(Settings.System.putString(resolver, "dine_none", "1"));
		assertEquals(102, Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 0));
		assertNull(Settings.System.getString(resolver, "dine_none"));
	}

	public void testSystemRefusesWithoutTheDeclaration() {
		ContentResolver resolver = getInstrumentation().getTargetContext().getContentResolver();
		List<String> requested = ATLLoadedApp.ofCurrentThreadOrThrow().pkg.requestedPermissions;
		assertTrue(requested.remove(Manifest.permission.WRITE_SETTINGS));
		try {
			Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 1);
			fail("written");
		} catch (SecurityException e) {
		} finally {
			requested.add(Manifest.permission.WRITE_SETTINGS);
		}
	}

	public void testSecureAndGlobalRefuse() {
		ContentResolver resolver = getInstrumentation().getTargetContext().getContentResolver();
		try {
			Settings.Secure.putInt(resolver, "x", 1);
			fail("written");
		} catch (SecurityException e) {
		}
		try {
			Settings.Global.putInt(resolver, "x", 1);
			fail("written");
		} catch (SecurityException e) {
		}
	}
}

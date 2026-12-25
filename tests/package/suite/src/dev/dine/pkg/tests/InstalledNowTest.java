// SPDX-License-Identifier: MIT
package dev.dine.pkg.tests;

import android.Manifest;
import android.atl.ATLInstaller;
import android.atl.ATLLoadedApp;
import android.atl.ATLLoadedAppManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import java.io.IOException;
import java.lang.reflect.Field;

/** What PackageManager says of a package that this process loaded before it was updated or uninstalled. */
public class InstalledNowTest extends android.test.InstrumentationTestCase {
	private static final String SHOWN = "dev.dine.pkg.shown";

	private Context context;
	private PackageManager pm;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		pm = context.getPackageManager();
		install("shown");
		assertEquals(10, pm.getApplicationIcon(SHOWN).getIntrinsicWidth());
		assertNotNull("not loaded", ATLLoadedAppManager.peekAppFromPackageName(SHOWN));
	}

	@Override
	protected void tearDown() throws Exception {
		ATLInstaller.uninstall(SHOWN);
		super.tearDown();
	}

	private static void install(String fixture) throws Exception {
		assertEquals(PackageInstaller.STATUS_SUCCESS, ATLInstaller.commit(ATLInstaller.stage(Fixtures.apk(fixture)), false, false, null).status);
	}

	private static Intent explicit(String name) {
		return new Intent().setComponent(new ComponentName(SHOWN, SHOWN + name));
	}

	public void testAnUpdateIsSeen() throws Exception {
		install("shown-v2");
		ApplicationInfo expected = pm.getPackageInfo(SHOWN, 0).applicationInfo;
		ApplicationInfo info = pm.getApplicationInfo(SHOWN, 0);
		assertEquals(expected.sourceDir, info.sourceDir);
		assertEquals(expected.icon, info.icon);
		assertEquals(new ComponentName(SHOWN, SHOWN + ".Next"), pm.getLaunchIntentForPackage(SHOWN).getComponent());
		assertNull(pm.resolveActivity(explicit(".Main"), 0));
		ResolveInfo next = pm.resolveActivity(explicit(".Next"), 0);
		assertEquals(expected.sourceDir, next.activityInfo.applicationInfo.sourceDir);
		assertEquals(PackageManager.PERMISSION_GRANTED, pm.checkPermission(Manifest.permission.INTERNET, SHOWN));
		// not the loaded version's; both versions have the same values
		assertNotSame(ATLLoadedAppManager.peekAppFromPackageName(SHOWN).default_resources, pm.getResourcesForApplication(SHOWN));
		assertEquals(20, pm.getApplicationIcon(SHOWN).getIntrinsicWidth());
		assertEquals(20, pm.getActivityIcon(new ComponentName(SHOWN, SHOWN + ".Next")).getIntrinsicWidth());
	}

	public void testAnUninstallIsSeen() throws Exception {
		ApplicationInfo before = pm.getApplicationInfo(SHOWN, 0);
		assertEquals(PackageInstaller.STATUS_SUCCESS, ATLInstaller.uninstall(SHOWN).status);
		try {
			pm.getApplicationInfo(SHOWN, 0);
			fail("an uninstalled package has info");
		} catch (PackageManager.NameNotFoundException expected) {
		}
		try {
			pm.getResourcesForApplication(before);
			fail("an uninstalled package has resources");
		} catch (PackageManager.NameNotFoundException expected) {
		}
		try {
			pm.getApplicationEnabledSetting(SHOWN);
			fail("an uninstalled package has a state");
		} catch (IllegalArgumentException expected) {
		}
		assertNull(pm.getLaunchIntentForPackage(SHOWN));
		assertNull(pm.resolveActivity(explicit(".Main"), 0));
		assertEquals(0, pm.queryIntentActivities(explicit(".Main"), 0).size());
	}

	public void testAQueryMakesNoApplication() throws Exception {
		Context other = context.createPackageContext("dev.dine.pkg.spoofdeny", 0);
		other.getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_VIEW, Uri.parse("content://dev.dine.pkg.none/a")), 0);
		// getApplicationContext() answers null for a package that isn't running, made or not
		Field application = ATLLoadedApp.class.getDeclaredField("application");
		application.setAccessible(true);
		assertNull(application.get(ATLLoadedAppManager.peekAppFromPackageName("dev.dine.pkg.spoofdeny")));
	}

	public void testAManifestWithNothingToRunIsRefused() {
		try {
			ATLInstaller.stage(Fixtures.apk("bare"));
			fail("staged an APK without an application");
		} catch (IOException e) {
			assertTrue(e.getMessage(), e.getMessage().contains("(" + PackageManager.INSTALL_PARSE_FAILED_MANIFEST_EMPTY + ")"));
		}
	}

	public void testAnAppNamesItsOwnInstaller() throws Exception {
		String own = context.getPackageName();
		pm.setInstallerPackageName(own, "dev.dine.pkg.missing");
		assertNull(pm.getInstallerPackageName(own));
		try {
			pm.setInstallerPackageName(SHOWN, own);
			fail("changed another package's installer");
		} catch (SecurityException expected) {
		}

		PackageManager shown = context.createPackageContext(SHOWN, 0).getPackageManager();
		shown.setInstallerPackageName(SHOWN, "dev.dine.pkg.ext");
		assertEquals("dev.dine.pkg.ext", pm.getInstallerPackageName(SHOWN));
		shown.setInstallerPackageName(SHOWN, "dev.dine.pkg.extb"); // another certificate
		assertEquals("dev.dine.pkg.ext", pm.getInstallerPackageName(SHOWN));
		shown.setInstallerPackageName(SHOWN, null);
		assertNull(pm.getInstallerPackageName(SHOWN));
	}
}

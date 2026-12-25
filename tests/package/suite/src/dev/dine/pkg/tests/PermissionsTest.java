// SPDX-License-Identifier: MIT
package dev.dine.pkg.tests;

import android.atl.ATLInstaller;
import android.atl.ATLRegistry;
import android.atl.ATLTestHooks;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;

// The installer and the registry's runtime permission answers: a new install, or one over a
// generated stub, starts with none, a replace keeps them, an uninstall takes them. Each test leaves
// the package as the suite found it.
public class PermissionsTest extends android.test.InstrumentationTestCase {
	private static final String PKG = "dev.dine.pkg.driver";
	private static final String GMS = "com.google.android.gms";
	private static final String FINE = "android.permission.ACCESS_FINE_LOCATION";

	private static void install(String fixture) throws Exception {
		ATLInstaller.Result result = ATLInstaller.commit(ATLInstaller.stage(Fixtures.apk(fixture)), false, false, null);
		assertEquals(PackageInstaller.STATUS_SUCCESS, result.status);
	}

	private static void uninstall(String pkg) {
		assertEquals(PackageInstaller.STATUS_SUCCESS, ATLInstaller.uninstall(pkg).status);
	}

	private static void answer(String pkg) {
		ATLTestHooks.setPermissionFlags(pkg, FINE, PackageManager.FLAG_PERMISSION_USER_FIXED);
	}

	private static boolean holds(String pkg) {
		return ATLRegistry.get().permissionFlags(pkg).containsKey(FINE);
	}

	// as answers left by a package of the same name that is gone (a reset Keychain has its twin)
	public void testNewInstallClears() throws Exception {
		answer(PKG);
		install("driver");
		assertFalse(holds(PKG));
		uninstall(PKG);
	}

	// the suite's prefix has gms's generated row; its uninstall puts the row back
	public void testInstallOverAStubClears() throws Exception {
		answer(GMS);
		install("gms");
		boolean held = holds(GMS);
		uninstall(GMS);
		assertFalse(held);
	}

	public void testReplaceKeeps() throws Exception {
		install("driver");
		answer(PKG);
		install("driver-v2");
		assertTrue(holds(PKG));
		uninstall(PKG);
	}

	public void testUninstallClears() throws Exception {
		install("driver");
		answer(PKG);
		uninstall(PKG);
		assertFalse(holds(PKG));
	}
}

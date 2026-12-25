// SPDX-License-Identifier: MIT
package dev.dine.pkg.tests;

import android.atl.ATLInstaller;
import android.atl.ATLKeystore;
import android.content.pm.PackageInstaller;

// The installer and the system slot's keystore: a new install, or one over a generated stub, starts
// with no keys, a replace keeps them, an uninstall takes them. Each test leaves the package as the
// suite found it.
public class KeystoreTest extends android.test.InstrumentationTestCase {
	private static final String PKG = "dev.dine.pkg.driver";
	private static final String GMS = "com.google.android.gms";
	private static final byte[] BLOB = {1, 2, 3};

	private static void install(String fixture) throws Exception {
		ATLInstaller.Result result = ATLInstaller.commit(ATLInstaller.stage(Fixtures.apk(fixture)), false, false, null);
		assertEquals(PackageInstaller.STATUS_SUCCESS, result.status);
	}

	private static void uninstall(String pkg) {
		assertEquals(PackageInstaller.STATUS_SUCCESS, ATLInstaller.uninstall(pkg).status);
	}

	private static boolean holds(String pkg, String alias) throws Exception {
		return ATLKeystore.get(pkg, alias) != null;
	}

	// as a wiped prefix leaves keys in the host's store
	public void testNewInstallClears() throws Exception {
		ATLKeystore.put(PKG, "left", BLOB);
		install("driver");
		assertFalse(holds(PKG, "left"));
		uninstall(PKG);
	}

	// the suite's prefix has gms's generated row; its uninstall puts the row back
	public void testInstallOverAStubClears() throws Exception {
		ATLKeystore.put(GMS, "left", BLOB);
		install("gms");
		boolean held = holds(GMS, "left");
		uninstall(GMS);
		assertFalse(held);
	}

	public void testReplaceKeeps() throws Exception {
		install("driver");
		ATLKeystore.put(PKG, "kept", BLOB);
		install("driver-v2");
		assertTrue(holds(PKG, "kept"));
		uninstall(PKG);
	}

	public void testUninstallClears() throws Exception {
		install("driver");
		ATLKeystore.put(PKG, "gone", BLOB);
		uninstall(PKG);
		assertFalse(holds(PKG, "gone"));
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.os.Environment;
import java.io.File;

// No shared storage: "external" storage is the app's own data directory
public class EnvironmentTest extends android.test.InstrumentationTestCase {
	private File dataDir() {
		return new File(getInstrumentation().getTargetContext().getApplicationInfo().dataDir);
	}

	public void testExternalStorageIsTheAppsDataDir() {
		assertEquals(dataDir(), Environment.getExternalStorageDirectory());
		assertEquals(new File(dataDir(), Environment.DIRECTORY_PICTURES), Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES));
	}

	public void testStorageIsNotEmulated() {
		assertFalse(Environment.isExternalStorageEmulated());
		assertFalse(Environment.isExternalStorageEmulated(dataDir()));
	}

	public void testTheAppsStorageIsMounted() {
		assertEquals(Environment.MEDIA_MOUNTED, Environment.getStorageState(new File(dataDir(), "files")));
		assertEquals(Environment.MEDIA_UNKNOWN, Environment.getStorageState(new File("/no/such/root")));
	}
}

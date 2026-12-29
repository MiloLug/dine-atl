// SPDX-License-Identifier: MIT
package dev.dine.appcode.resources;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.util.TypedValue;
import java.io.File;
import java.util.Arrays;
import java.util.List;

/** A context's resources and the directories of its native libraries. */
public class ContextTest extends android.test.InstrumentationTestCase {
	private Context context;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
	}

	/* CONFIG_MNC, not MCC: AOSP's activityInfoConfigNativeToJava swaps the two */
	public void testATypedArrayNamesTheConfigurationItDependsOn() {
		TypedArray array = context.getResources().obtainTypedArray(R.array.country);
		TypedValue value = new TypedValue();
		assertTrue(array.getValue(0, value));
		assertEquals(ActivityInfo.CONFIG_MNC, array.getChangingConfigurations());
		assertEquals(ActivityInfo.CONFIG_MNC, value.changingConfigurations);
		array.recycle();
	}

	// ATL's natives first: an app's library of the same name doesn't replace ATL's
	public void testAtlsLibrariesComeFirst() {
		String path = System.getProperty("java.library.path");
		String app = context.getApplicationInfo().nativeLibraryDir;
		assertNotNull(app);
		// ART's DexPathList prints the directories findLibrary searches, in order
		String loader = context.getClassLoader().toString();
		String key = "nativeLibraryDirectories=[";
		int at = loader.indexOf(key);
		assertTrue(loader, at >= 0);
		List<String> dirs = Arrays.asList(loader.substring(at + key.length(), loader.indexOf(']', at)).split(", "));
		if (path.isEmpty()) { // on iOS ATL's natives are in Dine's binary
			assertEquals(loader, 0, dirs.indexOf(app));
			return;
		}
		assertEquals(loader, new File(path.split(":")[0]).getPath(), dirs.get(0));
		assertTrue(loader, dirs.indexOf(app) > 0);
	}

	public void testANullOverrideThrows() {
		try {
			context.createConfigurationContext((Configuration)null);
			fail("a context of no configuration");
		} catch (IllegalArgumentException expected) {
		}
	}
}

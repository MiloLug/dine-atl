// SPDX-License-Identifier: MIT
package dev.dine.pkg.tests;

import android.app.Service;
import android.atl.ATLLoadedApp;
import android.atl.ATLLoadedAppManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.Arrays;

/** A context of another installed package: its own data and code, its creator's running app (main Looper); no Application until a component of it runs there. */
public class PackageContextTest extends android.test.InstrumentationTestCase {
	private static final String EXT = "dev.dine.pkg.ext";

	private Context ext() throws Exception {
		return getInstrumentation().getTargetContext().createPackageContext(EXT, Context.CONTEXT_INCLUDE_CODE);
	}

	private File extDataDir() throws Exception {
		return new File(getInstrumentation().getTargetContext().getPackageManager().getApplicationInfo(EXT, 0).dataDir);
	}

	public void testNoApplicationWhileNotRunning() throws Exception {
		assertNull(ext().getApplicationContext());
	}

	public void testContextsOfAPackageShareItsCode() throws Exception {
		assertSame(ext().getClassLoader().loadClass(EXT + ".Ext"), ext().getClassLoader().loadClass(EXT + ".Ext"));
	}

	public void testAStandInHasTheSystemsResources() throws Exception {
		Context creator = getInstrumentation().getTargetContext();
		String gms = "com.google.android.gms";
		assertSame(Resources.getSystem(), creator.getPackageManager().getResourcesForApplication(gms));
		String loader = creator.createPackageContext(gms, Context.CONTEXT_INCLUDE_CODE).getClassLoader().toString();
		assertTrue(loader, loader.contains("gstub.jar"));
		assertFalse(loader, loader.contains("ghax.jar"));
	}

	public void testResourcesOpenNoCode() throws Exception {
		Context creator = getInstrumentation().getTargetContext();
		String pkg = "dev.dine.pkg.spoof";
		creator.createPackageContext(pkg, 0).getResources();
		creator.getPackageManager().getResourcesForApplication(pkg);
		Field loader = ATLLoadedApp.class.getDeclaredField("class_loader");
		loader.setAccessible(true);
		assertNull(loader.get(ATLLoadedApp.ofCurrentThreadOrThrow().other(pkg)));
	}

	// extb, since ext has no Application in testNoApplicationWhileNotRunning
	public void testAStartedServiceLivesInTheCreator() throws Exception {
		Context creator = getInstrumentation().getTargetContext();
		Context extb = creator.createPackageContext("dev.dine.pkg.extb", Context.CONTEXT_INCLUDE_CODE);
		String name = EXT + ".ExtService";
		assertNotNull(creator.startService(new Intent().setClassName("dev.dine.pkg.extb", name)));
		getInstrumentation().waitForIdleSync();
		Service service = (Service)extb.getClassLoader().loadClass(name).getField("started").get(null);
		assertSame(creator.getMainLooper(), service.getMainLooper());
		Context application = extb.getApplicationContext();
		assertNotNull(application);
		assertSame(application, service.getApplicationContext());
		assertEquals("dev.dine.pkg.extb", application.getPackageName());
		assertSame(creator.getMainLooper(), application.getMainLooper());
	}

	public void testFilesDirIsThePackages() throws Exception {
		assertEquals(new File(extDataDir(), "files"), ext().getFilesDir());
	}

	public void testCacheDirIsThePackages() throws Exception {
		File cache = ext().getCacheDir();
		assertEquals(new File(extDataDir(), "cache"), cache);
		assertTrue(cache.isDirectory());
	}

	public void testPreferencesAreThePackages() throws Exception {
		SharedPreferences prefs = ext().getSharedPreferences("context_test", 0);
		assertTrue(prefs.edit().putInt("written", 1).commit());
		assertTrue(new File(extDataDir(), "shared_prefs/context_test.xml").exists());
	}

	// a package context and the contexts made from it live in their creator's running app
	public void testMainLooperIsTheCreators() throws Exception {
		Context creator = getInstrumentation().getTargetContext();
		assertNotNull(creator.getMainLooper());
		assertSame(creator.getMainLooper(), ext().getMainLooper());
		assertSame(creator.getMainLooper(), ext().createConfigurationContext(new Configuration()).getMainLooper());
		assertSame(creator.getMainLooper(), creator.createPackageContext("android", 0).getMainLooper());
	}

	// a display change updates the configuration of each record
	public void testItsRecordIsListed() throws Exception {
		ext();
		assertTrue(Arrays.asList(ATLLoadedAppManager.records()).contains(ATLLoadedApp.ofCurrentThreadOrThrow().other(EXT)));
	}

	// the app that uses the package's classes cleans up their objects, also those that a thread of no app makes
	public void testObjectsOfItsClassesAreFinalizedInTheCreator() throws Exception {
		Class<?> ext = ext().getClassLoader().loadClass(EXT + ".Ext");
		ThreadGroup outside = Thread.currentThread().getThreadGroup();
		while (outside.getParent() != null)
			outside = outside.getParent();
		Thread maker = new Thread(outside, () -> {
			try {
				ext.getMethod("makeFinalizable").invoke(null);
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException(e);
			}
		});
		maker.start();
		maker.join();
		Object in = null;
		for (int i = 0; i < 50 && in == null; i++) {
			Runtime.getRuntime().gc();
			System.runFinalization();
			Thread.sleep(50);
			in = ext.getField("finalizedIn").get(null);
		}
		assertEquals(getInstrumentation().getTargetContext().getPackageName(), in);
	}

	// no other test touches extb's files: its files dir doesn't exist before this call
	public void testFileOutputMakesTheFilesDir() throws Exception {
		Context extb = getInstrumentation().getTargetContext().createPackageContext("dev.dine.pkg.extb", 0);
		try (FileOutputStream out = extb.openFileOutput("state", Context.MODE_PRIVATE)) {
			out.write(1);
		}
		assertEquals(1, new File(extb.getFilesDir(), "state").length());
	}

	public void testFileOutputAppends() throws Exception {
		Context ext = ext();
		for (int i = 0; i < 2; i++) {
			try (FileOutputStream out = ext.openFileOutput("appended", Context.MODE_APPEND)) {
				out.write(i);
			}
		}
		assertEquals(2, ext.getFileStreamPath("appended").length());
		try (FileOutputStream out = ext.openFileOutput("appended", Context.MODE_PRIVATE)) {
			out.write(9);
		}
		assertEquals(1, ext.getFileStreamPath("appended").length());
		assertTrue(Arrays.asList(ext.fileList()).contains("appended"));
		assertTrue(ext.deleteFile("appended"));
		assertFalse(ext.getFileStreamPath("appended").exists());
	}

	public void testFileNamesHaveNoSeparator() throws Exception {
		Context ext = ext();
		try {
			ext.openFileOutput("../escaped", 0).close();
			fail("openFileOutput took a path");
		} catch (IllegalArgumentException expected) {
		}
		try {
			ext.openFileInput("../escaped").close();
			fail("openFileInput took a path");
		} catch (IllegalArgumentException expected) {
		}
		assertFalse(new File(extDataDir(), "escaped").exists());
	}

	public void testDatabaseIsInTheDatabasesDir() throws Exception {
		Context ext = ext();
		assertEquals(new File(extDataDir(), "databases/context_test.db"), ext.getDatabasePath("context_test.db"));
		SQLiteDatabase db = ext.openOrCreateDatabase("context_test.db", 0, null);
		try {
			assertEquals(ext.getDatabasePath("context_test.db").getPath(), db.getPath());
		} finally {
			db.close();
		}
		assertTrue(ext.deleteDatabase("context_test.db"));
	}

	public void testDirIsInTheDataDir() throws Exception {
		File dir = ext().getDir("context_test", 0);
		assertEquals(new File(extDataDir(), "app_context_test"), dir);
		assertTrue(dir.isDirectory());
	}

	public void testUnknownPackage() throws Exception {
		try {
			getInstrumentation().getTargetContext().createPackageContext("dev.dine.pkg.none", 0);
			fail("a context of a package that isn't installed");
		} catch (PackageManager.NameNotFoundException expected) {
		}
	}
}

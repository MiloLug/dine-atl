// SPDX-License-Identifier: MIT
package android.atl;

import android.content.Context;
import android.content.pm.PackageParser;
import android.content.res.Configuration;
import android.content.res.Resources;
import java.util.concurrent.ConcurrentHashMap;

/** The packages loaded in this VM, one ATLLoadedApp each. */
public final class ATLLoadedAppManager {
	// written under the class's lock, read without: a load takes long
	private static final ConcurrentHashMap<String, ATLLoadedApp> apps = new ConcurrentHashMap<>();

	private ATLLoadedAppManager() {}

	/** Whether several apps can run in this process: the build's process_mode. */
	public static native boolean isOneProcess();

	private static boolean isSystem(String packageName) {
		return "android".equals(packageName) || "atl".equals(packageName);
	}

	/** Loads the package at the first call; null when it isn't installed. */
	public static ATLLoadedApp getAppFromPackageName(String packageName) {
		if (packageName == null)
			return null;
		if (isSystem(packageName))
			return ATLLoadedApp.getSystemApplication();
		ATLLoadedApp app = apps.get(packageName);
		if (app != null)
			return app;
		synchronized (ATLLoadedAppManager.class) {
			app = apps.get(packageName);
			if (app != null)
				return app;
			ATLRegistry.Entry entry = ATLRegistry.get().entry(packageName);
			if (entry == null)
				return null;
			app = entry.row.generated
			    ? new ATLLoadedApp(entry.pkg, ATLGStub.classLoader(), new Configuration(Context.sys_config), Resources.getSystem())
			    : ATLLoadedApp.load(entry.pkg);
			apps.put(packageName, app);
			return app;
		}
	}

	/** The loaded app of the package, or null. */
	public static ATLLoadedApp peekAppFromPackageName(String packageName) {
		return packageName != null ? apps.get(packageName) : null;
	}

	/** A loaded app's package as it runs, else the installed one; null for none. */
	public static PackageParser.Package getPackageFromPackageName(String packageName) {
		if (packageName == null)
			return null;
		if (isSystem(packageName))
			return ATLLoadedApp.getSystemApplication().pkg;
		ATLLoadedApp app = apps.get(packageName);
		return app != null ? app.pkg : ATLRegistry.get().pkg(packageName);
	}

	/** All but the system application, in an array of the caller's own. */
	public static ATLLoadedApp[] loaded() {
		return apps.values().toArray(new ATLLoadedApp[0]);
	}

	/** The host's handle of an app, 0 until one runs it. */
	static long nativeApp(ATLLoadedApp app) {
		synchronized (app) {
			return app.native_app;
		}
	}
}

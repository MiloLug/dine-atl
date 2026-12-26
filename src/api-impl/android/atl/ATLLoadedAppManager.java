// SPDX-License-Identifier: MIT
package android.atl;

import android.content.pm.PackageParser;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/** The apps that a host runs in this VM, by their package. */
public final class ATLLoadedAppManager {
	// written under the class's lock, read without: a load takes long
	private static final ConcurrentHashMap<String, ATLLoadedApp> apps = new ConcurrentHashMap<>();

	private ATLLoadedAppManager() {}

	/** Whether several apps can run in this process: the build's process_mode. */
	public static native boolean isOneProcess();

	static boolean isSystem(String packageName) {
		return "android".equals(packageName) || "atl".equals(packageName);
	}

	/** The app for a host to run, loaded at the first call; null when the package isn't installed. */
	static ATLLoadedApp prepare(String packageName) {
		synchronized (ATLLoadedAppManager.class) {
			ATLLoadedApp app = apps.get(packageName);
			if (app == null) {
				PackageParser.Package pkg = ATLRegistry.get().pkg(packageName);
				if (pkg == null)
					return null;
				app = ATLLoadedApp.load(pkg);
				apps.put(packageName, app);
			}
			return app;
		}
	}

	/** The app of the package, or null when no host runs it. */
	public static ATLLoadedApp peekAppFromPackageName(String packageName) {
		return packageName != null ? apps.get(packageName) : null;
	}

	/** The package as it runs, else the installed one; null for none. */
	public static PackageParser.Package getPackageFromPackageName(String packageName) {
		if (packageName == null)
			return null;
		if (isSystem(packageName))
			return ATLLoadedApp.getSystemApplication().pkg;
		ATLLoadedApp app = apps.get(packageName);
		return app != null ? app.pkg : ATLRegistry.get().pkg(packageName);
	}

	/** In an array of the caller's own. */
	public static ATLLoadedApp[] loaded() {
		return apps.values().toArray(new ATLLoadedApp[0]);
	}

	/** Of every run: its own package's record and those of the others it uses, without the system application's. */
	public static ATLLoadedApp[] records() {
		List<ATLLoadedApp> records = new ArrayList<>();
		for (ATLLoadedApp app : apps.values()) {
			records.add(app);
			records.addAll(Arrays.asList(app.others()));
		}
		return records.toArray(new ATLLoadedApp[0]);
	}

	/** The host's handle of an app, 0 until one runs it. */
	static long nativeApp(ATLLoadedApp app) {
		synchronized (app) {
			return app.native_app;
		}
	}
}

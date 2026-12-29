// SPDX-License-Identifier: MIT
package android.atl;

import android.content.pm.PackageParser;
import android.util.Log;
import java.lang.ref.CleanupDomain;
import java.lang.ref.CleanupWorker;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/** The apps that a host runs in this VM, by their package. */
public final class ATLLoadedAppManager {
	private static final String TAG = "ATLLoadedAppManager";
	private static final int CLEAN_MS = 3000; // as long as an end gives its Java clean-up

	private static final ConcurrentHashMap<String, ATLLoadedApp> apps = new ConcurrentHashMap<>();

	/** The host's handle of the last run that got each package; under the class's lock. */
	private static final HashMap<String, Long> claims = new HashMap<>();

	/** By package, the runs whose files, locks and ports may be open; under the class's lock. */
	private static final HashMap<String, List<Opened>> opened = new HashMap<>();

	/** Made at a run's start, so its end needs no memory. It doesn't keep the run once that is let go. */
	static final class Opened {
		private final CleanupWorker worker;
		private final WeakReference<CleanupDomain> domain;
		private volatile boolean let_go;

		Opened(CleanupDomain domain) {
			worker = domain.worker();
			this.domain = new WeakReference<>(domain);
		}
	}

	private ATLLoadedAppManager() {}

	/** Whether several apps can run in this process: the build's process_mode. */
	public static native boolean isOneProcess();

	static boolean isSystem(String packageName) {
		return "android".equals(packageName) || "atl".equals(packageName);
	}

	private static native boolean nativeHasEnded(long app);
	private static native boolean nativeIsOver(long app);
	private static native boolean nativeAwaitOver(long last, long next);

	/**
	 * Gives the package to nativeApp, on its main thread, before anything of it is installed or loaded, once
	 * no other run has it. False: nativeApp has ended meanwhile.
	 */
	static boolean claim(String packageName, long nativeApp) {
		for (;;) {
			long last;
			synchronized (ATLLoadedAppManager.class) {
				if (nativeHasEnded(nativeApp))
					return false;
				Long claimed = claims.get(packageName);
				if (claimed == null || nativeIsOver(claimed)) {
					claims.put(packageName, nativeApp);
					return true;
				}
				last = claimed;
			}
			if (!nativeHasEnded(last))
				throw new IllegalStateException(packageName + " runs already");
			Log.i(TAG, packageName + " waits for the end of its last run");
			if (!nativeAwaitOver(last, nativeApp)) // without the lock: other packages start meanwhile
				return false;
		}
	}

	/**
	 * Closes what the package's runs before this one had open, as the end of an Android process does. The
	 * callers may not hold anything of those runs: a frame of the interpreter keeps all that it has held.
	 */
	private static void closeLeftOpen(String packageName) {
		List<Opened> runs;
		synchronized (ATLLoadedAppManager.class) {
			runs = new ArrayList<>(opened.getOrDefault(packageName, Collections.emptyList()));
		}
		runs.removeIf(run -> !run.let_go);
		if (runs.isEmpty())
			return;
		Runtime.getRuntime().gc();
		long end = System.nanoTime() + CLEAN_MS * 1_000_000L;
		for (Opened run : runs) {
			boolean cleaned = false;
			try {
				cleaned = run.worker.awaitCleaned(Math.max(0, (end - System.nanoTime()) / 1_000_000));
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			boolean held = run.domain.get() != null;
			if (!cleaned)
				Log.w(TAG, packageName + " starts before the finalizers of its last run are through");
			if (held)
				Log.w(TAG, packageName + " starts while something still holds its last run, with what that had open");
			if (cleaned && !held) {
				synchronized (ATLLoadedAppManager.class) {
					opened.get(packageName).remove(run);
				}
			}
		}
	}

	/** The app for a host to run, which has claimed it; null when the package isn't installed. */
	static ATLLoadedApp prepare(String packageName, long nativeApp) {
		// a Package of its own: an app gets it uncopied, and what a run wrote into it may lead to that run
		ATLRegistry.get().forget(packageName);
		ATLAccounts.forget(packageName);
		closeLeftOpen(packageName);
		// without the lock, which other packages' starts and ends need: a load takes long
		PackageParser.Package pkg = ATLRegistry.get().pkg(packageName);
		if (pkg == null)
			return null;
		ATLLoadedApp app = ATLLoadedApp.load(pkg);
		synchronized (app) {
			app.native_app = nativeApp;
		}
		synchronized (ATLLoadedAppManager.class) {
			opened.computeIfAbsent(packageName, name -> new ArrayList<>()).add(app.opened);
		}
		apps.put(packageName, app);
		return app;
	}

	/** At the end of its run. */
	static void remove(ATLLoadedApp app) {
		app.opened.let_go = true;
		apps.remove(app.packageName(), app);
	}

	/** The app of the package, or null when no host runs it. */
	public static ATLLoadedApp peekAppFromPackageName(String packageName) {
		ATLLoadedApp app = packageName != null ? apps.get(packageName) : null;
		return app != null && !app.hasEnded() ? app : null;
	}

	/** Those that haven't ended, in an array of the caller's own. */
	public static ATLLoadedApp[] loaded() {
		List<ATLLoadedApp> loaded = new ArrayList<>(apps.values());
		loaded.removeIf(ATLLoadedApp::hasEnded);
		return loaded.toArray(new ATLLoadedApp[0]);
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

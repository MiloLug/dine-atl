// SPDX-License-Identifier: MIT
package android.atl;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.content.pm.Signature;
import android.os.Process;
import android.util.DisplayMetrics;
import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.KeyStoreException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Every install and uninstall, and the lookup of the app that a host starts. */
public final class ATLInstaller {
	private static final String TAG = "ATLInstaller";

	/** A package that asks for it and is granted it is shown to apps with the signature its meta-data names. */
	public static final String FAKE_SIGNATURE_PERMISSION = "android.permission.FAKE_PACKAGE_SIGNATURE";
	private static final String FAKE_SIGNATURE_KEY = "fake-signature";

	private static final AtomicInteger stagings = new AtomicInteger();

	private ATLInstaller() {}

	/** APKs copied into a staging directory, parsed, and not installed yet. */
	public static final class Staged {
		public final PackageParser.Package pkg;
		private final File dir;
		private final String[] names;

		private Staged(File dir, String[] names, PackageParser.Package pkg) {
			this.dir = dir;
			this.names = names;
			this.pkg = pkg;
		}

		/** What the package asks to be shown with, or null. */
		public String fakeSignature() {
			return ATLInstaller.fakeSignature(pkg);
		}
	}

	public static final class Result {
		/** PackageInstaller.STATUS_*. */
		public final int status;
		/** PackageManager.INSTALL_*, for EXTRA_INSTALL_RESULT. */
		public final int legacyStatus;
		public final String message;
		public final String packageName;
		public final int uid;
		/** Whether the package had a row before, a generated one too. */
		public final boolean replaced;

		private Result(int status, int legacyStatus, String message, String packageName, int uid, boolean replaced) {
			this.status = status;
			this.legacyStatus = legacyStatus;
			this.message = message;
			this.packageName = packageName;
			this.uid = uid;
			this.replaced = replaced;
		}

		private static Result success(String packageName, int uid, boolean replaced) {
			return new Result(PackageInstaller.STATUS_SUCCESS, PackageManager.INSTALL_SUCCEEDED, null, packageName, uid, replaced);
		}

		private static Result failure(int status, int legacyStatus, String packageName, String message) {
			return new Result(status, legacyStatus, message, packageName, -1, false);
		}

		private static Result failure(String packageName, Throwable cause) {
			Log.e(TAG, "failed on " + packageName, cause);
			return failure(PackageInstaller.STATUS_FAILURE, PackageManager.INSTALL_FAILED_INTERNAL_ERROR, packageName, cause.toString());
		}
	}

	// ends a commit with a status of its own
	private static final class Refused extends Exception {
		final Result result;

		Refused(int status, int legacyStatus, String packageName, String message) {
			super(message);
			result = Result.failure(status, legacyStatus, packageName, message);
		}
	}

	/** False when either can't be read. */
	static native boolean sameBytes(String path, String otherPath);

	/** The name an installed package's i-th APK has on disk, 0 being the base. */
	public static String storedName(int i) {
		return i == 0 ? "base.apk" : "split" + i + ".apk";
	}

	public static File newStagingDir() throws IOException {
		while (true) {
			File dir = new File(ATLRegistry.get().stagingDir(), Process.myPid() + "-" + stagings.incrementAndGet());
			if (dir.mkdir())
				return dir;
			if (!dir.exists()) // else a killed process with this pid left it
				throw new IOException("can't make " + dir);
		}
	}

	/** Copies in to a new file and syncs it; closes in. */
	public static void copy(InputStream in, File file) throws IOException {
		try (InputStream source = in; FileOutputStream out = new FileOutputStream(file)) {
			byte[] buffer = new byte[1 << 16];
			for (int n; (n = source.read(buffer)) >= 0;)
				out.write(buffer, 0, n);
			out.getFD().sync();
		}
	}

	/** Deletes what it can of the tree; follows no link. */
	public static void deleteDir(File dir) {
		try {
			Files.walkFileTree(dir.toPath(), new SimpleFileVisitor<Path>() {
				private FileVisitResult delete(Path path) {
					path.toFile().delete();
					return FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
					return delete(file);
				}

				@Override
				public FileVisitResult visitFileFailed(Path file, IOException e) {
					return delete(file);
				}

				@Override
				public FileVisitResult postVisitDirectory(Path visited, IOException e) {
					return delete(visited);
				}
			});
		} catch (IOException e) {
			Log.w(TAG, "can't delete " + dir, e);
		}
	}

	/** The APK's package as installed, without paths and uid; an unsigned APK has no signatures. */
	static PackageParser.Package parse(File apk) throws IOException {
		DisplayMetrics metrics = new DisplayMetrics();
		metrics.setToDefaults();
		PackageParser parser = new PackageParser(apk.getPath());
		PackageParser.Package pkg = parser.parsePackage(apk, apk.getPath(), metrics, 0);
		if (pkg == null || parser.getParseError() != PackageManager.INSTALL_SUCCEEDED)
			throw new IOException(apk.getName() + " is no valid APK (" + parser.getParseError() + ")");
		parser.collectCertificates(pkg, 0);
		fillProcessNames(pkg);
		return pkg;
	}

	// PackageParser leaves an undeclared process null; Android's package manager names it when it scans the package
	private static void fillProcessNames(PackageParser.Package pkg) {
		ApplicationInfo app = pkg.applicationInfo;
		app.processName = processName(app.packageName, app.processName);
		for (PackageParser.Activity activity : pkg.activities)
			activity.info.processName = processName(app.processName, activity.info.processName);
		for (PackageParser.Activity receiver : pkg.receivers)
			receiver.info.processName = processName(app.processName, receiver.info.processName);
		for (PackageParser.Service service : pkg.services)
			service.info.processName = processName(app.processName, service.info.processName);
		for (PackageParser.Provider provider : pkg.providers)
			provider.info.processName = processName(app.processName, provider.info.processName);
	}

	private static String processName(String defaultName, String declared) {
		return declared != null ? declared : defaultName;
	}

	/** Copies the APKs, the base first. */
	public static Staged stage(File... apks) throws IOException {
		File dir = newStagingDir();
		String[] names = new String[apks.length];
		try {
			for (int i = 0; i < apks.length; i++) {
				names[i] = storedName(i);
				copy(new FileInputStream(apks[i]), new File(dir, names[i]));
			}
			ATLRegistry.fsync(dir);
		} catch (IOException | RuntimeException e) {
			deleteDir(dir);
			throw e;
		}
		return stageDir(dir, names);
	}

	/** Takes dir, whose synced files names are the APKs, the base first. */
	public static Staged stageDir(File dir, String[] names) throws IOException {
		try {
			PackageParser.Package pkg = parse(new File(dir, names[0]));
			// each is a directory beside the packages' own, or the platform's
			if (pkg.packageName.startsWith(".") || pkg.packageName.equals("android"))
				throw new IOException("the package name " + pkg.packageName + " isn't allowed");
			return new Staged(dir, names.clone(), pkg);
		} catch (IOException | RuntimeException e) {
			deleteDir(dir);
			throw e;
		}
	}

	public static void abandon(Staged staged) {
		deleteDir(staged.dir);
	}

	/** The hex certificate that pkg asks to be shown with; null when it doesn't ask or names none. */
	public static String fakeSignature(PackageParser.Package pkg) {
		if (!pkg.requestedPermissions.contains(FAKE_SIGNATURE_PERMISSION) || pkg.mAppMetaData == null)
			return null;
		String hex = pkg.mAppMetaData.getString(FAKE_SIGNATURE_KEY);
		return hex != null && !hex.isEmpty() && hex.length() % 2 == 0 && hex.matches("[0-9a-fA-F]+") ? hex : null;
	}

	/** Compares sets; two unsigned packages match. */
	public static boolean sameSigners(Signature[] a, Signature[] b) {
		return new HashSet<>(Arrays.asList(a != null ? a : new Signature[0])).equals(
		    new HashSet<>(Arrays.asList(b != null ? b : new Signature[0])));
	}

	/** Installs staged, whose files are gone afterwards. byApp: an app asked, so Android's rules for an update hold. */
	public static Result commit(Staged staged, boolean byApp, boolean allowFakeSignature, String installer) {
		PackageParser.Package pkg = staged.pkg;
		String name = pkg.packageName;
		ATLRegistry registry = ATLRegistry.get();
		File versionDir = null, newData = null;
		String[] apks = new String[staged.names.length];
		ATLRegistry.Row old = null;
		int uid = 0;
		try {
			registry.entry(name); // parsed before the lock is taken
			registry.beginWrite();
			try {
				old = registry.row(name);
				boolean update = old != null && !old.generated;
				checkAuthorities(registry, pkg);
				if (byApp && update)
					checkUpdate(registry.entry(old), pkg);
				uid = old != null ? old.uid : registry.takeUid();
				File packageDir = registry.packageDir(name);
				makeDir(packageDir);
				long serial;
				File target;
				do { // a process killed before its commit leaves a directory and gives its serial back
					serial = registry.takeSerial();
					target = new File(packageDir, pkg.mVersionCode + "-" + serial);
				} while (target.exists());
				if (!staged.dir.renameTo(target))
					throw new IOException("can't move the APKs into " + packageDir);
				versionDir = target;
				ATLRegistry.fsync(packageDir);
				ATLRegistry.fsync(packageDir.getParentFile());
				File data = registry.dataDir(name);
				if (!data.exists())
					newData = data;
				makeDir(data);
				makeDir(new File(data, "lib"));

				if (!update)
					removeState(registry, name);
				for (int i = 0; i < apks.length; i++)
					apks[i] = "apps/" + name + "/" + versionDir.getName() + "/" + staged.names[i];
				long now = System.currentTimeMillis();
				registry.insert(pkg, uid, apks, allowFakeSignature && staged.fakeSignature() != null, installer,
				                update ? old.firstInstallTime : now, now, serial);
				if (!update)
					clearKeys(name);
				registry.database().setTransactionSuccessful();
			} catch (Refused | IOException | RuntimeException e) { // under the lock: later the places may be another process's
				if (versionDir != null)
					deleteDir(versionDir);
				if (newData != null)
					deleteDir(newData);
				versionDir = newData = null;
				throw e;
			} finally {
				registry.database().endTransaction();
			}
		} catch (Refused | IOException | RuntimeException e) {
			if (versionDir == null)
				deleteDir(staged.dir);
			final File version = versionDir, data = newData;
			if (versionDir == null || !commitStored(registry, name, row -> row != null && !row.generated && row.apks[0].equals(apks[0]), row -> {
				    deleteDir(version);
				    if (data != null && (row == null || row.generated)) // else another process installed it meanwhile
					    deleteDir(data);
			    }))
				return e instanceof Refused ? ((Refused)e).result : Result.failure(name, e);
		}
		registry.forget(name);
		if (old != null && !old.generated)
			deleteDir(registry.file(old.apks[0]).getParentFile());
		return Result.success(name, uid, old != null);
	}

	/* After a commit that threw: whether the row shows its change. Else undo gets the row, both under the lock. With a
	 * database that can't be read the files stay for the registry's sweep. */
	private static boolean commitStored(ATLRegistry registry, String name, Predicate<ATLRegistry.Row> changed, Consumer<ATLRegistry.Row> undo) {
		try {
			registry.beginWrite();
			try {
				ATLRegistry.Row row = registry.row(name);
				if (changed.test(row))
					return true;
				undo.accept(row);
			} finally {
				registry.database().endTransaction();
			}
		} catch (RuntimeException e) {
			Log.e(TAG, "can't tell whether the change of " + name + " is stored", e);
		}
		return false;
	}

	private static void clearKeys(String name) {
		try {
			ATLKeystore.clear(name);
		} catch (KeyStoreException e) { // as on a desktop with no Secret Service
			Log.e(TAG, "can't delete the keys of " + name, e);
		}
	}

	private static void makeDir(File dir) throws IOException {
		if (!dir.isDirectory() && !dir.mkdir())
			throw new IOException("can't make " + dir);
	}

	private static void checkAuthorities(ATLRegistry registry, PackageParser.Package pkg) throws Refused {
		for (String authority : ATLRegistry.authorities(pkg)) {
			String holder = registry.packageForAuthority(authority);
			if (holder != null && !holder.equals(pkg.packageName))
				throw new Refused(PackageInstaller.STATUS_FAILURE_CONFLICT, PackageManager.INSTALL_FAILED_CONFLICTING_PROVIDER,
				                  pkg.packageName, "the provider authority " + authority + " is held by " + holder);
		}
	}

	private static void checkUpdate(ATLRegistry.Entry old, PackageParser.Package pkg) throws Refused {
		if (old == null || !sameSigners(old.pkg.mSignatures, pkg.mSignatures))
			throw new Refused(PackageInstaller.STATUS_FAILURE_CONFLICT, PackageManager.INSTALL_FAILED_UPDATE_INCOMPATIBLE,
			                  pkg.packageName, "the installed package has other signers");
		if (pkg.mVersionCode < old.row.versionCode)
			throw new Refused(PackageInstaller.STATUS_FAILURE_INCOMPATIBLE, PackageManager.INSTALL_FAILED_VERSION_DOWNGRADE,
			                  pkg.packageName, "version " + pkg.mVersionCode + " is lower than the installed " + old.row.versionCode);
	}

	// what a package of the same name left, in the caller's transaction
	private static void removeState(ATLRegistry registry, String name) {
		registry.database().delete("permissions", "pkg = ?", new String[] {name});
		ATLAccountStore.removePackage(registry, name);
	}

	public static Result uninstall(String name) {
		ATLRegistry registry = ATLRegistry.get();
		ATLAccounts.Removal removal = ATLAccounts.Removal.of(name);
		File trash = null;
		int uid = 0;
		try {
			registry.beginWrite();
			try {
				ATLRegistry.Row row = registry.row(name);
				if (row == null)
					throw new Refused(PackageInstaller.STATUS_FAILURE, PackageManager.DELETE_FAILED_INTERNAL_ERROR, name, "not installed");
				if (row.generated)
					throw new Refused(PackageInstaller.STATUS_FAILURE_BLOCKED, PackageManager.DELETE_FAILED_INTERNAL_ERROR, name,
					                  "a part of the system");
				uid = row.uid;
				File dir = new File(registry.trashDir(), name + "-" + registry.takeSerial());
				makeDir(dir);
				trash = dir;
				moveInto(trash, registry.packageDir(name), "apps");
				moveInto(trash, registry.dataDir(name), "data");
				ATLRegistry.fsync(trash);
				ATLRegistry.fsync(registry.packageDir(name).getParentFile());
				ATLRegistry.fsync(registry.dataDir(name).getParentFile());
				registry.delete(name);
				removeState(registry, name);
				if (ATLGStub.PACKAGES.contains(name))
					registry.insertGenerated(name, uid);
				registry.database().setTransactionSuccessful();
			} catch (IOException | RuntimeException e) { // under the lock, as in commit
				if (trash != null && registry.putBack(trash, name))
					deleteDir(trash);
				trash = null;
				throw e;
			} finally {
				registry.database().endTransaction();
			}
		} catch (Refused e) {
			return e.result;
		} catch (IOException | RuntimeException e) {
			final File moved = trash;
			if (trash == null || !commitStored(registry, name, row -> row == null || row.generated, row -> {
				    if (registry.putBack(moved, name))
					    deleteDir(moved);
			    }))
				return Result.failure(name, e);
		}
		registry.forget(name);
		clearKeys(name);
		deleteDir(trash);
		if (removal != null)
			removal.announce();
		return Result.success(name, uid, true);
	}

	private static void moveInto(File trash, File dir, String as) throws IOException {
		if (dir.exists() && !dir.renameTo(new File(trash, as)))
			throw new IOException("can't move " + dir);
	}

	/** ATLPermissions' answers; flags 0 forgets one. */
	static void setPermissionFlags(String name, Map<String, Integer> flags) {
		ATLPermissions.takeReset();
		ATLRegistry registry = ATLRegistry.get();
		registry.beginWrite();
		try {
			for (Map.Entry<String, Integer> flag : flags.entrySet()) {
				if (flag.getValue() == 0)
					registry.database().delete("permissions", "pkg = ? AND name = ?", new String[] {name, flag.getKey()});
				else
					registry.database().execSQL("INSERT OR REPLACE INTO permissions (pkg, name, flags) VALUES (?, ?, ?)",
					                            new Object[] {name, flag.getKey(), flag.getValue()});
			}
			registry.database().setTransactionSuccessful();
		} finally {
			registry.database().endTransaction();
		}
	}

	static void clearPermissions(String name) {
		ATLRegistry registry = ATLRegistry.get();
		registry.write(() -> registry.database().delete("permissions", "pkg = ?", new String[] {name}));
	}

	/** Temporary (:=general-todo::DINE-18=:): forgets every package's answers. */
	static void resetPermissions() {
		ATLRegistry registry = ATLRegistry.get();
		registry.write(() -> registry.database().delete("permissions", null, null));
	}

	private static File[] files(String[] paths) {
		File[] files = new File[paths.length];
		for (int i = 0; i < paths.length; i++)
			files[i] = new File(paths[i]);
		return files;
	}

	/** The app a host runs: the package, or the one in the APKs, installed first when it isn't. native_app is the host's
	 * handle; null when that has ended. */
	public static ATLLoadedApp prepareApp(String[] apks, String packageName, long native_app) throws IOException {
		ATLRegistry registry = ATLRegistry.get();
		String name = packageName;
		if (name != null) {
			ATLRegistry.Row row = registry.row(name);
			if (row == null || row.generated)
				throw new IllegalArgumentException("the package " + name + " isn't installed");
			if (!ATLLoadedAppManager.claim(name, native_app))
				return null;
		} else {
			File[] files = files(apks);
			ATLRegistry.Row row = registry.rowHolding(files);
			Staged staged = row == null ? stage(files) : null;
			name = row != null ? row.name : staged.pkg.packageName;
			boolean commits = false;
			try {
				if (!ATLLoadedAppManager.claim(name, native_app))
					return null;
				row = registry.rowHolding(files); // again: the claim may have waited
				if (row == null && staged == null)
					staged = stage(files);
				String now = row != null ? row.name : staged.pkg.packageName;
				if (!now.equals(name))
					throw new IOException(apks[0] + " was " + name + " and is " + now + " now");
				if (row == null) {
					commits = true;
					Result result = commit(staged, false, false, null);
					if (result.status != PackageInstaller.STATUS_SUCCESS)
						throw new IOException("can't install " + result.packageName + ": " + result.message);
				}
			} finally {
				if (staged != null && !commits)
					abandon(staged);
			}
		}
		ATLLoadedApp app = ATLLoadedAppManager.prepare(name, native_app);
		if (app == null)
			throw new IOException("can't load " + name);
		return app;
	}

	/** The --install of a host: prints a line, answers the exit status. */
	public static int cliInstall(String[] apks, boolean allowFakeSignature) {
		File[] files = files(apks);
		ATLRegistry registry = ATLRegistry.get();
		ATLRegistry.Row row = registry.rowHolding(files);
		if (row != null && !(allowFakeSignature && !row.fakeSignature && fakeSignature(registry.pkg(row.name)) != null)) {
			System.out.println("Success: " + row.name + " uid " + row.uid + " (already installed)");
			return 0;
		}
		Result result;
		try {
			result = commit(stage(files), false, allowFakeSignature, null);
		} catch (IOException e) {
			result = Result.failure(PackageInstaller.STATUS_FAILURE_INVALID, PackageManager.INSTALL_FAILED_INVALID_APK, apks[0], e.getMessage());
		}
		return report(result);
	}

	/** As cliInstall, for --uninstall. */
	public static int cliUninstall(String name) {
		return report(uninstall(name));
	}

	private static int report(Result result) {
		if (result.status == PackageInstaller.STATUS_SUCCESS) {
			System.out.println("Success: " + result.packageName + " uid " + result.uid);
			return 0;
		}
		System.out.println("Failure [status " + result.status + "]: " + result.packageName + ": " + result.message);
		return 1;
	}
}

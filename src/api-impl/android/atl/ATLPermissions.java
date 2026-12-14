/*
 * Portions Copyright (C) 2006, 2015 The Android Open Source Project, from packages/apps/PackageInstaller:
 * src/com/android/packageinstaller/permission/ui/GrantPermissionsActivity.java,
 * src/com/android/packageinstaller/permission/model/AppPermissionGroup.java and res/values/strings.xml,
 * and frameworks/base: core/res/res/values/strings.xml and
 * services/core/java/com/android/server/pm/PackageManagerService.java, at android-security-10.0.0_r75;
 * Apache License 2.0; see doc/AOSP.md. The rest is ATL's.
 */

package android.atl;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Fragment;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.database.sqlite.SQLiteException;
import android.os.Build;
import android.os.Handler;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Slog;
import android.view.WindowManager;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * @hide Android 10's runtime permissions for the groups ATL handles: each package's answers in the
 * registry, the question over an activity, and the host's access (the device slot) behind each group.
 * Other dangerous permissions answer as PackageManager.checkPermission always did.
 */
public final class ATLPermissions {
	private static final String TAG = "ATLPermissions";
	/** ATL's flag beside AOSP's FLAG_PERMISSION_USER_SET and _USER_FIXED in the registry's rows */
	public static final int GRANTED = 1 << 30;
	private static final int USER_SET = PackageManager.FLAG_PERMISSION_USER_SET;
	private static final int USER_FIXED = PackageManager.FLAG_PERMISSION_USER_FIXED;

	// src/slots/device.h's device_access_kind and device_access
	public static final int KIND_LOCATION = 0;
	public static final int KIND_MOTION = 1;
	public static final int KIND_MICROPHONE = 2;
	public static final int KINDS = 3;
	public static final int ACCESS_UNDETERMINED = 0;
	public static final int ACCESS_DENIED = 1;
	public static final int ACCESS_REDUCED = 2;
	public static final int ACCESS_GRANTED = 3;

	/* Copyright (C) 2015 The Android Open Source Project: GrantPermissionsActivity's buttons and the
	 * framework's permgrouprequest_* texts; the alert shows plain text, so the label isn't bold. */
	public static final String DENY = "Deny";
	public static final String DENY_DONT_ASK = "Deny & don\u2019t ask again";

	private static final class Group {
		final String[] permissions;
		final int kind; // the host access the group's grants need
		final String question; // %s: the app's label
		final String allow;

		Group(String[] permissions, int kind, String question, String allow) {
			this.permissions = permissions;
			this.kind = kind;
			this.question = question;
			this.allow = allow;
		}
	}

	private static final Group[] GROUPS = {
	    new Group(new String[] {Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
	              KIND_LOCATION, "Allow %s to access this device's location?", "Allow only while using the app"),
	    new Group(new String[] {Manifest.permission.ACTIVITY_RECOGNITION},
	              KIND_MOTION, "Allow %s to access your physical activity?", "Allow"),
	    new Group(new String[] {Manifest.permission.RECORD_AUDIO},
	              KIND_MICROPHONE, "Allow %s to record audio?", "Allow"),
	};

	private static final int ALLOW = 0;
	private static final int DENIED = 1;
	private static final int DENIED_FIXED = 2;

	private static final AtomicInteger next_id = new AtomicInteger();

	/** A requestPermissions on its way to the result, or a legacy app's review (no result). */
	static final class Request {
		final int id = next_id.incrementAndGet();
		final Activity activity;
		final Fragment fragment;
		final String[] permissions;
		final int code;
		final boolean review;
		final HashSet<Group> asked = new HashSet<>();
		final HashSet<Integer> waited = new HashSet<>(); // host kinds, so a wait that ends undetermined isn't asked again

		Request(Activity activity, Fragment fragment, String[] permissions, int code, boolean review) {
			this.activity = activity;
			this.fragment = fragment;
			this.permissions = permissions;
			this.code = code;
			this.review = review;
		}
	}

	private ATLPermissions() {}

	private static Group group(String permission) {
		for (Group group : GROUPS) {
			for (String name : group.permissions) {
				if (name.equals(permission))
					return group;
			}
		}
		return null;
	}

	public static boolean handles(String permission) {
		return group(permission) != null;
	}

	/** PERMISSION_GRANTED when pkg requests the permission, its answer was "Allow" and the host allows it. */
	public static int check(String permission, PackageParser.Package pkg) {
		if (!pkg.requestedPermissions.contains(permission) || (flag(flags(pkg.packageName), permission) & GRANTED) == 0)
			return PackageManager.PERMISSION_DENIED;
		int access = nativeAccess(group(permission).kind);
		boolean allowed = access == ACCESS_GRANTED || (access == ACCESS_REDUCED && permission.equals(Manifest.permission.ACCESS_COARSE_LOCATION));
		return allowed ? PackageManager.PERMISSION_GRANTED : PackageManager.PERMISSION_DENIED;
	}

	/* Copyright (C) 2006 The Android Open Source Project: PackageManagerService's
	 * shouldShowRequestPermissionRationale */
	public static boolean shouldShowRationale(String permission, String pkgName) {
		if (!handles(permission))
			return false;
		PackageParser.Package pkg = ATLLoadedAppManager.getPackageFromPackageName(pkgName);
		if (pkg == null || check(permission, pkg) == PackageManager.PERMISSION_GRANTED)
			return false;
		int flags = flag(flags(pkgName), permission);
		return (flags & USER_FIXED) == 0 && (flags & USER_SET) != 0;
	}

	private static int flag(Map<String, Integer> flags, String permission) {
		Integer flag = flags.get(permission);
		return flag != null ? flag : 0;
	}

	private static boolean reset_failed; // the marker can't be deleted: once per process, not at every read

	/** The package's stored flags; every read of them comes here, so a pending reset goes first. */
	static Map<String, Integer> flags(String pkg) {
		ATLRegistry registry = ATLRegistry.get();
		synchronized (registry) {
			takeReset();
			return registry.permissionFlags(pkg);
		}
	}

	// Temporary (:=general-todo::DINE-18=:): Dine's launcher button leaves the marker; every package's answers go at the next read
	private static void takeReset() {
		File marker = new File(ATLPaths.prefix_dir, nativeResetMarker());
		if (reset_failed || !marker.exists())
			return;
		try {
			ATLInstaller.resetPermissions();
		} catch (SQLiteException e) {
			Slog.w(TAG, "permissions: reset left for the next read", e);
			return;
		}
		Slog.i(TAG, "permissions: every app's answers reset");
		try {
			Os.unlink(marker.getPath());
		} catch (ErrnoException e) {
			if (e.errno != OsConstants.ENOENT) {
				// the next process resets again
				reset_failed = true;
				Slog.w(TAG, "permissions: can't delete " + marker, e);
			}
		}
	}

	/** Activity.requestPermissions past its own checks: the result comes through atlPermissionsResult. */
	public static void request(Activity activity, String[] permissions, int code, Fragment fragment) {
		PackageParser.Package pkg = ATLLoadedAppManager.getPackageFromPackageName(activity.getPackageName());
		if (pkg != null && pkg.applicationInfo.targetSdkVersion < Build.VERSION_CODES.M) {
			// AOSP 10's GrantPermissionsActivity cancels a request of an app built before runtime permissions
			post(activity, () -> activity.atlPermissionsResult(fragment, code, new String[0], new int[0]));
			return;
		}
		Request request = new Request(activity, fragment, permissions, code, false);
		post(activity, () -> step(request));
	}

	/**
	 * After each resume of an app built before runtime permissions: its review, Android 10's
	 * question per handled group the app declares and nobody answered, and the host's request for
	 * a granted group the host hasn't answered (the app can't ask again), unless one runs on a
	 * live activity of the app's.
	 */
	public static void review(Activity activity) {
		PackageParser.Package pkg = ATLLoadedAppManager.getPackageFromPackageName(activity.getPackageName());
		if (pkg == null || pkg.applicationInfo.targetSdkVersion >= Build.VERSION_CODES.M)
			return;
		ATLLoadedApp app = activity.atl_process_app();
		Request running = app.permission_review;
		if (running != null && !gone(running.activity))
			return;
		ArrayList<String> handled = new ArrayList<>();
		for (String permission : pkg.requestedPermissions) {
			if (handles(permission))
				handled.add(permission);
		}
		Map<String, Integer> flags = flags(pkg.packageName);
		boolean pending = false;
		for (Group group : groups(handled, pkg)) {
			pending |= !any(group, pkg, flags, GRANTED | USER_SET | USER_FIXED) ||
			           (any(group, pkg, flags, GRANTED) && nativeAccess(group.kind) == ACCESS_UNDETERMINED);
		}
		if (!pending)
			return;
		Request request = new Request(activity, null, handled.toArray(new String[0]), 0, true);
		app.permission_review = request;
		step(request);
	}

	private static boolean gone(Activity activity) {
		return activity.isFinishing() || activity.isDestroyed();
	}

	private static void post(Activity activity, Runnable runnable) {
		new Handler(activity.getMainLooper()).post(runnable);
	}

	// the handled groups of permissions that pkg requests, in the order of their first mention
	private static List<Group> groups(Iterable<String> permissions, PackageParser.Package pkg) {
		ArrayList<Group> groups = new ArrayList<>();
		for (String permission : permissions) {
			Group group = group(permission);
			if (group != null && pkg.requestedPermissions.contains(permission) && !groups.contains(group))
				groups.add(group);
		}
		return groups;
	}

	private static boolean any(Group group, PackageParser.Package pkg, Map<String, Integer> flags, int mask) {
		for (String permission : group.permissions) {
			if (pkg.requestedPermissions.contains(permission) && (flag(flags, permission) & mask) != 0)
				return true;
		}
		return false;
	}

	/* Copyright (C) 2015 The Android Open Source Project: GrantPermissionsActivity's affected
	 * permissions: those of the group asked for, and what they were split into, that pkg requests */
	private static List<String> affected(Group group, Request request, PackageParser.Package pkg) {
		ArrayList<String> affected = new ArrayList<>();
		for (String permission : request.permissions) {
			if (group(permission) != group || !pkg.requestedPermissions.contains(permission))
				continue;
			if (!affected.contains(permission))
				affected.add(permission);
			for (PackageParser.SplitPermissionInfo split : PackageParser.SPLIT_PERMISSIONS) {
				if (!split.rootPerm.equals(permission) || pkg.applicationInfo.targetSdkVersion >= split.targetSdk)
					continue;
				for (String implied : split.newPerms) {
					if (group(implied) == group && pkg.requestedPermissions.contains(implied) && !affected.contains(implied))
						affected.add(implied);
				}
			}
		}
		return affected;
	}

	/* Copyright (C) 2015 The Android Open Source Project: GrantPermissionsActivity's walk over the
	 * requested groups (a fixed group skipped, a group with a grant granted without a question),
	 * then ATL's wait for the host's access to each granted group */
	private static void step(Request request) {
		Activity activity = request.activity;
		ATLLoadedApp app = activity.atl_process_app();
		if (gone(activity)) {
			app.permissionsChanged();
			drop(request);
			return;
		}
		PackageParser.Package pkg = ATLLoadedAppManager.getPackageFromPackageName(activity.getPackageName());
		List<Group> groups = pkg != null ? groups(java.util.Arrays.asList(request.permissions), pkg) : new ArrayList<>();
		Map<String, Integer> flags = pkg != null ? flags(pkg.packageName) : new HashMap<>();
		for (Group group : groups) {
			if (!request.asked.add(group))
				continue;
			List<String> affected = affected(group, request, pkg);
			boolean all_granted = true;
			for (String permission : affected)
				all_granted &= (flag(flags, permission) & GRANTED) != 0;
			if (all_granted || any(group, pkg, flags, USER_FIXED))
				continue;
			if (any(group, pkg, flags, GRANTED)) {
				store(pkg.packageName, affected, flags, ALLOW);
				continue;
			}
			if (request.review && any(group, pkg, flags, USER_SET))
				continue;
			ask(request, group, pkg, affected, flags);
			return;
		}
		for (Group group : groups) {
			if (request.waited.contains(group.kind) || !any(group, pkg, flags, GRANTED) || nativeAccess(group.kind) != ACCESS_UNDETERMINED)
				continue;
			request.waited.add(group.kind);
			if (app.native_app == 0)
				continue;
			app.permission_requests.put(request.id, request);
			nativeAccessWait(app.native_app, group.kind, request.id);
			return;
		}
		app.permissionsChanged();
		if (request.review) {
			drop(request);
			return;
		}
		int[] results = new int[request.permissions.length];
		for (int i = 0; i < results.length; i++)
			results[i] = activity.checkSelfPermission(request.permissions[i]);
		activity.atlPermissionsResult(request.fragment, request.code, request.permissions, results);
	}

	private static void drop(Request request) {
		ATLLoadedApp app = request.activity.atl_process_app();
		if (app.permission_review == request)
			app.permission_review = null;
	}

	/* Copyright (C) 2015 The Android Open Source Project: AppPermissionGroup's grant and revoke
	 * flags; flags gets the stored values too */
	private static void store(String pkg, List<String> affected, Map<String, Integer> flags, int answer) {
		HashMap<String, Integer> stored = new HashMap<>();
		for (String permission : affected) {
			int flag = flag(flags, permission) & ~(GRANTED | USER_SET | USER_FIXED);
			flag |= answer == ALLOW ? GRANTED : answer == DENIED ? USER_SET : USER_FIXED;
			stored.put(permission, flag);
		}
		ATLRegistry registry = ATLRegistry.get();
		try {
			synchronized (registry) {
				takeReset(); // a reset while the question was up: the answer comes after it
				ATLInstaller.setPermissionFlags(pkg, stored);
			}
			flags.putAll(stored);
		} catch (SQLiteException e) {
			Slog.w(TAG, "permissions: answer for " + pkg + " not stored", e);
		}
	}

	private static void ask(Request request, Group group, PackageParser.Package pkg, List<String> affected, Map<String, Integer> flags) {
		Activity activity = request.activity;
		boolean[] answered = {false};
		DialogInterface.OnClickListener listener = (dialog, which) -> {
			if (answered[0])
				return;
			answered[0] = true;
			int answer = which == DialogInterface.BUTTON_POSITIVE ? ALLOW : which == DialogInterface.BUTTON_NEGATIVE ? DENIED : DENIED_FIXED;
			store(pkg.packageName, affected, flags, answer);
			post(activity, () -> step(request));
		};
		String title = String.format(group.question, pkg.applicationInfo.loadLabel(activity.getPackageManager()));
		String neutral = any(group, pkg, flags, USER_SET) ? DENY_DONT_ASK : null;
		AlertDialog.Builder builder = new AlertDialog.Builder(activity)
		                                  .setTitle(title)
		                                  .setPositiveButton(group.allow, listener)
		                                  .setNegativeButton(DENY, listener)
		                                  .setCancelable(false); // AOSP's question doesn't let the user back out
		if (neutral != null)
			builder.setNeutralButton(neutral, listener);
		AlertDialog dialog = builder.create();
		try {
			dialog.show();
		} catch (WindowManager.BadTokenException e) {
			post(activity, () -> step(request)); // the group stays unanswered
			return;
		}
		String scripted = ATLTestHooks.permissionShown(pkg.packageName, title, group.allow, DENY, neutral);
		if (scripted != null) {
			int which = scripted.equals(group.allow) ? DialogInterface.BUTTON_POSITIVE : scripted.equals(neutral) ? DialogInterface.BUTTON_NEUTRAL : DialogInterface.BUTTON_NEGATIVE;
			post(activity, () -> dialog.getButton(which).performClick());
		}
	}

	/** From the glue, on the app's main thread: the host answered the request's wait. */
	static void accessDone(int id) {
		ATLLoadedApp app = ATLLoadedApp.ofCurrentThread();
		Request request = app != null ? app.permission_requests.remove(id) : null;
		if (request != null)
			step(request);
	}

	/** The host's access for kind now: ACCESS_*. */
	public static int hostAccess(int kind) {
		return nativeAccess(kind);
	}

	private static native int nativeAccess(int kind);
	/** The host's request for kind; accessDone(id) on app's main thread once it ends, unless the app ends first. */
	private static native void nativeAccessWait(long app, int kind, int id);
	// Temporary (:=general-todo::DINE-18=:): the reset marker's file name in the prefix
	private static native String nativeResetMarker();
}

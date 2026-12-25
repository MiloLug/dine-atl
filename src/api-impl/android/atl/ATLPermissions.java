/* Portions Copyright (C) 2015 The Android Open Source Project, from
 * packages/apps/PackageInstaller/src/com/android/packageinstaller/permission/ui/GrantPermissionsActivity.java,
 * permission/model/AppPermissionGroup.java and res/values/strings.xml at android-security-10.0.0_r75, Apache
 * License 2.0; see licensing/AOSP.md. */
package android.atl;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Fragment;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.database.SQLException;
import android.os.Build;
import android.os.Handler;
import android.util.Log;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The runtime permissions with a host access behind them. A permission is granted while the person's
 * stored answer and the host's current one both allow it.
 */
public final class ATLPermissions {
	private static final String TAG = "ATLPermissions";

	// enum device_access_kind of src/slots/device.h
	public static final int KIND_LOCATION = 0;
	public static final int KIND_MOTION = 1;
	public static final int KIND_MICROPHONE = 2;
	public static final int KINDS = 3;

	// enum device_access
	public static final int ACCESS_UNDETERMINED = 0;
	public static final int ACCESS_DENIED = 1;
	public static final int ACCESS_REDUCED = 2;
	public static final int ACCESS_GRANTED = 3;

	/** Stored beside PackageManager.FLAG_PERMISSION_USER_SET and _USER_FIXED. */
	public static final int GRANTED = 1 << 30;
	private static final int USER_SET = PackageManager.FLAG_PERMISSION_USER_SET;
	private static final int USER_FIXED = PackageManager.FLAG_PERMISSION_USER_FIXED;

	public static final String DENY = "Deny";
	public static final String DENY_DONT_ASK = "Deny & don\u2019t ask again";

	private static final String FINE = "android.permission.ACCESS_FINE_LOCATION";
	private static final String COARSE = "android.permission.ACCESS_COARSE_LOCATION";

	private enum Group {
		LOCATION(KIND_LOCATION, "Allow %s to access this device's location?", "Allow only while using the app", FINE, COARSE),
		MOTION(KIND_MOTION, "Allow %s to access your physical activity?", "Allow", "android.permission.ACTIVITY_RECOGNITION"),
		MICROPHONE(KIND_MICROPHONE, "Allow %s to record audio?", "Allow", "android.permission.RECORD_AUDIO");

		final int kind;
		final String question;
		final String allow;
		final String[] permissions;

		Group(int kind, String question, String allow, String... permissions) {
			this.kind = kind;
			this.question = question;
			this.allow = allow;
			this.permissions = permissions;
		}

		static Group of(String permission) {
			for (Group group : values())
				for (String member : group.permissions)
					if (member.equals(permission))
						return group;
			return null;
		}

		/** What the stored flags of its permissions have together. */
		int flags(Map<String, Integer> stored) {
			int flags = 0;
			for (String permission : permissions)
				flags |= stored.getOrDefault(permission, 0);
			return flags;
		}
	}

	private static final AtomicInteger waits = new AtomicInteger();
	private static boolean reset_done; // with a marker that can't be deleted

	private ATLPermissions() {}

	private static native int nativeAccess(int kind);
	/** accessDone(id) follows on app's main thread, unless the app ends first. */
	private static native void nativeAccessWait(long app, int kind, int id);
	private static native String nativeResetMarker();

	public static boolean handles(String permission) {
		return Group.of(permission) != null;
	}

	public static int hostAccess(int kind) {
		return nativeAccess(kind);
	}

	/** Temporary (:=general-todo::DINE-18=:): the marker of Dine's launcher forgets every answer. */
	static synchronized void takeReset() {
		File marker = new File(ATLPaths.prefix_dir, nativeResetMarker());
		if (reset_done || !marker.exists())
			return;
		try {
			ATLInstaller.resetPermissions();
		} catch (SQLException e) {
			Log.e(TAG, "can't reset the permissions", e);
			return;
		}
		reset_done = !marker.delete() && marker.exists();
	}

	private static Map<String, Integer> stored(String packageName) {
		takeReset();
		return ATLRegistry.get().permissionFlags(packageName);
	}

	public static int check(String permission, PackageParser.Package pkg) {
		if (!pkg.requestedPermissions.contains(permission) || (stored(pkg.packageName).getOrDefault(permission, 0) & GRANTED) == 0)
			return PackageManager.PERMISSION_DENIED;
		int access = hostAccess(Group.of(permission).kind);
		return access == ACCESS_GRANTED || (access == ACCESS_REDUCED && permission.equals(COARSE)) ? PackageManager.PERMISSION_GRANTED
		                                                                                           : PackageManager.PERMISSION_DENIED;
	}

	public static boolean shouldShowRationale(String permission, String packageName) {
		return handles(permission) && (stored(packageName).getOrDefault(permission, 0) & (USER_SET | USER_FIXED | GRANTED)) == USER_SET;
	}

	/** The answer reaches activity.atlPermissionsResult after this call; fragment may be null. */
	public static void request(Activity activity, String[] permissions, int requestCode, Fragment fragment) {
		Request request = new Request(activity, fragment, requestCode, permissions.clone(), false);
		new Handler(activity.getMainLooper()).post(request::next);
	}

	/** After each resume; asks only an app of a target that can't ask itself. */
	public static void review(Activity activity) {
		ATLLoadedApp app = activity.atl_process_app();
		Request running = app.permission_review;
		if (!isLegacy(activity) || (running != null && !running.isOver()))
			return;
		Request review = new Request(activity, null, 0, null, true);
		if (review.asks()) {
			app.permission_review = review;
			review.next(); // at once: a splash may finish in its next message
		}
	}

	// called by C on the app's main thread
	static void accessDone(int id) {
		Request request = ATLLoadedApp.ofCurrentThreadOrThrow().permission_requests.remove(id);
		if (request != null)
			request.next();
	}

	private static PackageParser.Package packageOf(Activity activity) {
		return ATLLoadedAppManager.getPackageFromPackageName(activity.getPackageName());
	}

	private static boolean isLegacy(Activity activity) {
		return packageOf(activity).applicationInfo.targetSdkVersion < Build.VERSION_CODES.M;
	}

	/* Copyright (C) 2015 The Android Open Source Project: GrantPermissionsActivity.computeAffectedPermissions, for
	 * the only split that these groups have. */
	private static Set<String> affected(String permission, PackageParser.Package pkg) {
		Set<String> affected = new LinkedHashSet<>();
		if (!pkg.requestedPermissions.contains(permission))
			return affected;
		affected.add(permission);
		if (permission.equals(FINE))
			affected.add(COARSE);
		if (pkg.applicationInfo.targetSdkVersion <= Build.VERSION_CODES.N_MR1)
			for (String member : Group.of(permission).permissions)
				affected.add(member);
		affected.retainAll(pkg.requestedPermissions);
		return affected;
	}

	/** One requestPermissions or review, on the app's main thread. */
	static final class Request {
		private final ATLLoadedApp app;
		private final Activity activity;
		private final Fragment fragment;
		private final int requestCode;
		private final String[] permissions;
		private final boolean review;
		// what the answer for each group sets
		private final Map<Group, Set<String>> questions = new LinkedHashMap<>();
		private final List<Group> hostWaits = new ArrayList<>();
		private boolean over;

		private Request(Activity activity, Fragment fragment, int requestCode, String[] permissions, boolean review) {
			this.app = activity.atl_process_app();
			this.activity = activity;
			this.fragment = fragment;
			this.requestCode = requestCode;
			this.review = review;
			PackageParser.Package pkg = packageOf(activity);
			if (!review && isLegacy(activity))
				permissions = new String[0]; // AOSP's cancellation
			this.permissions = permissions;
			Iterable<String> asked = review ? pkg.requestedPermissions : Arrays.asList(permissions);
			for (String permission : asked) {
				Group group = Group.of(permission);
				if (group == null)
					continue;
				Set<String> affected = affected(permission, pkg);
				if (!affected.isEmpty())
					questions.computeIfAbsent(group, key -> new LinkedHashSet<>()).addAll(affected);
			}
			hostWaits.addAll(questions.keySet());
			if (review) {
				Map<String, Integer> stored = stored(pkg.packageName);
				questions.keySet().removeIf(group -> group.flags(stored) != 0);
			}
		}

		// for a review: whether there is anything to do
		private boolean asks() {
			if (!questions.isEmpty())
				return true;
			Map<String, Integer> stored = stored(activity.getPackageName());
			for (Group group : hostWaits)
				if (awaitsHost(group, stored))
					return true;
			return false;
		}

		private static boolean awaitsHost(Group group, Map<String, Integer> stored) {
			return (group.flags(stored) & GRANTED) != 0 && hostAccess(group.kind) == ACCESS_UNDETERMINED;
		}

		private boolean isOver() {
			return over || activity.isFinishing() || activity.isDestroyed();
		}

		private void next() {
			if (isOver()) { // the host may have answered meanwhile
				end();
				app.permissionsChanged();
				return;
			}
			String name = activity.getPackageName();
			Map<String, Integer> stored = stored(name);
			while (!questions.isEmpty()) {
				Group group = questions.keySet().iterator().next();
				Set<String> affected = questions.remove(group);
				int flags = group.flags(stored);
				if ((flags & USER_FIXED) != 0)
					continue;
				if ((flags & GRANTED) == 0) {
					ask(group, affected, (flags & USER_SET) != 0);
					return;
				}
				for (String permission : affected) {
					if ((stored.getOrDefault(permission, 0) & GRANTED) == 0) {
						store(affected, GRANTED);
						break;
					}
				}
			}
			while (!hostWaits.isEmpty()) {
				Group group = hostWaits.remove(0);
				if (!awaitsHost(group, stored))
					continue;
				int id = waits.incrementAndGet();
				app.permission_requests.put(id, this);
				nativeAccessWait(ATLLoadedAppManager.nativeApp(app), group.kind, id);
				return;
			}
			end();
			app.permissionsChanged();
			if (!review)
				activity.atlPermissionsResult(fragment, requestCode, permissions, results());
		}

		private void end() {
			over = true;
			if (app.permission_review == this)
				app.permission_review = null;
		}

		private int[] results() {
			int[] results = new int[permissions.length];
			for (int i = 0; i < permissions.length; i++)
				results[i] = permissions[i] != null ? activity.getPackageManager().checkPermission(permissions[i], activity.getPackageName())
				                                    : PackageManager.PERMISSION_DENIED;
			return results;
		}

		private void store(Set<String> affected, int flags) {
			Map<String, Integer> answers = new HashMap<>();
			for (String permission : affected)
				answers.put(permission, flags);
			ATLInstaller.setPermissionFlags(activity.getPackageName(), answers);
		}

		private void ask(Group group, Set<String> affected, boolean again) {
			String title = String.format(group.question, activity.getApplicationInfo().loadLabel(activity.getPackageManager()));
			AtomicBoolean answered = new AtomicBoolean();
			DialogInterface.OnClickListener listener = (dialog, which) -> {
				if (answered.getAndSet(true)) // a second click, before the dialog went
					return;
				store(affected, which == DialogInterface.BUTTON_POSITIVE ? GRANTED : which == DialogInterface.BUTTON_NEUTRAL ? USER_FIXED : USER_SET);
				app.permissionsChanged();
				next();
			};
			AlertDialog.Builder builder = new AlertDialog.Builder(activity).setTitle(title).setCancelable(false);
			builder.setPositiveButton(group.allow, listener).setNegativeButton(DENY, listener);
			if (again)
				builder.setNeutralButton(DENY_DONT_ASK, listener);
			AlertDialog dialog = builder.show();
			String answer = ATLTestHooks.permissionShown(activity.getPackageName(), title, group.allow, DENY, again ? DENY_DONT_ASK : null);
			if (answer == null)
				return;
			int button = answer.equals(group.allow) ? DialogInterface.BUTTON_POSITIVE
			                                        : answer.equals(DENY) ? DialogInterface.BUTTON_NEGATIVE : DialogInterface.BUTTON_NEUTRAL;
			new Handler(activity.getMainLooper()).post(() -> {
				dialog.dismiss();
				listener.onClick(dialog, button);
			});
		}
	}
}

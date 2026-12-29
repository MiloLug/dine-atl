/* SPDX-License-Identifier: MIT */
package android.atl;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.WindowManager;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The system's part of an app's installs and uninstalls: the questions, on the app's main thread,
 * the results and the broadcasts. ATLInstaller does the work.
 */
public final class ATLInstallerUi {
	private static final String TAG = "ATLInstallerUi";
	private static final Set<Request> requests = new HashSet<>(); // guarded by itself: not answered yet

	// one start of an activity of the system's installer
	private static final class Request {
		final ATLLoadedApp app;
		final Handler main;
		final int code;
		final boolean return_result;
		Activity caller; // null: nobody asked for a result; guarded by requests

		Request(ATLLoadedApp app, Intent intent, Activity caller, int code) {
			this.app = app;
			this.main = new Handler(app.main_looper);
			this.code = code;
			this.return_result = intent.getBooleanExtra(Intent.EXTRA_RETURN_RESULT, false);
			this.caller = caller;
			synchronized (requests) {
				if (!app.hasEnded()) // else appEnded may have been here
					requests.add(this);
			}
		}

		/* AOSP's activities finish without a result unless the intent has EXTRA_RETURN_RESULT.
		 * legacy_status: PackageManager.INSTALL_* for an install, else null. */
		void finish(int result, Integer legacy_status) {
			Activity to;
			synchronized (requests) {
				if (!requests.remove(this))
					return;
				to = caller;
			}
			if (to == null || to.isDestroyed())
				return;
			if (!return_result || result == Activity.RESULT_CANCELED) {
				to.dispatchActivityResult(code, Activity.RESULT_CANCELED, null);
				return;
			}
			Intent data = new Intent();
			if (legacy_status != null)
				data.putExtra(Intent.EXTRA_INSTALL_RESULT, (int)legacy_status);
			to.dispatchActivityResult(code, result, data);
		}
	}

	private ATLInstallerUi() {}

	/** False: intent isn't for the system's installer. caller: whose result it is, or null. */
	public static boolean startActivity(Context context, Intent intent, Activity caller, int requestCode) {
		String action = intent.getAction();
		if (action == null || intent.getComponent() != null)
			return false;
		Uri uri = intent.getData();
		ATLLoadedApp app = context.atl_process_app();
		switch (action) {
			case Intent.ACTION_INSTALL_PACKAGE: {
				Request request = new Request(app, intent, caller, requestCode);
				new Thread(() -> stage(request, context, uri), "install").start();
				return true;
			}
			case Intent.ACTION_UNINSTALL_PACKAGE:
			case Intent.ACTION_DELETE: {
				if (uri == null || !"package".equals(uri.getScheme()))
					return false;
				IntentSender callback = intent.getParcelableExtra(PackageInstaller.EXTRA_CALLBACK);
				Request request = new Request(app, intent, caller, requestCode);
				request.main.post(() -> askUninstall(request, uri.getSchemeSpecificPart(), callback));
				return true;
			}
			case PackageInstaller.ACTION_CONFIRM_INSTALL: {
				int id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
				Request request = new Request(app, intent, caller, requestCode);
				request.main.post(() -> askSession(request, id));
				return true;
			}
			default:
				return false;
		}
	}

	static void appEnded(ATLLoadedApp app) {
		synchronized (requests) {
			requests.removeIf(request -> request.app == app);
		}
	}

	/** The old instance's results go to now, the one that replaces it. */
	static void recreated(Activity old, Activity now) {
		synchronized (requests) {
			for (Request request : requests) {
				if (request.caller == old)
					request.caller = now;
			}
		}
	}

	// answer hears once whether it was yes; a cancel is a no
	private static void ask(Request request, CharSequence title, CharSequence message, String yes, String no, Consumer<Boolean> answer) {
		boolean[] answered = new boolean[1];
		Consumer<Boolean> once = accepted -> {
			if (answered[0])
				return;
			answered[0] = true;
			answer.accept(accepted);
		};
		AlertDialog dialog = new AlertDialog.Builder(request.app.getApplication())
		    .setTitle(title)
		    .setMessage(message)
		    .setPositiveButton(yes, (pressed, which) -> once.accept(true))
		    .setNegativeButton(no, (pressed, which) -> once.accept(false))
		    .setOnCancelListener(canceled -> once.accept(false))
		    .create();
		dialog.getWindow().setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY); // no activity's
		dialog.show();
	}

	private static void stage(Request request, Context context, Uri uri) {
		ATLInstaller.Staged staged = null;
		if (uri != null) {
			try {
				File dir = ATLInstaller.newStagingDir();
				String name = ATLInstaller.storedName(0);
				try (InputStream in = context.getContentResolver().openInputStream(uri)) {
					if (in == null)
						throw new FileNotFoundException(uri.toString());
					ATLInstaller.copy(in, new File(dir, name));
				} catch (IOException | RuntimeException e) {
					ATLInstaller.deleteDir(dir);
					throw e;
				}
				staged = ATLInstaller.stageDir(dir, new String[] {name});
			} catch (IOException | RuntimeException e) { // the provider's too
				Log.e(TAG, "can't read the package at " + uri, e);
			}
		}
		ATLInstaller.Staged read = staged;
		request.main.post(() -> {
			if (read == null)
				request.finish(Activity.RESULT_FIRST_USER, PackageManager.INSTALL_FAILED_INVALID_APK);
			else
				askInstall(request, read, (accepted, fake_signature) -> {
					if (accepted)
						return ATLInstaller.commit(read, true, fake_signature, request.app.pkg.packageName);
					ATLInstaller.abandon(read);
					return null;
				});
		});
	}

	private static void askSession(Request request, int id) {
		PackageInstaller.Session session = PackageInstaller.session(id);
		if (session == null || session.staged() == null) {
			Log.w(TAG, "no committed session " + id);
			request.finish(Activity.RESULT_CANCELED, null);
			return;
		}
		askInstall(request, session.staged(), (accepted, fake_signature) -> {
			// answered in another question for it, or abandoned, meanwhile
			return PackageInstaller.session(id) == session ? session.confirmed(accepted, fake_signature) : null;
		});
	}

	private interface Answer {
		/** Installs, or drops the package; null for not installed without a failure. */
		ATLInstaller.Result apply(boolean accepted, boolean allow_fake_signature);
	}

	private static void askInstall(Request request, ATLInstaller.Staged staged, Answer answer) {
		PackageParser.Package pkg = staged.pkg;
		CharSequence label = label(pkg);
		boolean update = ATLRegistry.get().pkg(pkg.packageName) != null;
		String question = update ? "Do you want to install an update to this existing application? Your existing data will not be lost."
		                         : "Do you want to install this application?";
		ask(request, label, question, "Install", "Cancel", accepted -> {
			if (!accepted || staged.fakeSignature() == null) {
				installed(request, answer.apply(accepted, false));
				return;
			}
			ask(request, label, "This application wants other apps to take it for an app with another developer's signature. Allow it?", "Allow", "Deny",
			    allowed -> installed(request, answer.apply(true, allowed)));
		});
	}

	// not through PackageManager: that loads the installed package of the name, whose resources may differ
	private static CharSequence label(PackageParser.Package pkg) {
		ApplicationInfo info = pkg.applicationInfo;
		if (info.nonLocalizedLabel != null)
			return info.nonLocalizedLabel;
		if (info.labelRes == 0 || info.sourceDir == null)
			return pkg.packageName;
		AssetManager assets = new AssetManager(ATLLoadedApp.classPath(info), null);
		try {
			return new Resources(assets, null, Context.sys_config).getText(info.labelRes).toString().trim();
		} catch (Resources.NotFoundException e) {
			return pkg.packageName;
		} finally {
			assets.close();
		}
	}

	private static void installed(Request request, ATLInstaller.Result result) {
		if (result == null) {
			request.finish(Activity.RESULT_CANCELED, null);
			return;
		}
		boolean success = result.status == PackageInstaller.STATUS_SUCCESS;
		request.finish(success ? Activity.RESULT_OK : Activity.RESULT_FIRST_USER, result.legacyStatus);
		if (!success)
			return;
		if (result.replaced)
			broadcast(Intent.ACTION_PACKAGE_REMOVED, result, intent -> intent.putExtra(Intent.EXTRA_DATA_REMOVED, false).putExtra(Intent.EXTRA_REPLACING, true));
		broadcast(Intent.ACTION_PACKAGE_ADDED, result, intent -> {
			if (result.replaced)
				intent.putExtra(Intent.EXTRA_REPLACING, true);
		});
		if (result.replaced)
			broadcast(Intent.ACTION_PACKAGE_REPLACED, result, intent -> intent.putExtra(Intent.EXTRA_REPLACING, true));
		endOld(result.packageName);
	}

	// callback: PackageInstaller.uninstall's receiver, or null
	private static void askUninstall(Request request, String name, IntentSender callback) {
		PackageParser.Package pkg = ATLRegistry.get().pkg(name);
		if (pkg == null) {
			Log.w(TAG, "no package " + name + " to uninstall");
			request.finish(Activity.RESULT_FIRST_USER, null);
			if (callback != null)
				PackageInstaller.sendNotInstalled(callback, name);
			return;
		}
		ask(request, label(pkg), "Do you want to uninstall this app?", "Uninstall", "Cancel", accepted -> {
			if (!accepted) {
				request.finish(Activity.RESULT_CANCELED, null);
				if (callback != null)
					PackageInstaller.sendUninstallStatus(callback, name, null);
				return;
			}
			ATLInstaller.Result result = ATLInstaller.uninstall(name);
			boolean success = result.status == PackageInstaller.STATUS_SUCCESS;
			request.finish(success ? Activity.RESULT_OK : Activity.RESULT_FIRST_USER, null);
			if (callback != null)
				PackageInstaller.sendUninstallStatus(callback, name, result);
			if (!success)
				return;
			broadcast(Intent.ACTION_PACKAGE_REMOVED, result, intent -> intent.putExtra(Intent.EXTRA_DATA_REMOVED, true));
			endOld(name);
		});
	}

	// to every running app, on its main thread: at once on this one, before what its receivers of the results posted
	private static void broadcast(String action, ATLInstaller.Result result, Consumer<Intent> extras) {
		for (ATLLoadedApp app : ATLLoadedAppManager.loaded()) {
			Looper looper = app.main_looper;
			if (looper == null)
				continue;
			Intent intent = new Intent(action, Uri.fromParts("package", result.packageName, null)).putExtra(Intent.EXTRA_UID, result.uid);
			extras.accept(intent);
			Application application = app.getApplication();
			if (looper == Looper.myLooper())
				app.receiveBroadcast(application, intent, null);
			else
				new Handler(looper).post(() -> app.receiveBroadcast(application, intent, null));
		}
	}

	// the app of the replaced or removed package, if it runs, once it has heard of it; not one that has started since from what is installed
	private static void endOld(String name) {
		ATLLoadedApp app = ATLLoadedAppManager.peekAppFromPackageName(name);
		if (app == null)
			return;
		PackageParser.Package installed = ATLRegistry.get().pkg(name);
		if (installed != null && installed.mPath.equals(app.pkg.mPath))
			return;
		Looper looper = app.main_looper;
		if (looper != null)
			new Handler(looper).post(app::end);
	}
}

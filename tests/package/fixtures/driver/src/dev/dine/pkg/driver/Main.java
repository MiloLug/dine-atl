// SPDX-License-Identifier: MIT
package dev.dine.pkg.driver;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.IntentSender;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Installs the way apps do, for package.py's scenarios: DINE_TEST_SCENARIO is <kind>:<argument>, a
 * fixture APK name or a package. Prints "scenario: ..." lines for the harness.
 */
public class Main extends Activity {
	private static final String STATUS = "dev.dine.pkg.driver.STATUS";
	private String kind;
	private String argument;

	private static void log(String line) {
		System.out.println("scenario: " + line);
		System.out.flush();
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		String scenario = System.getenv("DINE_TEST_SCENARIO");
		kind = scenario.substring(0, scenario.indexOf(':'));
		argument = scenario.substring(scenario.indexOf(':') + 1);
		listenForPackages();
		try {
			switch (kind) {
				case "session":
				case "session-app-context":
				case "self-update":
					session(fixture(argument), "base.apk");
					break;
				case "session-named":
					session(fixture(argument), "my:app.apk");
					break;
				case "session-forged": {
					int comma = argument.indexOf(',');
					File signed = fixture(argument.substring(comma + 1));
					session(Forged.apk(argument.substring(0, comma), signed, new File(getCacheDir(), "forged.apk")), "base.apk");
					break;
				}
				case "intent-install":
					install(Uri.fromFile(fixture(argument)));
					break;
				case "intent-install-content":
					install(Uri.parse("content://" + Apks.AUTHORITY + "/" + argument));
					break;
				case "intent-uninstall":
				case "self-uninstall":
					uninstall(Intent.ACTION_UNINSTALL_PACKAGE, argument);
					break;
				case "status-uninstall":
					listenForStatus();
					getPackageManager().getPackageInstaller().uninstall(argument, statusSender(1));
					break;
				case "intent-delete":
					uninstall(Intent.ACTION_DELETE, argument);
					break;
				default:
					log("unknown scenario " + scenario);
					finish();
			}
		} catch (Exception e) {
			log("failed " + e);
			finish();
		}
	}

	static File fixture(String name) {
		return new File(System.getenv("DINE_TEST_FIXTURES"), name + ".apk");
	}

	private void install(Uri apk) {
		startActivityForResult(new Intent(Intent.ACTION_INSTALL_PACKAGE, apk).putExtra(Intent.EXTRA_RETURN_RESULT, true), 1);
	}

	private void uninstall(String action, String name) {
		startActivityForResult(new Intent(action, Uri.parse("package:" + name)).putExtra(Intent.EXTRA_RETURN_RESULT, true), 2);
	}

	private void logInstaller(String name) {
		log("installer " + getPackageManager().getInstallerPackageName(name));
	}

	private void logSigner(String name) {
		try {
			Signature[] signers = getPackageManager().getPackageInfo(name, PackageManager.GET_SIGNATURES).signatures;
			log("signers " + (signers == null ? 0 : signers.length));
		} catch (PackageManager.NameNotFoundException e) {
			log("failed " + e);
		}
	}

	private void listenForPackages() {
		IntentFilter scoped = new IntentFilter();
		scoped.addAction(Intent.ACTION_PACKAGE_ADDED);
		scoped.addAction(Intent.ACTION_PACKAGE_REMOVED);
		scoped.addAction(Intent.ACTION_PACKAGE_REPLACED);
		scoped.addDataScheme("package");
		registerReceiver(new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				String what = intent.getAction().substring(intent.getAction().lastIndexOf('_') + 1).toLowerCase();
				log(what + " " + intent.getData().getSchemeSpecificPart() + " replacing=" + intent.getBooleanExtra(Intent.EXTRA_REPLACING, false));
			}
		}, scoped);
		// without the package scheme: Android doesn't deliver these broadcasts to it
		registerReceiver(new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				log("unscoped " + intent.getAction());
			}
		}, new IntentFilter(Intent.ACTION_PACKAGE_ADDED));
	}

	private void listenForStatus() {
		registerReceiver(new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, 99);
				log("status " + status + " " + intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME));
				if (status == PackageInstaller.STATUS_SUCCESS && !kind.equals("status-uninstall"))
					logInstaller(intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME));
				if (status == PackageInstaller.STATUS_SUCCESS && kind.equals("session-forged"))
					logSigner(intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME));
				if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
					Intent confirm = (Intent)intent.getParcelableExtra(Intent.EXTRA_INTENT);
					Context starter = kind.equals("session-app-context") ? getApplicationContext() : Main.this;
					starter.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
				} else if (!kind.equals("self-update")) {
					finishSoon();
				}
			}
		}, new IntentFilter(STATUS));
	}

	private IntentSender statusSender(int code) {
		return PendingIntent.getBroadcast(this, code, new Intent(STATUS).setPackage(getPackageName()), 0).getIntentSender();
	}

	private void session(File apk, String name) throws Exception {
		listenForStatus();
		PackageInstaller installer = getPackageManager().getPackageInstaller();
		int id = installer.createSession(new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL));
		PackageInstaller.Session session = installer.openSession(id);
		try (InputStream in = new FileInputStream(apk); OutputStream out = session.openWrite(name, 0, apk.length())) {
			byte[] buffer = new byte[64 * 1024];
			for (int n; (n = in.read(buffer)) > 0;)
				out.write(buffer, 0, n);
			session.fsync(out);
		}
		session.commit(statusSender(id));
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		log("result " + resultCode + " " + (data.hasExtra(Intent.EXTRA_INSTALL_RESULT) ? data.getIntExtra(Intent.EXTRA_INSTALL_RESULT, 0) : "none"));
		if (requestCode == 1 && resultCode == RESULT_OK)
			logInstaller(getPackageManager().getPackageArchiveInfo(fixture(argument).getPath(), 0).packageName);
		if (!kind.equals("self-uninstall"))
			finishSoon();
	}

	// after the broadcasts that follow the result
	private void finishSoon() {
		new Handler(Looper.getMainLooper()).post(new Runnable() {
			@Override
			public void run() {
				finish();
			}
		});
	}
}

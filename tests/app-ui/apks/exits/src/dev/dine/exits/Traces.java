// SPDX-License-Identifier: MIT
package dev.dine.exits;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import java.io.File;
import java.io.IOException;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.channels.ServerSocketChannel;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.TimeZone;

/* What a run leaves in the process, and what the package's next run finds of it. */
class Traces {
	private static String own = "none";
	private static Object[] open; // held to the run's end

	private static File slow(Activity activity) {
		return new File(activity.getFilesDir(), "slow");
	}

	/* Everything but the number of the run and the rows is the same in each run. */
	static String found(Activity activity) throws IOException, PackageManager.NameNotFoundException {
		SharedPreferences preferences = activity.getSharedPreferences("runs", 0);
		int run = preferences.getInt("run", 0) + 1;
		preferences.edit().putInt("run", run).commit();
		Thread.UncaughtExceptionHandler handler = Thread.getDefaultUncaughtExceptionHandler();
		String files = " slow " + (slow(activity).exists() ? "there" : "gone") + " lock " + lock(activity) + " port " + port(activity); // before the database, which waits 2.5 s for its lock
		return "run " + run + " rows " + write(activity) + ": static " + own + " locale " + Locale.getDefault() + " zone " +
		    TimeZone.getDefault().getID() + " property " + System.getProperty("exits.trace") + " handler " +
		    (handler == null ? "none" : handler.getClass().getName()) + " metadata " + info(activity).metaData.getString("trace") +
		    " label " + activity.getApplicationInfo().nonLocalizedLabel + files;
	}

	/* The number of this run, once `found` has counted it. */
	static int runs(Activity activity) {
		return activity.getSharedPreferences("runs", 0).getInt("run", 0);
	}

	private static ApplicationInfo info(Activity activity) throws PackageManager.NameNotFoundException {
		return activity.getPackageManager().getApplicationInfo(activity.getPackageName(), PackageManager.GET_META_DATA);
	}

	private static SQLiteDatabase database(Activity activity) {
		SQLiteDatabase database = activity.openOrCreateDatabase("runs", 0, null);
		database.execSQL("CREATE TABLE IF NOT EXISTS runs (at INTEGER)");
		return database;
	}

	private static String write(Activity activity) {
		try (SQLiteDatabase database = database(activity)) {
			database.execSQL("INSERT INTO runs VALUES (1)");
			try (Cursor rows = database.rawQuery("SELECT count(*) FROM runs", null)) {
				rows.moveToFirst();
				return rows.getString(0);
			}
		} catch (SQLiteException e) {
			return e.getClass().getSimpleName();
		}
	}

	private static FileChannel file(Activity activity) throws IOException {
		return FileChannel.open(new File(activity.getFilesDir(), "locked").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
	}

	private static String lock(Activity activity) throws IOException {
		try (FileChannel file = file(activity)) {
			return file.tryLock() != null ? "free" : "taken";
		} catch (OverlappingFileLockException e) {
			return "taken";
		}
	}

	private static ServerSocketChannel bind(int port) throws IOException {
		ServerSocketChannel server = ServerSocketChannel.open();
		try {
			return server.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), port));
		} catch (IOException e) {
			server.close();
			throw e;
		}
	}

	// a free port, kept from here on: rows run beside each other
	private static ServerSocketChannel take(Activity activity) throws IOException {
		ServerSocketChannel server = bind(0);
		activity.getSharedPreferences("runs", 0).edit().putInt("port", server.socket().getLocalPort()).commit();
		return server;
	}

	/* Whether the port that a run before this one took is free again; 0, any port, before the first. */
	private static String port(Activity activity) throws IOException {
		try (ServerSocketChannel server = bind(activity.getSharedPreferences("runs", 0).getInt("port", 0))) {
			return "free";
		} catch (BindException e) {
			return "taken";
		}
	}

	static void leave(Activity activity) throws IOException, PackageManager.NameNotFoundException {
		own = "left";
		Locale.setDefault(Locale.JAPAN);
		TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
		System.setProperty("exits.trace", "left");
		info(activity).metaData.putString("trace", "left");
		activity.getApplicationInfo().nonLocalizedLabel = "left";
		SQLiteDatabase database = database(activity);
		database.beginTransaction();
		database.execSQL("INSERT INTO runs VALUES (2)");
		FileChannel file = file(activity);
		open = new Object[] {database, file, file.lock(), take(activity), ATLTestHooks.slowlyFinalized(slow(activity))};
	}
}

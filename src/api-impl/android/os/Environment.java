/* Portions Copyright (C) 2007 The Android Open Source Project, from core/java/android/os/Environment.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.os;

import android.atl.ATLLoadedApp;
import java.io.File;

/* There is no shared storage (general-todo ATL-103): "external" storage is the data directory of
 * the app on the calling thread, so each app has its own, and a thread with no app gets an
 * IllegalStateException (ATL-106). Loading the class needs no app: the gtk host's APK extraction
 * reaches it before its thread joins one. */
public class Environment {
	public static String DIRECTORY_MUSIC = "Music";
	public static String DIRECTORY_PODCASTS = "Podcasts";
	public static String DIRECTORY_RINGTONES = "Ringtones";
	public static String DIRECTORY_ALARMS = "Alarms";
	public static String DIRECTORY_NOTIFICATIONS = "Notifications";
	public static String DIRECTORY_PICTURES = "Pictures";
	public static String DIRECTORY_MOVIES = "Movies";
	public static String DIRECTORY_DOWNLOADS = "Download";
	public static String DIRECTORY_DCIM = "DCIM";
	public static String DIRECTORY_DOCUMENTS = "Documents";
	public static String DIRECTORY_SCREENSHOTS = "Screenshots";
	public static String DIRECTORY_AUDIOBOOKS = "Audiobooks";

	public static final String MEDIA_UNKNOWN = "unknown";
	public static final String MEDIA_REMOVED = "removed";
	public static final String MEDIA_UNMOUNTED = "unmounted";
	public static final String MEDIA_CHECKING = "checking";
	public static final String MEDIA_NOFS = "nofs";
	public static final String MEDIA_MOUNTED = "mounted";
	public static final String MEDIA_MOUNTED_READ_ONLY = "mounted_ro";
	public static final String MEDIA_SHARED = "shared";
	public static final String MEDIA_BAD_REMOVAL = "bad_removal";
	public static final String MEDIA_UNMOUNTABLE = "unmountable";
	public static final String MEDIA_EJECTING = "ejecting";

	private static final File DIR_ANDROID_ROOT = getDirectory("ANDROID_ROOT", "/system");
	private static final File DIR_DOWNLOAD_CACHE = getDirectory("DOWNLOAD_CACHE", "/cache");

	public Environment() {}

	/* Copyright (C) 2007 The Android Open Source Project */
	private static File getDirectory(String variableName, String defaultPath) {
		String path = System.getenv(variableName);
		return path == null ? new File(defaultPath) : new File(path);
	}

	private static File appDataDir() {
		return new File(ATLLoadedApp.ofCurrentThreadOrThrow().dataDir());
	}

	public static File getRootDirectory() {
		return DIR_ANDROID_ROOT;
	}

	/* The app's data directory, where AOSP's is the system's: StorageManager takes a StatFs of it,
	 * so it must exist. */
	public static File getDataDirectory() {
		return appDataDir();
	}

	public static File getDownloadCacheDirectory() {
		return DIR_DOWNLOAD_CACHE;
	}

	public static File getExternalStorageDirectory() {
		return appDataDir();
	}

	/** @hide android.net.Uri's, for emulated storage */
	public static File getLegacyExternalStorageDirectory() {
		return appDataDir();
	}

	public static File getExternalStoragePublicDirectory(String type) {
		return new File(getExternalStorageDirectory(), type);
	}

	public static String getExternalStorageState() {
		return MEDIA_MOUNTED;
	}

	public static String getExternalStorageState(File path) {
		return MEDIA_MOUNTED;
	}

	/* Mounted for the app's own storage; a thread with no app has none. */
	@Deprecated
	public static String getStorageState(File path) {
		ATLLoadedApp app = ATLLoadedApp.ofCurrentThread();
		if (app == null || path == null)
			return MEDIA_UNKNOWN;
		String root = new File(app.dataDir()).getAbsolutePath();
		String file = path.getAbsolutePath();
		return file.equals(root) || file.startsWith(root + File.separator) ? MEDIA_MOUNTED : MEDIA_UNKNOWN;
	}

	public static boolean isExternalStorageRemovable() {
		return false;
	}

	public static boolean isExternalStorageRemovable(File path) {
		return false;
	}

	public static boolean isExternalStorageEmulated() {
		return false;
	}

	public static boolean isExternalStorageEmulated(File path) {
		return false;
	}

	/* Every app gets storage access (ATL-103). */
	public static boolean isExternalStorageLegacy() {
		return true;
	}

	public static boolean isExternalStorageLegacy(File path) {
		return true;
	}

	public static boolean isExternalStorageManager() {
		return true;
	}

	public static boolean isExternalStorageManager(File path) {
		return true;
	}
}

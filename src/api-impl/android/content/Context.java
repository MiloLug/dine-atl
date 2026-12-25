/* Portions Copyright (C) 2006 The Android Open Source Project, from core/java/android/content/Context.java,
 * core/java/android/app/ContextImpl.java, core/java/android/app/SystemServiceRegistry.java and
 * core/java/android/os/HandlerExecutor.java at android-security-10.0.0_r75, Apache License 2.0; see doc/AOSP.md. */
package android.content;

import android.app.Activity;
import android.app.SharedPreferencesImpl;
import android.app.WallpaperManager;
import android.atl.ATLLoadedApp;
import android.atl.ATLPush;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.content.res.AssetManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteDatabase.CursorFactory;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.BadParcelableException;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.LocaleList;
import android.os.Looper;
import android.os.Message;
import android.os.RemoteException;
import android.os.UserHandle;
import android.security.keystore.AndroidKeyStoreProvider;
import android.util.AttributeSet;
import android.util.Log;
import android.view.Display;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * Holds ContextImpl's bodies for what ContextWrapper doesn't override. The loaded app owns the
 * package, code, resources and data; the process app the main looper, per-app services and receivers.
 */
public abstract class Context {
	private static final String TAG = "Context";

	public static final int MODE_PRIVATE = 0x0000;
	@Deprecated public static final int MODE_WORLD_READABLE = 0x0001;
	@Deprecated public static final int MODE_WORLD_WRITEABLE = 0x0002;
	public static final int MODE_APPEND = 0x8000;
	@Deprecated public static final int MODE_MULTI_PROCESS = 0x0004;
	public static final int MODE_ENABLE_WRITE_AHEAD_LOGGING = 0x0008;
	public static final int MODE_NO_LOCALIZED_COLLATORS = 0x0010;
	public static final int BIND_AUTO_CREATE = 0x0001;
	public static final int BIND_DEBUG_UNBIND = 0x0002;
	public static final int BIND_NOT_FOREGROUND = 0x0004;
	public static final int BIND_ABOVE_CLIENT = 0x0008;
	public static final int BIND_ALLOW_OOM_MANAGEMENT = 0x0010;
	public static final int BIND_WAIVE_PRIORITY = 0x0020;
	public static final int BIND_IMPORTANT = 0x0040;
	public static final int BIND_ADJUST_WITH_ACTIVITY = 0x0080;
	public static final int BIND_NOT_PERCEPTIBLE = 0x00000100;
	public static final int BIND_INCLUDE_CAPABILITIES = 0x000001000;
	public static final int BIND_SCHEDULE_LIKE_TOP_APP = 0x00080000;
	public static final int BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS = 0x00100000;
	public static final int BIND_RESTRICT_ASSOCIATIONS = 0x00200000;
	public static final int BIND_ALLOW_INSTANT = 0x00400000;
	public static final int BIND_IMPORTANT_BACKGROUND = 0x00800000;
	public static final int BIND_ALLOW_WHITELIST_MANAGEMENT = 0x01000000;
	public static final int BIND_FOREGROUND_SERVICE_WHILE_AWAKE = 0x02000000;
	public static final int BIND_FOREGROUND_SERVICE = 0x04000000;
	public static final int BIND_TREAT_LIKE_ACTIVITY = 0x08000000;
	public static final int BIND_VISIBLE = 0x10000000;
	public static final int BIND_SHOWING_UI = 0x20000000;
	public static final int BIND_NOT_VISIBLE = 0x40000000;
	public static final int BIND_EXTERNAL_SERVICE = 0x80000000;
	public static final int BIND_REDUCTION_FLAGS = Context.BIND_ALLOW_OOM_MANAGEMENT | Context.BIND_WAIVE_PRIORITY | Context.BIND_NOT_PERCEPTIBLE | Context.BIND_NOT_VISIBLE;
	public static final int RECEIVER_VISIBLE_TO_INSTANT_APPS = 0x1;
	public static final String POWER_SERVICE = "power";
	public static final String RECOVERY_SERVICE = "recovery";
	public static final String SYSTEM_UPDATE_SERVICE = "system_update";
	public static final String WINDOW_SERVICE = "window";
	public static final String LAYOUT_INFLATER_SERVICE = "layout_inflater";
	public static final String ACCOUNT_SERVICE = "account";
	public static final String ACTIVITY_SERVICE = "activity";
	public static final String ACTIVITY_TASK_SERVICE = "activity_task";
	public static final String URI_GRANTS_SERVICE = "uri_grants";
	public static final String ALARM_SERVICE = "alarm";
	public static final String NOTIFICATION_SERVICE = "notification";
	public static final String ACCESSIBILITY_SERVICE = "accessibility";
	public static final String CAPTIONING_SERVICE = "captioning";
	public static final String KEYGUARD_SERVICE = "keyguard";
	public static final String LOCATION_SERVICE = "location";
	public static final String COUNTRY_DETECTOR = "country_detector";
	public static final String SEARCH_SERVICE = "search";
	public static final String SENSOR_SERVICE = "sensor";
	public static final String SENSOR_PRIVACY_SERVICE = "sensor_privacy";
	public static final String STORAGE_SERVICE = "storage";
	public static final String STORAGE_STATS_SERVICE = "storagestats";
	public static final String WALLPAPER_SERVICE = "wallpaper";
	public static final String VIBRATOR_SERVICE = "vibrator";
	public static final String STATUS_BAR_SERVICE = "statusbar";
	public static final String CONNECTIVITY_SERVICE = "connectivity";
	public static final String NETD_SERVICE = "netd";
	public static final String NETWORK_STACK_SERVICE = "network_stack";
	public static final String IPSEC_SERVICE = "ipsec";
	public static final String TEST_NETWORK_SERVICE = "test_network";
	public static final String UPDATE_LOCK_SERVICE = "updatelock";
	public static final String NETWORKMANAGEMENT_SERVICE = "network_management";
	public static final String SLICE_SERVICE = "slice";
	public static final String NETWORK_STATS_SERVICE = "netstats";
	public static final String NETWORK_POLICY_SERVICE = "netpolicy";
	public static final String NETWORK_WATCHLIST_SERVICE = "network_watchlist";
	public static final String WIFI_SERVICE = "wifi";
	public static final String WIFI_P2P_SERVICE = "wifip2p";
	public static final String WIFI_AWARE_SERVICE = "wifiaware";
	public static final String WIFI_SCANNING_SERVICE = "wifiscanner";
	public static final String WIFI_RTT_SERVICE = "rttmanager";
	public static final String WIFI_RTT_RANGING_SERVICE = "wifirtt";
	public static final String LOWPAN_SERVICE = "lowpan";
	public static final String ETHERNET_SERVICE = "ethernet";
	public static final String NSD_SERVICE = "servicediscovery";
	public static final String AUDIO_SERVICE = "audio";
	public static final String FINGERPRINT_SERVICE = "fingerprint";
	public static final String FACE_SERVICE = "face";
	public static final String IRIS_SERVICE = "iris";
	public static final String BIOMETRIC_SERVICE = "biometric";
	public static final String MEDIA_ROUTER_SERVICE = "media_router";
	public static final String MEDIA_SESSION_SERVICE = "media_session";
	public static final String TELEPHONY_SERVICE = "phone";
	public static final String TELEPHONY_SUBSCRIPTION_SERVICE = "telephony_subscription_service";
	public static final String TELECOM_SERVICE = "telecom";
	public static final String CARRIER_CONFIG_SERVICE = "carrier_config";
	public static final String EUICC_SERVICE = "euicc";
	public static final String EUICC_CARD_SERVICE = "euicc_card";
	public static final String CLIPBOARD_SERVICE = "clipboard";
	public static final String TEXT_CLASSIFICATION_SERVICE = "textclassification";
	public static final String ATTENTION_SERVICE = "attention";
	public static final String INPUT_METHOD_SERVICE = "input_method";
	public static final String TEXT_SERVICES_MANAGER_SERVICE = "textservices";
	public static final String APPWIDGET_SERVICE = "appwidget";
	public static final String VOICE_INTERACTION_MANAGER_SERVICE = "voiceinteraction";
	public static final String AUTOFILL_MANAGER_SERVICE = "autofill";
	public static final String CONTENT_CAPTURE_MANAGER_SERVICE = "content_capture";
	public static final String CONTENT_SUGGESTIONS_SERVICE = "content_suggestions";
	public static final String APP_PREDICTION_SERVICE = "app_prediction";
	public static final String SOUND_TRIGGER_SERVICE = "soundtrigger";
	public static final String PERMISSION_SERVICE = "permission";
	public static final String PERMISSION_CONTROLLER_SERVICE = "permission_controller";
	public static final String BACKUP_SERVICE = "backup";
	public static final String ROLLBACK_SERVICE = "rollback";
	public static final String DROPBOX_SERVICE = "dropbox";
	public static final String DEVICE_IDLE_CONTROLLER = "deviceidle";
	public static final String DEVICE_POLICY_SERVICE = "device_policy";
	public static final String UI_MODE_SERVICE = "uimode";
	public static final String DOWNLOAD_SERVICE = "download";
	public static final String BATTERY_SERVICE = "batterymanager";
	public static final String NFC_SERVICE = "nfc";
	public static final String BLUETOOTH_SERVICE = "bluetooth";
	public static final String SIP_SERVICE = "sip";
	public static final String USB_SERVICE = "usb";
	public static final String ADB_SERVICE = "adb";
	public static final String SERIAL_SERVICE = "serial";
	public static final String HDMI_CONTROL_SERVICE = "hdmi_control";
	public static final String INPUT_SERVICE = "input";
	public static final String DISPLAY_SERVICE = "display";
	public static final String COLOR_DISPLAY_SERVICE = "color_display";
	public static final String USER_SERVICE = "user";
	public static final String LAUNCHER_APPS_SERVICE = "launcherapps";
	public static final String RESTRICTIONS_SERVICE = "restrictions";
	public static final String APP_OPS_SERVICE = "appops";
	public static final String ROLE_SERVICE = "role";
	public static final String ROLE_CONTROLLER_SERVICE = "role_controller";
	public static final String CAMERA_SERVICE = "camera";
	public static final String PRINT_SERVICE = "print";
	public static final String COMPANION_DEVICE_SERVICE = "companiondevice";
	public static final String CONSUMER_IR_SERVICE = "consumer_ir";
	public static final String TRUST_SERVICE = "trust";
	public static final String TV_INPUT_SERVICE = "tv_input";
	public static final String NETWORK_SCORE_SERVICE = "network_score";
	public static final String USAGE_STATS_SERVICE = "usagestats";
	public static final String JOB_SCHEDULER_SERVICE = "jobscheduler";
	public static final String PERSISTENT_DATA_BLOCK_SERVICE = "persistent_data_block";
	public static final String OEM_LOCK_SERVICE = "oem_lock";
	public static final String MEDIA_PROJECTION_SERVICE = "media_projection";
	public static final String MIDI_SERVICE = "midi";
	public static final String RADIO_SERVICE = "broadcastradio";
	public static final String HARDWARE_PROPERTIES_SERVICE = "hardware_properties";
	public static final String THERMAL_SERVICE = "thermalservice";
	public static final String SHORTCUT_SERVICE = "shortcut";
	public static final String CONTEXTHUB_SERVICE = "contexthub";
	public static final String SYSTEM_HEALTH_SERVICE = "systemhealth";
	public static final String GATEKEEPER_SERVICE = "android.service.gatekeeper.IGateKeeperService";
	public static final String DEVICE_IDENTIFIERS_SERVICE = "device_identifiers";
	public static final String INCIDENT_SERVICE = "incident";
	public static final String INCIDENT_COMPANION_SERVICE = "incidentcompanion";
	public static final String STATS_COMPANION_SERVICE = "statscompanion";
	public static final String STATS_MANAGER = "stats";
	public static final String BUGREPORT_SERVICE = "bugreport";
	public static final String OVERLAY_SERVICE = "overlay";
	public static final String IDMAP_SERVICE = "idmap";
	public static final String VR_SERVICE = "vrmanager";
	public static final String TIME_ZONE_RULES_MANAGER_SERVICE = "timezone";
	public static final String CROSS_PROFILE_APPS_SERVICE = "crossprofileapps";
	public static final String SECURE_ELEMENT_SERVICE = "secure_element";
	public static final String TIME_DETECTOR_SERVICE = "time_detector";
	public static final String APP_BINDING_SERVICE = "app_binding";
	public static final String TELEPHONY_RCS_SERVICE = "ircs";
	public static final String DYNAMIC_SYSTEM_SERVICE = "dynamic_system";
	public static final int CONTEXT_INCLUDE_CODE = 0x00000001;
	public static final int CONTEXT_IGNORE_SECURITY = 0x00000002;
	public static final int CONTEXT_RESTRICTED = 0x00000004;
	public static final int CONTEXT_DEVICE_PROTECTED_STORAGE = 0x00000008;
	public static final int CONTEXT_CREDENTIAL_PROTECTED_STORAGE = 0x00000010;
	public static final int CONTEXT_REGISTER_PACKAGE = 0x40000000;

	static final String ACTION_UNIFIEDPUSH_REGISTER = "org.unifiedpush.android.distributor.REGISTER";
	static final String ACTION_GCM_REGISTRATION = "com.google.android.c2dm.intent.REGISTRATION";

	/** The display's configuration, one object for the VM; C and ATLLoadedApp.applyNight update it in place. */
	public static Configuration sys_config;

	static {
		sys_config = new Configuration();
		sys_config.fontScale = 1;
		native_updateConfig(sys_config);
		sys_config.setLocales(LocaleList.getDefault());
		AndroidKeyStoreProvider.install();
	}

	protected static native void native_updateConfig(Configuration config);

	protected static native boolean nativeStartsExternalServices();

	protected static native void nativeStartExternalService(Context context, Intent intent);

	public Context() {}

	public abstract ATLLoadedApp get_atl_loaded_app();

	public ATLLoadedApp atl_process_app() {
		return get_atl_loaded_app();
	}

	/** @hide */
	public abstract int getThemeResId();

	public AssetManager getAssets() {
		return getResources().getAssets();
	}

	public abstract Resources getResources();

	public PackageManager getPackageManager() {
		return get_atl_loaded_app().getPackageManager();
	}

	public ContentResolver getContentResolver() {
		return new ContentResolver(this);
	}

	public abstract Looper getMainLooper();

	/* Copyright (C) 2017 The Android Open Source Project: HandlerExecutor's message. */
	public Executor getMainExecutor() {
		Handler handler = new Handler(getMainLooper());
		return command -> {
			if (!handler.post(command))
				throw new java.util.concurrent.RejectedExecutionException(handler + " is shutting down");
		};
	}

	public Context getApplicationContext() {
		ATLLoadedApp app = get_atl_loaded_app();
		return app.started ? app.getApplication() : null;
	}

	public void registerComponentCallbacks(ComponentCallbacks callback) {
		Context application = getApplicationContext();
		if (application != null)
			application.registerComponentCallbacks(callback);
	}

	public void unregisterComponentCallbacks(ComponentCallbacks callback) {
		Context application = getApplicationContext();
		if (application != null)
			application.unregisterComponentCallbacks(callback);
	}

	public final CharSequence getText(int resId) {
		return getResources().getText(resId);
	}

	public final String getString(int resId) {
		return getResources().getString(resId);
	}

	public final String getString(int resId, Object... formatArgs) {
		return getResources().getString(resId, formatArgs);
	}

	public final int getColor(int id) {
		return getResources().getColor(id, getTheme());
	}

	public final Drawable getDrawable(int id) {
		return getResources().getDrawable(id, getTheme());
	}

	public final ColorStateList getColorStateList(int id) {
		return getResources().getColorStateList(id, getTheme());
	}

	public abstract void setTheme(int resid);

	public abstract Resources.Theme getTheme();

	public final TypedArray obtainStyledAttributes(int[] attrs) {
		return getTheme().obtainStyledAttributes(attrs);
	}

	public final TypedArray obtainStyledAttributes(int resid, int[] attrs) throws Resources.NotFoundException {
		return getTheme().obtainStyledAttributes(resid, attrs);
	}

	public final TypedArray obtainStyledAttributes(AttributeSet set, int[] attrs) {
		return getTheme().obtainStyledAttributes(set, attrs, 0, 0);
	}

	public final TypedArray obtainStyledAttributes(AttributeSet set, int[] attrs, int defStyleAttr, int defStyleRes) {
		return getTheme().obtainStyledAttributes(set, attrs, defStyleAttr, defStyleRes);
	}

	public abstract ClassLoader getClassLoader();

	public String getPackageName() {
		return get_atl_loaded_app().pkg.packageName;
	}

	public String getOpPackageName() {
		return getPackageName();
	}

	public String getAttributionTag() {
		return null;
	}

	public abstract ApplicationInfo getApplicationInfo();

	public String getPackageResourcePath() {
		return getApplicationInfo().sourceDir;
	}

	public String getPackageCodePath() {
		return getApplicationInfo().sourceDir;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private void checkMode(int mode) {
		if (getApplicationInfo().targetSdkVersion >= Build.VERSION_CODES.N) {
			if ((mode & MODE_WORLD_READABLE) != 0)
				throw new SecurityException("MODE_WORLD_READABLE no longer supported");
			if ((mode & MODE_WORLD_WRITEABLE) != 0)
				throw new SecurityException("MODE_WORLD_WRITEABLE no longer supported");
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private static File makeFilename(File base, String name) {
		if (name.indexOf(File.separatorChar) < 0)
			return new File(base, name);
		throw new IllegalArgumentException("File " + name + " contains a path separator");
	}

	private static File ensurePrivateDirExists(File dir) {
		if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory())
			Log.w(TAG, "Failed to ensure " + dir);
		return dir;
	}

	/** @hide */
	public File getSharedPrefsFile(String name) {
		return getSharedPreferencesPath(name);
	}

	public SharedPreferences getSharedPreferences(String name, int mode) {
		if (name == null && getApplicationInfo().targetSdkVersion < Build.VERSION_CODES.KITKAT)
			name = "null";
		return getSharedPreferences(getSharedPreferencesPath(name), mode);
	}

	public SharedPreferences getSharedPreferences(File file, int mode) {
		checkMode(mode);
		Map<String, SharedPreferences> cache = get_atl_loaded_app().shared_prefs;
		String key = file.getAbsolutePath();
		synchronized (cache) {
			SharedPreferences prefs = cache.get(key);
			if (prefs == null) {
				prefs = new SharedPreferencesImpl(file, mode);
				cache.put(key, prefs);
			}
			return prefs;
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private static int moveFiles(File sourceDir, File targetDir, String prefix) {
		File[] sourceFiles = sourceDir.listFiles((dir, name) -> name.startsWith(prefix));
		if (sourceFiles == null)
			return 0;
		int res = 0;
		for (File sourceFile : sourceFiles) {
			File targetFile = new File(targetDir, sourceFile.getName());
			try {
				Files.move(sourceFile.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
				if (res != -1)
					res++;
			} catch (IOException e) {
				Log.w(TAG, "Failed to migrate " + sourceFile + ": " + e);
				res = -1;
			}
		}
		return res;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public boolean moveSharedPreferencesFrom(Context sourceContext, String name) {
		File source = sourceContext.getSharedPreferencesPath(name);
		File target = getSharedPreferencesPath(name);
		if (source.equals(target))
			return true;
		Map<String, SharedPreferences> sourceCache = sourceContext.get_atl_loaded_app().shared_prefs;
		Map<String, SharedPreferences> cache = get_atl_loaded_app().shared_prefs;
		// the only place that holds two caches' locks, so two apps' moves can't deadlock
		synchronized (PREFS_MOVE_LOCK) {
			synchronized (sourceCache) {
				synchronized (cache) {
					int res = moveFiles(source.getParentFile(), target.getParentFile(), source.getName());
					if (res > 0) {
						sourceCache.remove(source.getAbsolutePath());
						cache.remove(target.getAbsolutePath());
					}
					return res != -1;
				}
			}
		}
	}

	private static final Object PREFS_MOVE_LOCK = new Object();

	/* Copyright (C) 2006 The Android Open Source Project */
	public boolean deleteSharedPreferences(String name) {
		File prefs = getSharedPreferencesPath(name);
		File prefsBackup = SharedPreferencesImpl.makeBackupFile(prefs);
		Map<String, SharedPreferences> cache = get_atl_loaded_app().shared_prefs;
		synchronized (cache) {
			cache.remove(prefs.getAbsolutePath());
			prefs.delete();
			prefsBackup.delete();
			return !(prefs.exists() || prefsBackup.exists());
		}
	}

	public FileInputStream openFileInput(String name) throws FileNotFoundException {
		return new FileInputStream(makeFilename(getFilesDir(), name));
	}

	public FileOutputStream openFileOutput(String name, int mode) throws FileNotFoundException {
		checkMode(mode);
		return new FileOutputStream(makeFilename(getFilesDir(), name), (mode & MODE_APPEND) != 0);
	}

	public boolean deleteFile(String name) {
		return makeFilename(getFilesDir(), name).delete();
	}

	public File getFileStreamPath(String name) {
		return makeFilename(getFilesDir(), name);
	}

	public File getSharedPreferencesPath(String name) {
		return makeFilename(ensurePrivateDirExists(new File(getDataDir(), "shared_prefs")), name + ".xml");
	}

	public File getDataDir() {
		String dataDir = getApplicationInfo().dataDir;
		if (dataDir == null)
			throw new RuntimeException("No data directory found for package " + getPackageName());
		return new File(dataDir);
	}

	public File getFilesDir() {
		return ensurePrivateDirExists(new File(getDataDir(), "files"));
	}

	/** No package segment in AOSP (:=general-todo::ATL-275=:). */
	public File getNoBackupFilesDir() {
		return existingDir(new File(getDataDir(), "no_backup/" + getPackageName()));
	}

	/** External storage is the internal one (:=general-todo::ATL-274=:). */
	public File getExternalFilesDir(String type) {
		return getFilesDir();
	}

	public File[] getExternalFilesDirs(String type) {
		return new File[] {getExternalFilesDir(type)};
	}

	/** On external storage in AOSP (:=general-todo::ATL-275=:). */
	public File getObbDir() {
		return existingDir(new File(getDataDir(), "Android/obb/" + getPackageName()));
	}

	public File[] getObbDirs() {
		return new File[] {getObbDir()};
	}

	private static File existingDir(File dir) {
		return dir.isDirectory() || dir.mkdirs() ? dir : null;
	}

	public File getCacheDir() {
		return ensurePrivateDirExists(new File(getDataDir(), "cache"));
	}

	public File getCodeCacheDir() {
		return ensurePrivateDirExists(new File(getDataDir(), "code_cache"));
	}

	public File getExternalCacheDir() {
		return getCacheDir();
	}

	public File[] getExternalCacheDirs() {
		return new File[] {getExternalCacheDir()};
	}

	public File[] getExternalMediaDirs() {
		return new File[] {getFilesDir()};
	}

	public String[] fileList() {
		String[] names = getFilesDir().list();
		return names != null ? names : new String[0];
	}

	public File getDir(String name, int mode) {
		checkMode(mode);
		return ensurePrivateDirExists(makeFilename(getDataDir(), "app_" + name));
	}

	public SQLiteDatabase openOrCreateDatabase(String name, int mode, CursorFactory factory) {
		return openOrCreateDatabase(name, mode, factory, null);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public SQLiteDatabase openOrCreateDatabase(String name, int mode, CursorFactory factory, DatabaseErrorHandler errorHandler) {
		checkMode(mode);
		File f = getDatabasePath(name);
		int flags = SQLiteDatabase.CREATE_IF_NECESSARY;
		if ((mode & MODE_ENABLE_WRITE_AHEAD_LOGGING) != 0)
			flags |= SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING;
		if ((mode & MODE_NO_LOCALIZED_COLLATORS) != 0)
			flags |= SQLiteDatabase.NO_LOCALIZED_COLLATORS;
		return SQLiteDatabase.openDatabase(f.getPath(), factory, flags, errorHandler);
	}

	public boolean moveDatabaseFrom(Context sourceContext, String name) {
		File source = sourceContext.getDatabasePath(name);
		File target = getDatabasePath(name);
		return moveFiles(source.getParentFile(), target.getParentFile(), source.getName()) != -1;
	}

	public boolean deleteDatabase(String name) {
		try {
			return SQLiteDatabase.deleteDatabase(getDatabasePath(name));
		} catch (Exception e) {
			return false;
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public File getDatabasePath(String name) {
		if (name.charAt(0) == File.separatorChar) {
			File dir = new File(name.substring(0, name.lastIndexOf(File.separatorChar)));
			File f = new File(dir, name.substring(name.lastIndexOf(File.separatorChar)));
			if (!dir.isDirectory())
				dir.mkdir();
			return f;
		}
		return makeFilename(getDatabasesDir(), name);
	}

	public String[] databaseList() {
		String[] names = getDatabasesDir().list();
		return names != null ? names : new String[0];
	}

	private File getDatabasesDir() {
		return ensurePrivateDirExists(new File(getDataDir(), "databases"));
	}

	/** :=general-todo::ATL-276=: */
	public Drawable getWallpaper() {
		return null;
	}

	/** :=general-todo::ATL-276=: */
	public Drawable peekWallpaper() {
		return null;
	}

	/** :=general-todo::ATL-276=: */
	public int getWallpaperDesiredMinimumWidth() {
		return 0;
	}

	/** :=general-todo::ATL-276=: */
	public int getWallpaperDesiredMinimumHeight() {
		return 0;
	}

	public void setWallpaper(Bitmap bitmap) throws IOException {
		WallpaperManager.getInstance(this).setBitmap(bitmap);
	}

	public void setWallpaper(InputStream data) throws IOException {
		Bitmap bitmap = BitmapFactory.decodeStream(data);
		if (bitmap == null)
			throw new IOException("can't decode the wallpaper");
		setWallpaper(bitmap);
	}

	/** :=general-todo::ATL-276=: */
	public void clearWallpaper() throws IOException {}

	public abstract void startActivity(Intent intent);

	/** The options are ignored (:=general-todo::ATL-277=:). */
	public void startActivity(Intent intent, Bundle options) {
		startActivity(intent);
	}

	public void startActivities(Intent[] intents) {
		startActivities(intents, null);
	}

	public void startActivities(Intent[] intents, Bundle options) {
		for (Intent intent : intents)
			startActivity(intent, options);
	}

	public void startIntentSender(IntentSender intent, Intent fillInIntent, int flagsMask, int flagsValues, int extraFlags) throws IntentSender.SendIntentException {
		startIntentSender(intent, fillInIntent, flagsMask, flagsValues, extraFlags, null);
	}

	public void startIntentSender(IntentSender intent, Intent fillInIntent, int flagsMask, int flagsValues, int extraFlags, Bundle options) throws IntentSender.SendIntentException {
		intent.sendIntent(this, 0, fillInIntent, null, null);
	}

	/** Synchronous, with this context; manifest receivers hear it first (intents.ResolutionTest). */
	public void sendBroadcast(Intent intent) {
		broadcast(intent);
	}

	/** The permission is ignored (:=general-todo::ATL-278=:). */
	public void sendBroadcast(Intent intent, String receiverPermission) {
		broadcast(intent);
	}

	/** Delivers nothing: BroadcastReceiver has no result API (:=general-todo::ATL-279=:). */
	public void sendOrderedBroadcast(Intent intent, String receiverPermission) {}

	/** Delivers nothing: BroadcastReceiver has no result API (:=general-todo::ATL-279=:). */
	public void sendOrderedBroadcast(Intent intent, String receiverPermission, BroadcastReceiver resultReceiver, Handler scheduler, int initialCode, String initialData, Bundle initialExtras) {}

	public void sendBroadcastAsUser(Intent intent, UserHandle user) {
		sendBroadcast(intent);
	}

	public void sendBroadcastAsUser(Intent intent, UserHandle user, String receiverPermission) {
		sendBroadcast(intent, receiverPermission);
	}

	public void sendOrderedBroadcastAsUser(Intent intent, UserHandle user, String receiverPermission, BroadcastReceiver resultReceiver, Handler scheduler, int initialCode, String initialData, Bundle initialExtras) {
		sendOrderedBroadcast(intent, receiverPermission, resultReceiver, scheduler, initialCode, initialData, initialExtras);
	}

	/** Nothing sticks (:=general-todo::ATL-280=:). */
	public void sendStickyBroadcast(Intent intent) {
		sendBroadcast(intent);
	}

	public void sendStickyOrderedBroadcast(Intent intent, BroadcastReceiver resultReceiver, Handler scheduler, int initialCode, String initialData, Bundle initialExtras) {
		sendOrderedBroadcast(intent, null, resultReceiver, scheduler, initialCode, initialData, initialExtras);
	}

	public void removeStickyBroadcast(Intent intent) {}

	public void sendStickyBroadcastAsUser(Intent intent, UserHandle user) {
		sendStickyBroadcast(intent);
	}

	public void sendStickyOrderedBroadcastAsUser(Intent intent, UserHandle user, BroadcastReceiver resultReceiver, Handler scheduler, int initialCode, String initialData, Bundle initialExtras) {
		sendStickyOrderedBroadcast(intent, resultReceiver, scheduler, initialCode, initialData, initialExtras);
	}

	public void removeStickyBroadcastAsUser(Intent intent, UserHandle user) {}

	private void broadcast(Intent intent) {
		if (ACTION_UNIFIEDPUSH_REGISTER.equals(intent.getAction()))
			ATLPush.register(intent);
		ATLLoadedApp app = atl_process_app();
		if (ACTION_GCM_REGISTRATION.equals(intent.getAction()))
			forwardGcmRegistration(app, intent);
		app.receiveBroadcast(this, intent, intent.resolveTypeIfNeeded(getContentResolver()));
	}

	// the reply Messenger a GCM register request carried (ContextImpl): the registration result goes there too
	private static void forwardGcmRegistration(ATLLoadedApp app, Intent intent) {
		Message request = app.gcm_reply;
		if (request == null || request.replyTo == null || (intent.getPackage() != null && !intent.getPackage().equals(app.pkg.packageName)))
			return;
		Bundle data = new Bundle();
		data.putBundle("data", intent.getExtras());
		try {
			try {
				request.replyTo.send(gcmReply(request, intent, data));
			} catch (BadParcelableException e) {
				// a reply Messenger that came through a Binder parcels the message, and Intent can't be read back (:=general-todo::ATL-291=:)
				request.replyTo.send(gcmReply(request, null, data));
			}
		} catch (RemoteException e) {
			Log.w(TAG, "the GCM reply Messenger is gone", e);
		}
	}

	private static Message gcmReply(Message request, Intent intent, Bundle data) {
		Message reply = Message.obtain(null, request.what, request.arg1, 0, intent);
		reply.setData(data);
		return reply;
	}

	/** Answers null: nothing sticks (:=general-todo::ATL-280=:). */
	public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter) {
		return register(receiver, filter);
	}

	public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter, int flags) {
		return register(receiver, filter);
	}

	/** The permission and the scheduler are ignored: delivery is synchronous (:=general-todo::ATL-278=:). */
	public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter, String broadcastPermission, Handler scheduler) {
		return register(receiver, filter);
	}

	public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter, String broadcastPermission, Handler scheduler, int flags) {
		return register(receiver, filter);
	}

	private Intent register(BroadcastReceiver receiver, IntentFilter filter) {
		if (receiver == null)
			return null;
		ATLLoadedApp app = atl_process_app();
		// a copy per registration: IntentFilter has identity equality, so one filter object can serve two receivers
		app.receivers.put(new IntentFilter(filter), receiver);
		if (filter.hasAction(android.net.ConnectivityManager.CONNECTIVITY_ACTION))
			app.connectivityManager().watchForReceivers();
		return null;
	}

	/** An unknown receiver throws nothing (:=general-todo::ATL-288=:). */
	public void unregisterReceiver(BroadcastReceiver receiver) {
		atl_process_app().receivers.values().removeIf(registered -> registered == receiver);
	}

	public abstract ComponentName startService(Intent service);

	public ComponentName startForegroundService(Intent service) {
		return startService(service);
	}

	public abstract boolean stopService(Intent service);

	public abstract boolean bindService(Intent service, ServiceConnection conn, int flags);

	public boolean bindService(Intent service, int flags, Executor executor, ServiceConnection conn) {
		return bindService(service, conn, flags);
	}

	public boolean bindIsolatedService(Intent service, int flags, String instanceName, Executor executor, ServiceConnection conn) {
		return bindService(service, conn, flags);
	}

	public void updateServiceGroup(ServiceConnection conn, int group, int importance) {}

	/** :=general-todo::ATL-281=: */
	public void unbindService(ServiceConnection conn) {}

	/** Only the test runner starts an instrumentation (:=general-todo::ATL-277=:). */
	public boolean startInstrumentation(ComponentName className, String profileFile, Bundle arguments) {
		return false;
	}

	public abstract Object getSystemService(String name);

	public abstract Object getSystemService(Class<?> serviceClass) throws InstantiationException, IllegalAccessException, InvocationTargetException;

	public String getSystemServiceName(Class<?> serviceClass) {
		return SERVICE_NAMES.get(serviceClass.getName());
	}

	/** Gives this context's own answer whatever the pid and uid (:=general-todo::ATL-282=:). */
	public int checkPermission(String permission, int pid, int uid) {
		if (permission == null)
			throw new IllegalArgumentException("permission is null");
		return getPackageManager().checkPermission(permission, getPackageName());
	}

	// in-process: a calling uid is never another app's, as AOSP answers outside a binder call
	public int checkCallingPermission(String permission) {
		if (permission == null)
			throw new IllegalArgumentException("permission is null");
		return PackageManager.PERMISSION_DENIED;
	}

	public int checkCallingOrSelfPermission(String permission) {
		return checkSelfPermission(permission);
	}

	public int checkSelfPermission(String permission) {
		if (permission == null)
			throw new IllegalArgumentException("permission is null");
		return getPackageManager().checkPermission(permission, getPackageName());
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private static void enforce(String permission, int resultOfCheck, boolean selfToo, int uid, String message) {
		if (resultOfCheck != PackageManager.PERMISSION_GRANTED) {
			throw new SecurityException(
			    (message != null ? (message + ": ") : "") +
			    (selfToo ? "Neither user " + uid + " nor current process has " : "uid " + uid + " does not have ") +
			    permission + ".");
		}
	}

	public void enforcePermission(String permission, int pid, int uid, String message) {
		enforce(permission, checkPermission(permission, pid, uid), false, uid, message);
	}

	public void enforceCallingPermission(String permission, String message) {
		enforce(permission, checkCallingPermission(permission), false, getApplicationInfo().uid, message);
	}

	public void enforceCallingOrSelfPermission(String permission, String message) {
		enforce(permission, checkCallingOrSelfPermission(permission), true, getApplicationInfo().uid, message);
	}

	/** No grants are kept (:=general-todo::ATL-283=:). */
	public void grantUriPermission(String toPackage, Uri uri, int modeFlags) {}

	public void revokeUriPermission(Uri uri, int modeFlags) {}

	public void revokeUriPermission(String toPackage, Uri uri, int modeFlags) {}

	/** This app's uid has access, any other none: no grants are kept (:=general-todo::ATL-283=:). */
	public int checkUriPermission(Uri uri, int pid, int uid, int modeFlags) {
		return uid == getApplicationInfo().uid ? PackageManager.PERMISSION_GRANTED : PackageManager.PERMISSION_DENIED;
	}

	public int checkCallingUriPermission(Uri uri, int modeFlags) {
		return PackageManager.PERMISSION_DENIED;
	}

	public int checkCallingOrSelfUriPermission(Uri uri, int modeFlags) {
		return checkUriPermission(uri, android.os.Process.myPid(), getApplicationInfo().uid, modeFlags);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public int checkUriPermission(Uri uri, String readPermission, String writePermission, int pid, int uid, int modeFlags) {
		if ((modeFlags & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0) {
			if (readPermission == null || checkPermission(readPermission, pid, uid) == PackageManager.PERMISSION_GRANTED)
				return PackageManager.PERMISSION_GRANTED;
		}
		if ((modeFlags & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0) {
			if (writePermission == null || checkPermission(writePermission, pid, uid) == PackageManager.PERMISSION_GRANTED)
				return PackageManager.PERMISSION_GRANTED;
		}
		return uri != null ? checkUriPermission(uri, pid, uid, modeFlags) : PackageManager.PERMISSION_DENIED;
	}

	// Intent's, which ours lacks
	private static final int FLAG_GRANT_PREFIX_URI_PERMISSION = 0x00000080;

	/* Copyright (C) 2006 The Android Open Source Project */
	private static String uriModeFlagToString(int uriModeFlags) {
		StringBuilder builder = new StringBuilder();
		if ((uriModeFlags & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
			builder.append("read and ");
		if ((uriModeFlags & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0)
			builder.append("write and ");
		if ((uriModeFlags & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0)
			builder.append("persistable and ");
		if ((uriModeFlags & FLAG_GRANT_PREFIX_URI_PERMISSION) != 0)
			builder.append("prefix and ");
		if (builder.length() > 5) {
			builder.setLength(builder.length() - 5);
			return builder.toString();
		}
		throw new IllegalArgumentException("Unknown permission mode flags: " + uriModeFlags);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private static void enforceForUri(int modeFlags, int resultOfCheck, boolean selfToo, int uid, Uri uri, String message) {
		if (resultOfCheck != PackageManager.PERMISSION_GRANTED) {
			throw new SecurityException(
			    (message != null ? (message + ": ") : "") +
			    (selfToo ? "Neither user " + uid + " nor current process has " : "User " + uid + " does not have ") +
			    uriModeFlagToString(modeFlags) + " permission on " + uri + ".");
		}
	}

	public void enforceUriPermission(Uri uri, int pid, int uid, int modeFlags, String message) {
		enforceForUri(modeFlags, checkUriPermission(uri, pid, uid, modeFlags), false, uid, uri, message);
	}

	public void enforceCallingUriPermission(Uri uri, int modeFlags, String message) {
		enforceForUri(modeFlags, checkCallingUriPermission(uri, modeFlags), false, getApplicationInfo().uid, uri, message);
	}

	public void enforceCallingOrSelfUriPermission(Uri uri, int modeFlags, String message) {
		enforceForUri(modeFlags, checkCallingOrSelfUriPermission(uri, modeFlags), true, getApplicationInfo().uid, uri, message);
	}

	public void enforceUriPermission(Uri uri, String readPermission, String writePermission, int pid, int uid, int modeFlags, String message) {
		enforceForUri(modeFlags, checkUriPermission(uri, readPermission, writePermission, pid, uid, modeFlags), false, uid, uri, message);
	}

	public abstract Context createPackageContext(String packageName, int flags) throws PackageManager.NameNotFoundException;

	/** All splits share the base's class loader and resources, as AOSP without isolated splits. */
	public Context createContextForSplit(String splitName) throws PackageManager.NameNotFoundException {
		return this;
	}

	public abstract Context createConfigurationContext(Configuration overrideConfiguration);

	public abstract Context createDisplayContext(Display display);

	public abstract Context createDeviceProtectedStorageContext();

	public boolean isRestricted() {
		return false;
	}

	public abstract boolean isDeviceProtectedStorage();

	/** For the gtk launcher's open-a-URI path (main.c): a new, unstarted activity for the intent, or null. */
	static Activity resolveActivityInternal(ATLLoadedApp app, Intent intent) throws ReflectiveOperationException {
		String className = null;
		ComponentName component = intent.getComponent();
		if (component != null) {
			className = component.getClassName();
		} else {
			ContentResolver resolver = new ContentResolver(app);
			int bestPriority = Integer.MIN_VALUE;
			int bestMatch = -1;
			for (PackageParser.Activity activity : app.pkg.activities) {
				for (PackageParser.ActivityIntentInfo filter : activity.intents) {
					int match = filter.match(resolver, intent, true, TAG);
					if (match < 0)
						continue;
					if (filter.getPriority() > bestPriority || (filter.getPriority() == bestPriority && match > bestMatch)) {
						bestPriority = filter.getPriority();
						bestMatch = match;
						className = activity.info.targetActivity != null ? activity.info.targetActivity : activity.className;
					}
				}
			}
		}
		if (className == null)
			return null;
		return Activity.internalCreateActivity(app, app, className, app.getNativeWindow(), intent);
	}

	/* Copyright (C) 2015 The Android Open Source Project: SystemServiceRegistry's class for each name. */
	private static final Map<String, String> SERVICE_NAMES = new HashMap<>();

	private static void service(String name, String className) {
		SERVICE_NAMES.put(className, name);
	}

	static {
		service(ACCESSIBILITY_SERVICE, "android.view.accessibility.AccessibilityManager");
		service(CAPTIONING_SERVICE, "android.view.accessibility.CaptioningManager");
		service(ACCOUNT_SERVICE, "android.accounts.AccountManager");
		service(ACTIVITY_SERVICE, "android.app.ActivityManager");
		service(ACTIVITY_TASK_SERVICE, "android.app.ActivityTaskManager");
		service(URI_GRANTS_SERVICE, "android.app.UriGrantsManager");
		service(ALARM_SERVICE, "android.app.AlarmManager");
		service(AUDIO_SERVICE, "android.media.AudioManager");
		service(MEDIA_ROUTER_SERVICE, "android.media.MediaRouter");
		service(BLUETOOTH_SERVICE, "android.bluetooth.BluetoothManager");
		service(HDMI_CONTROL_SERVICE, "android.hardware.hdmi.HdmiControlManager");
		service(TEXT_CLASSIFICATION_SERVICE, "android.view.textclassifier.TextClassificationManager");
		service(CLIPBOARD_SERVICE, "android.content.ClipboardManager");
		service(CONNECTIVITY_SERVICE, "android.net.ConnectivityManager");
		service(IPSEC_SERVICE, "android.net.IpSecManager");
		service(TEST_NETWORK_SERVICE, "android.net.TestNetworkManager");
		service(COUNTRY_DETECTOR, "android.location.CountryDetector");
		service(DEVICE_POLICY_SERVICE, "android.app.admin.DevicePolicyManager");
		service(DOWNLOAD_SERVICE, "android.app.DownloadManager");
		service(BATTERY_SERVICE, "android.os.BatteryManager");
		service(NFC_SERVICE, "android.nfc.NfcManager");
		service(DROPBOX_SERVICE, "android.os.DropBoxManager");
		service(INPUT_SERVICE, "android.hardware.input.InputManager");
		service(DISPLAY_SERVICE, "android.hardware.display.DisplayManager");
		service(COLOR_DISPLAY_SERVICE, "android.hardware.display.ColorDisplayManager");
		service(INPUT_METHOD_SERVICE, "android.view.inputmethod.InputMethodManager");
		service(TEXT_SERVICES_MANAGER_SERVICE, "android.view.textservice.TextServicesManager");
		service(KEYGUARD_SERVICE, "android.app.KeyguardManager");
		service(LAYOUT_INFLATER_SERVICE, "android.view.LayoutInflater");
		service(LOCATION_SERVICE, "android.location.LocationManager");
		service(NETWORK_POLICY_SERVICE, "android.net.NetworkPolicyManager");
		service(NOTIFICATION_SERVICE, "android.app.NotificationManager");
		service(NSD_SERVICE, "android.net.nsd.NsdManager");
		service(POWER_SERVICE, "android.os.PowerManager");
		service(RECOVERY_SERVICE, "android.os.RecoverySystem");
		service(SEARCH_SERVICE, "android.app.SearchManager");
		service(SENSOR_SERVICE, "android.hardware.SensorManager");
		service(SENSOR_PRIVACY_SERVICE, "android.hardware.SensorPrivacyManager");
		service(STATS_MANAGER, "android.app.StatsManager");
		service(STATUS_BAR_SERVICE, "android.app.StatusBarManager");
		service(STORAGE_SERVICE, "android.os.storage.StorageManager");
		service(STORAGE_STATS_SERVICE, "android.app.usage.StorageStatsManager");
		service(SYSTEM_UPDATE_SERVICE, "android.os.SystemUpdateManager");
		service(TELEPHONY_SERVICE, "android.telephony.TelephonyManager");
		service(TELEPHONY_SUBSCRIPTION_SERVICE, "android.telephony.SubscriptionManager");
		service(TELEPHONY_RCS_SERVICE, "android.telephony.ims.RcsManager");
		service(CARRIER_CONFIG_SERVICE, "android.telephony.CarrierConfigManager");
		service(TELECOM_SERVICE, "android.telecom.TelecomManager");
		service(EUICC_SERVICE, "android.telephony.euicc.EuiccManager");
		service(EUICC_CARD_SERVICE, "android.telephony.euicc.EuiccCardManager");
		service(UI_MODE_SERVICE, "android.app.UiModeManager");
		service(USB_SERVICE, "android.hardware.usb.UsbManager");
		service(ADB_SERVICE, "android.debug.AdbManager");
		service(SERIAL_SERVICE, "android.hardware.SerialManager");
		service(VIBRATOR_SERVICE, "android.os.Vibrator");
		service(WALLPAPER_SERVICE, "android.app.WallpaperManager");
		service(LOWPAN_SERVICE, "android.net.lowpan.LowpanManager");
		service(WIFI_SERVICE, "android.net.wifi.WifiManager");
		service(WIFI_P2P_SERVICE, "android.net.wifi.p2p.WifiP2pManager");
		service(WIFI_AWARE_SERVICE, "android.net.wifi.aware.WifiAwareManager");
		service(WIFI_SCANNING_SERVICE, "android.net.wifi.WifiScanner");
		service(WIFI_RTT_SERVICE, "android.net.wifi.RttManager");
		service(WIFI_RTT_RANGING_SERVICE, "android.net.wifi.rtt.WifiRttManager");
		service(ETHERNET_SERVICE, "android.net.EthernetManager");
		service(WINDOW_SERVICE, "android.view.WindowManager");
		service(USER_SERVICE, "android.os.UserManager");
		service(APP_OPS_SERVICE, "android.app.AppOpsManager");
		service(CAMERA_SERVICE, "android.hardware.camera2.CameraManager");
		service(LAUNCHER_APPS_SERVICE, "android.content.pm.LauncherApps");
		service(RESTRICTIONS_SERVICE, "android.content.RestrictionsManager");
		service(PRINT_SERVICE, "android.print.PrintManager");
		service(COMPANION_DEVICE_SERVICE, "android.companion.CompanionDeviceManager");
		service(CONSUMER_IR_SERVICE, "android.hardware.ConsumerIrManager");
		service(MEDIA_SESSION_SERVICE, "android.media.session.MediaSessionManager");
		service(TRUST_SERVICE, "android.app.trust.TrustManager");
		service(FINGERPRINT_SERVICE, "android.hardware.fingerprint.FingerprintManager");
		service(FACE_SERVICE, "android.hardware.face.FaceManager");
		service(IRIS_SERVICE, "android.hardware.iris.IrisManager");
		service(BIOMETRIC_SERVICE, "android.hardware.biometrics.BiometricManager");
		service(TV_INPUT_SERVICE, "android.media.tv.TvInputManager");
		service(NETWORK_SCORE_SERVICE, "android.net.NetworkScoreManager");
		service(USAGE_STATS_SERVICE, "android.app.usage.UsageStatsManager");
		service(NETWORK_STATS_SERVICE, "android.app.usage.NetworkStatsManager");
		service(JOB_SCHEDULER_SERVICE, "android.app.job.JobScheduler");
		service(PERSISTENT_DATA_BLOCK_SERVICE, "android.service.persistentdata.PersistentDataBlockManager");
		service(OEM_LOCK_SERVICE, "android.service.oemlock.OemLockManager");
		service(MEDIA_PROJECTION_SERVICE, "android.media.projection.MediaProjectionManager");
		service(APPWIDGET_SERVICE, "android.appwidget.AppWidgetManager");
		service(MIDI_SERVICE, "android.media.midi.MidiManager");
		service(RADIO_SERVICE, "android.hardware.radio.RadioManager");
		service(HARDWARE_PROPERTIES_SERVICE, "android.os.HardwarePropertiesManager");
		service(SOUND_TRIGGER_SERVICE, "android.media.soundtrigger.SoundTriggerManager");
		service(SHORTCUT_SERVICE, "android.content.pm.ShortcutManager");
		service(OVERLAY_SERVICE, "android.content.om.OverlayManager");
		service(NETWORK_WATCHLIST_SERVICE, "android.net.NetworkWatchlistManager");
		service(SYSTEM_HEALTH_SERVICE, "android.os.health.SystemHealthManager");
		service(CONTEXTHUB_SERVICE, "android.hardware.location.ContextHubManager");
		service(INCIDENT_SERVICE, "android.os.IncidentManager");
		service(BUGREPORT_SERVICE, "android.os.BugreportManager");
		service(AUTOFILL_MANAGER_SERVICE, "android.view.autofill.AutofillManager");
		service(CONTENT_CAPTURE_MANAGER_SERVICE, "android.view.contentcapture.ContentCaptureManager");
		service(APP_PREDICTION_SERVICE, "android.app.prediction.AppPredictionManager");
		service(CONTENT_SUGGESTIONS_SERVICE, "android.app.contentsuggestions.ContentSuggestionsManager");
		service(VR_SERVICE, "android.app.VrManager");
		service(TIME_ZONE_RULES_MANAGER_SERVICE, "android.app.timezone.RulesManager");
		service(CROSS_PROFILE_APPS_SERVICE, "android.content.pm.CrossProfileApps");
		service(SLICE_SERVICE, "android.app.slice.SliceManager");
		service(DEVICE_IDLE_CONTROLLER, "android.os.DeviceIdleManager");
		service(TIME_DETECTOR_SERVICE, "android.app.timedetector.TimeDetector");
		service(PERMISSION_SERVICE, "android.permission.PermissionManager");
		service(PERMISSION_CONTROLLER_SERVICE, "android.permission.PermissionControllerManager");
		service(ROLE_SERVICE, "android.app.role.RoleManager");
		service(ROLE_CONTROLLER_SERVICE, "android.app.role.RoleControllerManager");
		service(ROLLBACK_SERVICE, "android.content.rollback.RollbackManager");
		service(DYNAMIC_SYSTEM_SERVICE, "android.os.image.DynamicSystemManager");
	}
}

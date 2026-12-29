/* Portions Copyright (C) 2006 The Android Open Source Project, from core/java/android/app/ContextImpl.java, ActivityThread.java
 * and LoadedApk.java at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.atl;

import android.accounts.AccountManager;
import android.app.Activity;
import android.app.Application;
import android.app.ContextImpl;
import android.app.Service;
import android.app.job.JobInfo;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.hardware.SensorManager;
import android.hardware.SystemSensorManager;
import android.location.LocationManager;
import android.media.Ringtone;
import android.net.ConnectivityManager;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.SystemVibrator;
import android.util.Log;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.PopupMenu;
import android.widget.Toast;
import java.io.File;
import java.lang.ref.CleanupDomain;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * One Android package in one run of an app: its code, resources and Application, and the state
 * other classes keep per app (never in statics: one VM runs several apps). A run has a record of its
 * own package and one of each other package it uses, as each Android process has its own LoadedApk.
 */
public final class ATLLoadedApp {
	private static final String TAG = "ATLLoadedApp";
	private static final Runnable INPUT_ANSWERED = ATLLoadedApp::nativeInputAnswered;

	public final PackageParser.Package pkg;
	public final int effective_sdk_compat;
	/** C updates it in place on display changes. */
	public final Configuration config;
	public final Resources default_resources;
	/** The run's record of its own package: this one, or for another package that of the app that uses it. */
	public final ATLLoadedApp process;
	/** The run's threads; C tags it with the app's struct atl_app (ofCurrentThread). */
	public final ThreadGroup group;
	final CleanupDomain cleanup_domain;
	final ATLLoadedAppManager.Opened opened;
	/** 0 until a host runs the app; under the record's lock. */
	long native_app;
	final HashMap<Integer, ATLPermissions.Request> permission_requests = new HashMap<>();
	ATLPermissions.Request permission_review;
	public volatile Looper main_looper;
	private Handler input_handler; // the main thread's
	public volatile boolean started;
	public boolean instrumented;
	/** Read without a lock by ConnectivityManager. */
	public final Map<IntentFilter, BroadcastReceiver> receivers = new ConcurrentHashMap<>();
	/** By absolute file path; Context locks it. */
	public final Map<String, SharedPreferences> shared_prefs = new HashMap<>();
	public final HashMap<String, ATLProvider> providers = new HashMap<>();
	public final ATLPickedFiles picked_files = new ATLPickedFiles(this);
	public final Map<Integer, JobInfo> pending_jobs = new ConcurrentHashMap<>();
	public final IdentityHashMap<Class<? extends JobService>, JobService> job_services = new IdentityHashMap<>();
	public final HashMap<String, Constructor<? extends View>> view_constructors = new HashMap<>();
	/** AsyncTask's; guarded by this record. */
	public AsyncTask.AppExecutors async_task_executors;
	public final Map<String, Constructor> preference_constructors = new ConcurrentHashMap<>();
	public final Map<String, Constructor> transition_constructors = new ConcurrentHashMap<>();
	public final InputMethodManager input_method = new InputMethodManager();
	public volatile Activity focused_activity;
	private final ArrayList<Activity> activities = new ArrayList<>(); // guarded by itself
	public final Set<Ringtone> playing_ringtones = new HashSet<>(); // guarded by itself; until their end or stop()
	public final Set<Integer> posted_notifications = new HashSet<>(); // guarded by itself, as the player's id
	public Integer mpris_notification_id; // null: no player shown
	public boolean touch_mode = true;
	public final Set<Integer> keys_falling_back = new HashSet<>();
	public boolean keyboard_took_back;
	public Toast.Queue toasts;
	public PopupMenu open_menu;
	/** A GCM register request's reply Messenger with its what and request id. */
	public volatile Message gcm_reply;

	// every Resources made for the app, in a fixed order: they share one asset manager (applyNight)
	private final ArrayList<Tracked> live_resources = new ArrayList<>();
	private final Object lock = new Object();
	volatile ClassLoader class_loader;
	private final HashMap<String, ATLLoadedApp> others = new HashMap<>(); // guarded by itself; empty in a record of another package
	private volatile SystemSensorManager sensor_manager;
	private volatile LocationManager location_manager;
	private volatile SystemVibrator vibrator;
	private volatile ConnectivityManager connectivity_manager;
	private volatile ClipboardManager clipboard_manager;
	private volatile AccountManager account_manager;
	private final ATLAccounts accounts = new ATLAccounts(this);
	private volatile PackageManager package_manager;
	private volatile Resources.Theme default_theme;
	private final Object application_lock = new Object();
	volatile Application application;
	// the Application while its attachBaseContext runs, for a call back into getApplication
	private Application attaching;
	private final HashMap<String, RunningService> running_services = new HashMap<>();

	// process: null for a run's own package
	private ATLLoadedApp(PackageParser.Package pkg, ATLLoadedApp process, Configuration config, Resources defaultResources) {
		this.pkg = pkg;
		this.effective_sdk_compat = Math.min(pkg.applicationInfo.targetSdkVersion, Build.VERSION.SDK_INT);
		this.config = config;
		this.default_resources = defaultResources;
		if (process != null) {
			this.process = process;
			this.group = process.group;
			this.cleanup_domain = process.cleanup_domain;
			this.opened = process.opened;
		} else {
			this.process = this;
			ThreadGroup root = Thread.currentThread().getThreadGroup();
			while (root.getParent() != null)
				root = root.getParent();
			this.group = new ThreadGroup(root, pkg.packageName);
			this.cleanup_domain = new CleanupDomain(group); // now: a subgroup copies it when it is made
			this.opened = new ATLLoadedAppManager.Opened(cleanup_domain);
		}
		live_resources.add(new Tracked(defaultResources, true));
	}

	// the app's APKs before java.class.path, so its resources win over framework-res.apk's
	private static String assetPath(String classPath) {
		return classPath + File.pathSeparator + System.getProperty("java.class.path");
	}

	public static native ATLLoadedApp ofCurrentThread();

	public static ATLLoadedApp ofCurrentThreadOrThrow() {
		ATLLoadedApp app = ofCurrentThread();
		if (app == null)
			throw new IllegalStateException("thread " + Thread.currentThread().getName() + " belongs to no app");
		return app;
	}

	private static final class SystemApplication {
		static final ATLLoadedApp RECORD = make();

		// framework-res.apk's manifest, which an AssetManager on java.class.path alone gives as cookie 1
		private static ATLLoadedApp make() {
			Resources system = Resources.getSystem();
			String[] error = new String[1];
			PackageParser.Package pkg;
			try (XmlResourceParser manifest = system.getAssets().openXmlResourceParser(1, "AndroidManifest.xml")) {
				pkg = new PackageParser("framework-res.apk").parsePackage(system, manifest, PackageParser.PARSE_IS_SYSTEM, error);
			} catch (Exception e) {
				throw new IllegalStateException("can't parse framework-res.apk's manifest", e);
			}
			if (pkg == null)
				throw new IllegalStateException("can't parse framework-res.apk's manifest: " + error[0]);
			pkg.applicationInfo.flags |= ApplicationInfo.FLAG_SYSTEM;
			return new ATLLoadedApp(pkg, null, new Configuration(Context.sys_config), system);
		}
	}

	/** The android package's record, on the system resources and the framework's class loader. */
	public static ATLLoadedApp getSystemApplication() {
		return SystemApplication.RECORD;
	}

	/** A new run of the package. */
	public static ATLLoadedApp load(PackageParser.Package pkg) {
		return load(pkg, null);
	}

	private static ATLLoadedApp load(PackageParser.Package pkg, ATLLoadedApp process) {
		Configuration config = new Configuration(Context.sys_config);
		Resources resources = ATLGStub.isStandIn(pkg.applicationInfo)
		                          ? Resources.getSystem()
		                          : new Resources(new AssetManager(assetPath(classPath(pkg.applicationInfo)), null), null, config);
		return new ATLLoadedApp(pkg, process, config, resources);
	}

	/**
	 * The run's record of a package, made at the first call from what is installed then; null when it
	 * isn't installed. The system application's record is one for the VM.
	 */
	public ATLLoadedApp other(String packageName) {
		if (packageName == null)
			return null;
		if (packageName.equals(process.pkg.packageName))
			return process;
		if (ATLLoadedAppManager.isSystem(packageName))
			return getSystemApplication();
		HashMap<String, ATLLoadedApp> others = process.others;
		synchronized (others) {
			ATLLoadedApp other = others.get(packageName);
			if (other == null) {
				PackageParser.Package pkg = ATLRegistry.get().pkg(packageName);
				if (pkg == null)
					return null;
				other = load(pkg, process);
				others.put(packageName, other);
			}
			return other;
		}
	}

	ATLLoadedApp[] others() {
		synchronized (others) {
			return others.values().toArray(new ATLLoadedApp[0]);
		}
	}

	/** Made at the first call: a record used for its resources only opens no code. */
	public ClassLoader classLoader() {
		ClassLoader loader = class_loader;
		if (loader == null) {
			synchronized (lock) {
				if ((loader = class_loader) == null) {
					loader = makeClassLoader();
					if (process == this)
						cleanup_domain.classLoader = loader; // first: class_loader is read without the lock
					class_loader = loader;
				}
			}
		}
		return loader;
	}

	// ATL's natives come first on the library path, so ATL's library wins over an app's of the same name
	private ClassLoader makeClassLoader() {
		if (ATLLoadedAppManager.isSystem(pkg.packageName))
			return ATLLoadedApp.class.getClassLoader();
		ApplicationInfo info = pkg.applicationInfo;
		if (ATLGStub.isStandIn(info))
			return new ATLClassLoader(ATLPaths.gstub_jar.getPath(), null, cleanup_domain);
		String code = classPath(info);
		String dexPath = ATLToggles.ATL_GHAX ? ATLPaths.ghax_jar.getPath() + File.pathSeparator + code : code;
		String libraryPath = System.getProperty("java.library.path", "");
		if (info.nativeLibraryDir != null)
			libraryPath = libraryPath.isEmpty() ? info.nativeLibraryDir : libraryPath + File.pathSeparator + info.nativeLibraryDir;
		return new ATLClassLoader(dexPath, libraryPath, cleanup_domain);
	}

	public static String classPath(ApplicationInfo info) {
		StringBuilder path = new StringBuilder(info.sourceDir);
		if (info.splitSourceDirs != null)
			for (String split : info.splitSourceDirs)
				path.append(File.pathSeparator).append(split);
		return path.toString();
	}

	private static native void nativeEnd(long app);
	private static native void nativeInputAnswered();
	private static native boolean nativeHasEnded(long app);

	public SensorManager sensorManager() {
		SystemSensorManager manager = sensor_manager;
		if (manager == null) {
			synchronized (lock) {
				if ((manager = sensor_manager) == null)
					sensor_manager = manager = new SystemSensorManager(this);
			}
		}
		return manager;
	}

	public LocationManager locationManager() {
		LocationManager manager = location_manager;
		if (manager == null) {
			synchronized (lock) {
				if ((manager = location_manager) == null)
					location_manager = manager = new LocationManager(this);
			}
		}
		return manager;
	}

	public SystemVibrator vibrator() {
		SystemVibrator manager = vibrator;
		if (manager == null) {
			synchronized (lock) {
				if ((manager = vibrator) == null)
					vibrator = manager = new SystemVibrator(this);
			}
		}
		return manager;
	}

	public ConnectivityManager connectivityManager() {
		ConnectivityManager manager = connectivity_manager;
		if (manager == null) {
			synchronized (lock) {
				if ((manager = connectivity_manager) == null)
					connectivity_manager = manager = new ConnectivityManager(this);
			}
		}
		return manager;
	}

	public ClipboardManager clipboardManager() {
		ClipboardManager manager = clipboard_manager;
		if (manager == null) {
			synchronized (lock) {
				if ((manager = clipboard_manager) == null)
					clipboard_manager = manager = new ClipboardManager(this);
			}
		}
		return manager;
	}

	ATLAccounts accounts() {
		return accounts;
	}

	public AccountManager accountManager() {
		AccountManager manager = account_manager;
		if (manager == null) {
			synchronized (lock) {
				// not on getApplication's context: the application may be attaching
				if ((manager = account_manager) == null)
					account_manager = manager = new AccountManager(
					    new ContextImpl(default_resources, this, process, pkg.applicationInfo.theme), accounts);
			}
		}
		return manager;
	}

	/** Has the managers that exist check their grants again; makes none. */
	public void permissionsChanged() {
		LocationManager location = location_manager;
		if (location != null)
			location.permissionsChanged();
		SystemSensorManager sensors = sensor_manager;
		if (sensors != null)
			sensors.permissionsChanged();
	}

	public int checkPermission(String permission) {
		return getPackageManager().checkPermission(permission, pkg.packageName);
	}

	/* Copyright (C) 2006 The Android Open Source Project: ContextImpl.enforce's text for the calling-or-self case. */
	public void enforcePermission(String permission, String message) {
		if (checkPermission(permission) != PackageManager.PERMISSION_GRANTED)
			throw new SecurityException((message != null ? message + ": " : "") + "Neither user " + pkg.applicationInfo.uid +
			                            " nor current process has " + permission + ".");
	}

	/** Whether its run is over or ending. */
	public boolean hasEnded() {
		return nativeHasEnded(ATLLoadedAppManager.nativeApp(this));
	}

	public void end() {
		long app;
		synchronized (this) {
			app = native_app;
		}
		nativeEnd(app);
	}

	/** An input's function has run on the main thread: the input is answered behind the messages it sent. */
	private void atlInputRan() {
		if (input_handler == null)
			input_handler = new Handler(main_looper);
		input_handler.post(INPUT_ANSWERED);
	}

	/** Null until its main thread runs Java. */
	Thread getMainThread() {
		Looper looper = main_looper;
		return looper == null ? null : looper.getThread();
	}

	/** Ends the pools of the run, once its threads are being stopped. */
	private void atlCloseServices() {
		cleanup_domain.closeServices();
	}

	/** A post to the ended run's main thread fails from now on. An app can hold the queue's lock. */
	private void atlQuitMainQueue() {
		if (main_looper != null)
			main_looper.atlQuitMain();
	}

	/** Lets go of the run, once its threads are gone. */
	private void atlLetGo() {
		ATLLoadedAppManager.remove(this); // allocates nothing: the heap may be full
		try {
			cleanup_domain.cleanUpEnded();
		} finally {
			group.destroy();
		}
	}

	/** Providers before Application.onCreate, as AOSP's bind. */
	public Application start(long window) {
		started = true;
		if (ATLLoadedAppManager.isOneProcess()) {
			File cache = new File(dataDir(), "cache");
			cache.mkdirs();
			System.setProperty("java.io.tmpdir", cache.getPath());
		}
		Application app = getApplication();
		app.native_window = window;
		ContentProvider.createContentProviders(this);
		ATLPush.export(this);
		app.onCreate();
		return app;
	}

	public String classPath() {
		return classPath(pkg.applicationInfo);
	}

	public String packageName() {
		return pkg.packageName;
	}

	public int targetSdkVersion() {
		return pkg.applicationInfo.targetSdkVersion;
	}

	public String dataDir() {
		return pkg.applicationInfo.dataDir;
	}

	public PackageManager getPackageManager() {
		PackageManager manager = package_manager;
		if (manager == null) {
			synchronized (lock) {
				if ((manager = package_manager) == null)
					package_manager = manager = new PackageManager(this);
			}
		}
		return manager;
	}

	private static final class Tracked {
		final WeakReference<Resources> resources;
		final boolean follows_night;

		Tracked(Resources resources, boolean followsNight) {
			this.resources = new WeakReference<>(resources);
			this.follows_night = followsNight;
		}
	}

	private Resources track(Resources resources, boolean followsNight) {
		synchronized (live_resources) {
			live_resources.removeIf(tracked -> tracked.resources.get() == null);
			live_resources.add(new Tracked(resources, followsNight));
		}
		return resources;
	}

	private boolean followsNight(Resources resources) {
		synchronized (live_resources) {
			for (Tracked tracked : live_resources)
				if (tracked.resources.get() == resources)
					return tracked.follows_night;
		}
		return true;
	}

	/** On the app's asset manager, so assets Instrumentation adds there reach it. */
	public Resources createDefaultResources() {
		return track(new Resources(default_resources.getAssets(), default_resources.getDisplayMetrics(), config), true);
	}

	/**
	 * On base's asset manager, whose one configuration is that of the Resources updated last: the
	 * override reaches the app's lookups until then (:=general-todo::ATL-290=:).
	 */
	public Resources createResources(Resources base, Configuration override) {
		Configuration merged = new Configuration(base.getConfiguration());
		merged.updateFrom(override);
		boolean followsNight = followsNight(base) &&
		                       (override.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_UNDEFINED;
		return track(new Resources(base.getAssets(), base.getDisplayMetrics(), merged), followsNight);
	}

	/** The default resources' theme with the application theme applied, made once. */
	public Resources.Theme getDefaultTheme() {
		Resources.Theme theme = default_theme;
		if (theme == null) {
			synchronized (lock) {
				if ((theme = default_theme) == null) {
					theme = default_resources.newTheme();
					theme.applyStyle(Resources.selectDefaultTheme(pkg.applicationInfo.theme, pkg.applicationInfo.targetSdkVersion), true);
					default_theme = theme;
				}
			}
		}
		return theme;
	}

	/** Of this process app: the created ones that aren't destroyed, oldest first. */
	public Activity[] activities() {
		synchronized (activities) {
			return activities.toArray(new Activity[0]);
		}
	}

	public void activityCreated(Activity activity) {
		synchronized (activities) {
			activities.add(activity);
		}
	}

	public void activityDestroyed(Activity activity) {
		synchronized (activities) {
			activities.remove(activity);
		}
	}

	private ActivityInfo activityInfo(String className) {
		for (PackageParser.Activity activity : pkg.activities)
			if (activity.info.targetActivity == null && className.equals(activity.className))
				return activity.info;
		return null;
	}

	/** False for a class the manifest doesn't declare. */
	public boolean atlHandlesUiMode(Activity activity) {
		ActivityInfo info = activityInfo(activity.getClass().getName());
		return info != null && (info.configChanges & ActivityInfo.CONFIG_UI_MODE) != 0;
	}

	private static void setNight(Configuration config, int night) {
		config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | night;
	}

	private static void setNight(Resources resources, int night) {
		Configuration config = new Configuration(resources.getConfiguration());
		if ((config.uiMode & Configuration.UI_MODE_NIGHT_MASK) == night)
			return;
		setNight(config, night);
		resources.updateConfiguration(config, resources.getDisplayMetrics());
	}

	private List<Resources> nightFollowers() {
		List<Resources> followers = new ArrayList<>();
		synchronized (live_resources) {
			for (Tracked tracked : live_resources) {
				Resources resources = tracked.resources.get();
				if (resources != null && tracked.follows_night)
					followers.add(resources);
			}
		}
		return followers;
	}

	/** From night.c on the app's main thread. An activity not covering uiMode keeps its configuration (AOSP recreates it). */
	private boolean applyNight(int night, Activity[] activities) {
		setNight(Context.sys_config, night);
		setNight(getSystemApplication().config, night);
		setNight(Resources.getSystem(), night);
		boolean changed = (config.uiMode & Configuration.UI_MODE_NIGHT_MASK) != night;
		for (ATLLoadedApp other : others()) {
			setNight(other.config, night);
			for (Resources resources : other.nightFollowers())
				setNight(resources, night);
		}
		setNight(config, night);
		List<Resources> followers = nightFollowers();
		// the asset manager keeps the configuration of the Resources updated last: an activity's when its night
		// changes, for AConfiguration (:=general-todo::ATL-290=:)
		for (Activity activity : activities)
			if (followers.remove(activity.getResources()))
				followers.add(activity.getResources());
		for (Resources resources : followers)
			setNight(resources, night);
		if (!changed)
			return false;
		Application app = application;
		if (app != null)
			app.onConfigurationChanged(new Configuration(config));
		for (Activity activity : activities) {
			if (!atlHandlesUiMode(activity)) {
				Log.i(TAG, activity.getClass().getName() + " doesn't handle uiMode; keeps its configuration");
				continue;
			}
			Configuration current = activity.getResources().getConfiguration();
			activity.onConfigurationChanged(new Configuration(current));
			activity.getWindow().getDecorView().dispatchConfigurationChanged(new Configuration(current));
		}
		return true;
	}

	/** Made once, also under concurrent calls; its base context has the application theme (:=general-todo::ATL-289=:). */
	public Application getApplication() {
		Application app = application;
		if (app != null)
			return app;
		synchronized (application_lock) {
			if (application != null)
				return application;
			if (attaching != null)
				return attaching;
			String className = pkg.applicationInfo.className;
			app = className != null ? newComponent(className, "application " + className, made -> (Application)made) : new Application();
			attaching = app;
			try {
				app.atl_attach_base_context(new ContextImpl(createDefaultResources(), this, process, pkg.applicationInfo.theme));
			} catch (Exception e) {
				throw unable("instantiate application " + app.getClass().getName(), e);
			} finally {
				attaching = null;
			}
			application = app;
			return app;
		}
	}

	/** Null until the package's code runs: from start on, in a record of another package from its first component on. */
	public Application applicationContext() {
		return started ? getApplication() : application;
	}

	public long getNativeWindow() {
		Application app = application;
		return app != null ? app.native_window : 0;
	}

	public Class<?> loadClass(String className) throws ClassNotFoundException {
		return Class.forName(className, false, classLoader());
	}

	/* Copyright (C) 2006 The Android Open Source Project: ActivityThread's and LoadedApk's texts. An Error goes out as it is, as there. */
	public static RuntimeException unable(String what, Throwable thrown) {
		if (thrown instanceof Error)
			throw (Error)thrown;
		return new RuntimeException("Unable to " + what + ": " + thrown, thrown);
	}

	/** cast: to the component's type; its ClassCastException is a failure to instantiate. */
	public <T> T newComponent(String className, String what, Function<Object, T> cast) {
		Throwable thrown;
		try {
			return cast.apply(loadClass(className).getConstructor().newInstance());
		} catch (InvocationTargetException e) {
			thrown = e.getCause();
		} catch (ReflectiveOperationException | ClassCastException e) {
			thrown = e;
		}
		throw unable("instantiate " + what, thrown);
	}

	/** Null: missing or no Activity, which its creation reports. */
	public Class<? extends Activity> activityClass(String className) {
		try {
			Class<?> found = loadClass(className);
			return Activity.class.isAssignableFrom(found) ? found.asSubclass(Activity.class) : null;
		} catch (ClassNotFoundException e) {
			return null;
		}
	}

	/** Not in the manifest: the default theme. */
	public Activity createActivity(String className, Intent intent, ATLLoadedApp processApp) {
		intent.setComponent(new ComponentName(pkg.packageName, className));
		getApplication();
		Activity activity = newComponent(className, "activity " + intent.getComponent(), made -> (Activity)made);
		activity.intent = intent;
		ActivityInfo info = activityInfo(className);
		Resources resources = createDefaultResources();
		int theme = Resources.selectDefaultTheme(info != null ? info.getThemeResource() : 0, effective_sdk_compat);
		try {
			activity.atl_attach_base_context(new ContextImpl(resources, this, processApp, theme));
		} catch (Exception e) {
			throw unable("start activity " + intent.getComponent(), e);
		}
		CharSequence title = info != null ? label(resources, info.nonLocalizedLabel, info.labelRes) : null;
		if (title == null)
			title = label(resources, pkg.applicationInfo.nonLocalizedLabel, pkg.applicationInfo.labelRes);
		if (title != null)
			activity.atlAttachTitle(title);
		if (info != null && info.softInputMode != 0)
			activity.getWindow().setSoftInputMode(info.softInputMode);
		return activity;
	}

	private static CharSequence label(Resources resources, CharSequence text, int id) {
		if (text != null || id == 0)
			return text;
		try {
			return resources.getText(id);
		} catch (Resources.NotFoundException e) {
			return null;
		}
	}

	private static final class RunningService {
		final Service service;
		int last_start_id;
		final ArrayList<Intent> bound_intents = new ArrayList<>();
		final ArrayList<IBinder> binders = new ArrayList<>();
		// requestSync's binds, one entry each: unbindService ends the service when none is left and it isn't kept
		final ArrayList<ServiceConnection> connections = new ArrayList<>();
		// by a start, or by an app's bind, which nothing releases (:=general-todo::ATL-281=:)
		boolean kept;

		RunningService(Service service) {
			this.service = service;
		}

		// once per distinct intent, as AOSP; process apps bind on their own loopers
		synchronized IBinder bind(Intent intent) {
			for (int i = 0; i < bound_intents.size(); i++)
				if (bound_intents.get(i).filterEquals(intent))
					return binders.get(i);
			IBinder binder = service.onBind(intent);
			bound_intents.add(new Intent(intent));
			binders.add(binder);
			return binder;
		}
	}

	private String serviceClass(Intent intent) {
		ComponentName component = intent.getComponent();
		if (component != null)
			return component.getPackageName().equals(pkg.packageName) ? component.getClassName() : null;
		String action = intent.getAction();
		if (action == null)
			return null;
		String best = null;
		int bestPriority = Integer.MIN_VALUE;
		for (PackageParser.Service service : pkg.services) {
			for (PackageParser.ServiceIntentInfo filter : service.intents) {
				if (filter.matchAction(action) && (best == null || filter.getPriority() > bestPriority)) {
					best = service.className;
					bestPriority = filter.getPriority();
				}
			}
		}
		return best;
	}

	// null when a stopService in onCreate ended it
	private RunningService runningService(String className, ATLLoadedApp processApp) {
		synchronized (running_services) {
			RunningService running = running_services.get(className);
			if (running == null) {
				getApplication();
				Service service = newComponent(className, "service " + className, made -> (Service)made);
				running = new RunningService(service);
				try {
					// the application theme, AOSP's the default (:=general-todo::ATL-289=:)
					service.atl_attach_base_context(new ContextImpl(createDefaultResources(), this, processApp, pkg.applicationInfo.theme));
					// before onCreate, so that a stopService there finds it
					running_services.put(className, running);
					service.onCreate();
				} catch (Throwable e) {
					running_services.remove(className, running);
					throw unable("create service " + className, e);
				}
				if (running_services.get(className) != running)
					return null;
			}
			return running;
		}
	}

	/** The service runs later, on the process app's main looper. */
	public ComponentName startOrBindService(Intent intent, ServiceConnection connection, ATLLoadedApp processApp) {
		return startOrBind(intent, connection, processApp, false);
	}

	/** A bind in this app that {@link #unbindService} releases (requestSync). */
	public ComponentName bindReleasable(Intent intent, ServiceConnection connection) {
		return startOrBind(intent, connection, this, true);
	}

	private ComponentName startOrBind(Intent intent, ServiceConnection connection, ATLLoadedApp processApp, boolean releasable) {
		String className = serviceClass(intent);
		Looper looper = processApp.main_looper;
		if (className == null || looper == null)
			return null;
		ComponentName name = new ComponentName(pkg.packageName, className);
		Intent delivered = new Intent(intent);
		new Handler(looper).post(() -> {
			RunningService running = runningService(className, processApp);
			if (running == null)
				return;
			if (connection != null) {
				IBinder binder;
				try {
					binder = running.bind(delivered);
				} catch (Exception e) {
					throw unable("bind to service " + running.service + " with " + delivered, e);
				}
				synchronized (running_services) {
					if (releasable)
						running.connections.add(connection);
					else
						running.kept = true;
				}
				connection.onServiceConnected(name, binder);
				return;
			}
			int startId;
			synchronized (running_services) {
				running.kept = true;
				startId = ++running.last_start_id;
			}
			try {
				running.service.onStartCommand(delivered, 0, startId);
			} catch (Exception e) {
				throw unable("start service " + running.service + " with " + delivered, e);
			}
		});
		return name;
	}

	/**
	 * Drops one {@link #bindReleasable} bind of {@code connection}, on the main looper; a service
	 * left with none that isn't kept gets onDestroy (Service has no onUnbind).
	 */
	public void unbindService(ServiceConnection connection) {
		Looper looper = main_looper;
		if (looper == null)
			return;
		new Handler(looper).post(() -> {
			RunningService ended = null;
			synchronized (running_services) {
				for (Map.Entry<String, RunningService> entry : running_services.entrySet()) {
					RunningService running = entry.getValue();
					if (!running.connections.remove(connection))
						continue;
					if (running.connections.isEmpty() && !running.kept) {
						running_services.remove(entry.getKey());
						ended = running;
					}
					break;
				}
			}
			if (ended != null) {
				ended.service.onDestroy();
				ended.service.atlDestroyed();
			}
		});
	}

	/** onDestroy on the calling thread, bound or not (:=general-todo::ATL-287=:). */
	public boolean stopService(Intent intent) {
		ComponentName component = intent.getComponent();
		if (component == null)
			return false;
		RunningService running;
		synchronized (running_services) {
			running = running_services.remove(component.getClassName());
		}
		if (running == null)
			return false;
		running.service.onDestroy();
		running.service.atlDestroyed();
		return true;
	}

	private static boolean matches(IntentFilter filter, Intent intent, String resolvedType) {
		return filter.match(intent.getAction(), resolvedType, intent.getScheme(), intent.getData(), intent.getCategories(), TAG) >= 0;
	}

	/** Synchronous, with the sender's context: the manifest receivers, then the registered ones. */
	public void receiveBroadcast(Context sender, Intent intent, String resolvedType) {
		ComponentName component = intent.getComponent();
		String target = component != null ? component.getPackageName() : intent.getPackage();
		if (target != null && !target.equals(pkg.packageName))
			return;
		List<String> manifest = new ArrayList<>();
		for (PackageParser.Activity receiver : pkg.receivers) {
			if (component != null) {
				if (receiver.className.equals(component.getClassName()))
					manifest.add(receiver.className);
				continue;
			}
			for (PackageParser.ActivityIntentInfo filter : receiver.intents)
				if (matches(filter, intent, resolvedType)) {
					manifest.add(receiver.className);
					break;
				}
		}
		for (String className : manifest) {
			BroadcastReceiver receiver = newComponent(className, "receiver " + className, made -> (BroadcastReceiver)made);
			receiver.onReceive(sender, intent);
		}
		if (component == null)
			for (Map.Entry<IntentFilter, BroadcastReceiver> entry : receivers.entrySet())
				if (matches(entry.getKey(), intent, resolvedType))
					entry.getValue().onReceive(sender, intent);
	}
}

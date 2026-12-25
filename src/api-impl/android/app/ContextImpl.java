/* Portions Copyright (C) 2006 The Android Open Source Project, from core/java/android/app/ContextImpl.java
 * and core/java/android/app/Instrumentation.java at android-security-10.0.0_r75, Apache License 2.0; see
 * licensing/AOSP.md. */
package android.app;

import android.app.job.JobScheduler;
import android.atl.ATLInstallerUi;
import android.atl.ATLLoadedApp;
import android.atl.ATLLoadedAppManager;
import android.atl.ATLShell;
import android.bluetooth.BluetoothManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.hardware.camera2.CameraManager;
import android.hardware.display.ColorDisplayManager;
import android.hardware.display.DisplayManager;
import android.hardware.input.InputManager;
import android.hardware.usb.UsbManager;
import android.media.AudioManager;
import android.media.MediaRouter;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Parcelable;
import android.os.PowerManager;
import android.os.UserManager;
import android.os.storage.StorageManager;
import android.telephony.TelephonyManager;
import android.view.Display;
import android.view.LayoutInflater;
import android.view.WindowManagerImpl;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.CaptioningManager;
import com.android.internal.policy.PhoneLayoutInflater;
import java.util.HashMap;

public final class ContextImpl extends Context {
	private static final String GCM_REGISTER = "com.google.android.c2dm.intent.REGISTER";
	private static final String GCM_NAMESPACE = Intent.ACTION_REMOTE_INTENT.substring(0, Intent.ACTION_REMOTE_INTENT.lastIndexOf('.') + 1);
	// the reply Messenger a GCM register intent carries, as Play Services' clients put it
	private static final String EXTRA_GCM_MESSENGER = "google.messenger";

	private final Resources resources;
	private final ATLLoadedApp loadedApp;
	private final ATLLoadedApp processApp;
	private final ClassLoader classLoader;
	private final int flags;
	private final boolean deviceProtected;
	private final Object mSync = new Object();
	private final HashMap<String, Object> services = new HashMap<>();

	// AOSP's names: apps reach them by reflection
	private int mThemeResource;
	private Resources.Theme mTheme;

	public ContextImpl(Resources resources, ATLLoadedApp loadedApp, ATLLoadedApp processApp, int themeResource) {
		this(resources, loadedApp, processApp, loadedApp.class_loader, 0, false, themeResource, null);
	}

	private ContextImpl(Resources resources, ATLLoadedApp loadedApp, ATLLoadedApp processApp, ClassLoader classLoader,
	                    int flags, boolean deviceProtected, int themeResource, Resources.Theme theme) {
		this.resources = resources;
		this.loadedApp = loadedApp;
		this.processApp = processApp;
		this.classLoader = classLoader;
		this.flags = flags;
		this.deviceProtected = deviceProtected;
		this.mThemeResource = themeResource;
		this.mTheme = theme;
	}

	@Override
	public ATLLoadedApp get_atl_loaded_app() {
		return loadedApp;
	}

	@Override
	public ATLLoadedApp atl_process_app() {
		return processApp;
	}

	@Override
	public Looper getMainLooper() {
		return processApp.main_looper;
	}

	@Override
	public ApplicationInfo getApplicationInfo() {
		return loadedApp.pkg.applicationInfo;
	}

	@Override
	public Resources getResources() {
		return resources;
	}

	/** Null for a package context made without CONTEXT_INCLUDE_CODE (:=general-todo::ATL-284=:). */
	@Override
	public ClassLoader getClassLoader() {
		return classLoader;
	}

	@Override
	public boolean isRestricted() {
		return (flags & CONTEXT_RESTRICTED) != 0;
	}

	@Override
	public boolean isDeviceProtectedStorage() {
		return deviceProtected;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	@Override
	public void setTheme(int resId) {
		synchronized (mSync) {
			if (mThemeResource != resId) {
				mThemeResource = resId;
				initializeTheme();
			}
		}
	}

	@Override
	public int getThemeResId() {
		synchronized (mSync) {
			return mThemeResource;
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	@Override
	public Resources.Theme getTheme() {
		synchronized (mSync) {
			if (mTheme != null)
				return mTheme;
			mThemeResource = Resources.selectDefaultTheme(mThemeResource, getApplicationInfo().targetSdkVersion);
			initializeTheme();
			return mTheme;
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	private void initializeTheme() {
		if (mTheme == null)
			mTheme = resources.newTheme();
		mTheme.applyStyle(mThemeResource, true);
	}

	// a theme of the same resources that starts as this context's
	private Resources.Theme themeCopy() {
		Resources.Theme theme = resources.newTheme();
		theme.setTo(getTheme());
		return theme;
	}

	@Override
	public Object getSystemService(String name) {
		if (name == null)
			return null;
		switch (name) {
			case CLIPBOARD_SERVICE:
				return processApp.clipboardManager();
			case ACCOUNT_SERVICE:
				return processApp.accountManager();
			case SENSOR_SERVICE:
				return processApp.sensorManager();
			case CONNECTIVITY_SERVICE:
				return processApp.connectivityManager();
			case VIBRATOR_SERVICE:
				return processApp.vibrator();
			case LOCATION_SERVICE:
				return processApp.locationManager();
			case INPUT_METHOD_SERVICE:
				return processApp.input_method;
			case WINDOW_SERVICE:
			case LAYOUT_INFLATER_SERVICE:
			case JOB_SCHEDULER_SERVICE:
				synchronized (services) {
					Object service = services.get(name);
					if (service == null) {
						service = newService(name);
						services.put(name, service);
					}
					return service;
				}
			default:
				return newService(name);
		}
	}

	/** Uncached past the names getSystemService keeps (:=general-todo::ATL-285=:). */
	private Object newService(String name) {
		switch (name) { // in SystemServiceRegistry's order
			case ACCESSIBILITY_SERVICE:
				return new AccessibilityManager();
			case CAPTIONING_SERVICE:
				return new CaptioningManager();
			case ACTIVITY_SERVICE:
				return new ActivityManager(this);
			case ALARM_SERVICE:
				return new AlarmManager(this);
			case AUDIO_SERVICE:
				return new AudioManager(this);
			case MEDIA_ROUTER_SERVICE:
				return new MediaRouter();
			case BLUETOOTH_SERVICE:
				return new BluetoothManager();
			case DOWNLOAD_SERVICE:
				return new DownloadManager();
			case BATTERY_SERVICE:
				return new BatteryManager();
			case INPUT_SERVICE:
				return new InputManager();
			case DISPLAY_SERVICE:
				return new DisplayManager();
			case COLOR_DISPLAY_SERVICE:
				return new ColorDisplayManager();
			case KEYGUARD_SERVICE:
				return new KeyguardManager();
			case LAYOUT_INFLATER_SERVICE:
				return new PhoneLayoutInflater(this);
			case NOTIFICATION_SERVICE:
				return new NotificationManager(this);
			case POWER_SERVICE:
				return new PowerManager();
			case SEARCH_SERVICE:
				return new SearchManager();
			case STATUS_BAR_SERVICE:
				return new StatusBarManager();
			case STORAGE_SERVICE:
				return new StorageManager();
			case TELEPHONY_SERVICE:
				return new TelephonyManager();
			case UI_MODE_SERVICE:
				return new UiModeManager(this);
			case USB_SERVICE:
				return new UsbManager();
			case WALLPAPER_SERVICE:
				return new WallpaperManager(this);
			case WIFI_SERVICE:
				return new WifiManager();
			case WINDOW_SERVICE:
				return new WindowManagerImpl(this, null);
			case USER_SERVICE:
				return new UserManager();
			case APP_OPS_SERVICE:
				return new AppOpsManager();
			case CAMERA_SERVICE:
				return new CameraManager();
			case JOB_SCHEDULER_SERVICE:
				return new JobScheduler(this);
			default:
				return null;
		}
	}

	@Override
	public Object getSystemService(Class<?> serviceClass) {
		String name = getSystemServiceName(serviceClass);
		return name != null ? getSystemService(name) : null;
	}

	/** The own package answers this context: the flags aren't applied (:=general-todo::ATL-284=:). */
	@Override
	public Context createPackageContext(String packageName, int flags) throws PackageManager.NameNotFoundException {
		if (packageName.equals(getPackageName()))
			return this;
		ATLLoadedApp app = ATLLoadedAppManager.getAppFromPackageName(packageName);
		if (app == null)
			throw new PackageManager.NameNotFoundException("Application package " + packageName + " not found");
		ClassLoader loader = (flags & CONTEXT_INCLUDE_CODE) != 0 ? app.class_loader : null;
		if (app == ATLLoadedApp.getSystemApplication())
			return new ContextImpl(Resources.getSystem(), app, processApp, loader, flags, false,
			                       Resources.selectDefaultTheme(0, Build.VERSION.SDK_INT), null);
		// the application theme, AOSP's the default (:=general-todo::ATL-289=:)
		return new ContextImpl(app.createDefaultResources(), app, processApp, loader, flags, false,
		                       app.pkg.applicationInfo.theme, null);
	}

	/** Starts with this context's theme resource, AOSP's with the default (:=general-todo::ATL-289=:). */
	@Override
	public Context createConfigurationContext(Configuration overrideConfiguration) {
		if (overrideConfiguration == null)
			throw new IllegalArgumentException("overrideConfiguration must not be null");
		return new ContextImpl(loadedApp.createResources(resources, overrideConfiguration), loadedApp, processApp,
		                       classLoader, flags, deviceProtected, getThemeResId(), null);
	}

	/** The display is ignored (:=general-todo::ATL-286=:). */
	@Override
	public Context createDisplayContext(Display display) {
		if (display == null)
			throw new IllegalArgumentException("display must not be null");
		return new ContextImpl(resources, loadedApp, processApp, classLoader, flags, deviceProtected, getThemeResId(), themeCopy());
	}

	/** The same dirs as this context's (:=general-todo::ATL-286=:). */
	@Override
	public Context createDeviceProtectedStorageContext() {
		return new ContextImpl(resources, loadedApp, processApp, classLoader, flags, true, getThemeResId(), themeCopy());
	}

	private ATLLoadedApp serviceTarget(Intent intent) {
		String pkg = targetPackage(intent);
		return pkg == null ? loadedApp : ATLLoadedAppManager.getAppFromPackageName(pkg);
	}

	private static String targetPackage(Intent intent) {
		ComponentName component = intent.getComponent();
		return component != null ? component.getPackageName() : intent.getPackage();
	}

	/** A host start answers null, not the service's name (:=general-todo::ATL-287=:). */
	@Override
	public ComponentName startService(Intent service) {
		ATLLoadedApp target = serviceTarget(service);
		boolean gcm = service.getAction() != null && service.getAction().startsWith(GCM_NAMESPACE);
		if (targetPackage(service) != null && (target == null || gcm)) {
			if (gcm) {
				Parcelable messenger = service.getParcelableExtra(EXTRA_GCM_MESSENGER);
				if (messenger instanceof Messenger)
					keepGcmReply((Messenger)messenger, 0, 0);
			}
			nativeStartExternalService(this, service);
			return null;
		}
		return target.startOrBindService(service, null, processApp);
	}

	private void keepGcmReply(Messenger replyTo, int what, int request) {
		Message reply = Message.obtain(null, what, request, 0);
		reply.replyTo = replyTo;
		processApp.gcm_reply = reply;
	}

	@Override
	public boolean bindService(Intent service, ServiceConnection conn, int flags) {
		if (conn == null)
			throw new IllegalArgumentException("connection is null");
		String pkg = targetPackage(service);
		if (GCM_REGISTER.equals(service.getAction()) && pkg != null) {
			Looper looper = processApp.main_looper;
			if (!nativeStartsExternalServices() || looper == null)
				return false;
			Messenger messenger = new Messenger(new GcmRequests(this, pkg, looper));
			conn.onServiceConnected(new ComponentName(pkg, GCM_REGISTER), messenger.getBinder());
			return true;
		}
		ATLLoadedApp target = serviceTarget(service);
		return target != null && target.startOrBindService(service, conn, processApp) != null;
	}

	/** Each request becomes a register intent to the host; its reply hears the app's later registration broadcasts. */
	private static final class GcmRequests extends Handler {
		private final ContextImpl context;
		private final String gms;

		GcmRequests(ContextImpl context, String gms, Looper looper) {
			super(looper);
			this.context = context;
			this.gms = gms;
		}

		@Override
		public void handleMessage(Message msg) {
			Intent register = new Intent(GCM_REGISTER).setPackage(gms);
			Bundle data = msg.getData();
			Bundle extras = data != null ? data.getBundle("data") : null;
			if (extras != null)
				register.putExtras(extras);
			if (msg.replyTo != null)
				context.keepGcmReply(msg.replyTo, msg.what, msg.arg1);
			nativeStartExternalService(context, register);
		}
	}

	@Override
	public boolean stopService(Intent service) {
		ATLLoadedApp target = serviceTarget(service);
		return target != null && target.stopService(service);
	}

	@Override
	public void startActivity(Intent intent) {
		atlStartActivity(this, loadedApp, processApp, processApp.getNativeWindow(), intent, null, -1);
	}

	/** Own activities start later on the context's main looper; other apps' aren't started (:=multi-app::MA7=:). */
	static void atlStartActivity(Context context, ATLLoadedApp app, ATLLoadedApp processApp, long nativeWindow,
	                             Intent intent, Activity resultTo, int requestCode) {
		Activity caller = requestCode >= 0 ? resultTo : null;
		if (ATLInstallerUi.startActivity(context, intent, caller, requestCode))
			return;
		if (Intent.ACTION_CHOOSER.equals(intent.getAction())) {
			Parcelable target = intent.getParcelableExtra(Intent.EXTRA_INTENT);
			if (target instanceof Intent)
				intent = (Intent)target;
		}
		ActivityInfo resolved = resolve(app, intent);
		if (ATLShell.PACKAGE.equals(resolved.packageName)) {
			if (ATLShell.PICKER.equals(resolved.name)) {
				ATLShell.pick(context, processApp, intent, caller, requestCode);
				return;
			}
			ATLShell.start(context, processApp, resolved.name, intent);
			if (caller != null)
				new Handler(context.getMainLooper()).post(() -> caller.dispatchActivityResult(requestCode, Activity.RESULT_CANCELED, null));
			return;
		}
		Intent started = new Intent(intent).setComponent(new ComponentName(resolved.packageName, resolved.name));
		String className = resolved.targetActivity != null ? resolved.targetActivity : resolved.name;
		Activity.nativeStartPosted(context, true);
		new Handler(context.getMainLooper()).post(() -> {
			Activity.nativeStartPosted(context, false);
			try {
				if (caller == null && (started.getFlags() & Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0) {
					Class<? extends Activity> target = app.loadClass(className).asSubclass(Activity.class);
					Activity.atlStateNotSaved(processApp, target);
					if (Activity.nativeResumeActivity(context, target, started))
						return;
				}
				Activity activity = Activity.internalCreateActivity(app, processApp, className, nativeWindow, started);
				if (caller != null)
					activity.atlResultTo(caller, requestCode);
				Activity.nativeStartActivity(activity);
			} catch (ReflectiveOperationException e) {
				throw new RuntimeException("Unable to start activity " + started.getComponent().toShortString(), e);
			}
		});
	}

	/* Copyright (C) 2006 The Android Open Source Project: the messages are Instrumentation.checkStartActivityResult's. */
	private static ActivityInfo resolve(ATLLoadedApp app, Intent intent) {
		PackageManager pm = app.getPackageManager();
		ComponentName component = intent.getComponent();
		if (component != null) {
			ResolveInfo info = pm.resolveActivity(intent, 0);
			if (info == null || !isStartable(app, info.activityInfo))
				throw new ActivityNotFoundException("Unable to find explicit activity class " + component.toShortString() +
				                                    "; have you declared this activity in your AndroidManifest.xml?");
			return info.activityInfo;
		}
		for (ResolveInfo info : pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY))
			if (isStartable(app, info.activityInfo))
				return info.activityInfo;
		throw new ActivityNotFoundException("No Activity found to handle " + intent);
	}

	private static boolean isStartable(ATLLoadedApp app, ActivityInfo info) {
		return info.packageName.equals(app.pkg.packageName) || ATLShell.PACKAGE.equals(info.packageName);
	}
}

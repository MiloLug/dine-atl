/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/app/Instrumentation.java at android-security-10.0.0_r75, Apache License 2.0;
 * see doc/AOSP.md.
 */
package android.app;

import android.annotation.Nullable;
import android.annotation.UnsupportedAppUsage;
import android.app.SearchManager;
import android.app.job.JobScheduler;
import android.atl.ATLInstallerUi;
import android.atl.ATLLoadedApp;
import android.atl.ATLLoadedAppManager;
import android.atl.ATLShell;
import android.bluetooth.BluetoothManager;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraManager;
import android.hardware.display.ColorDisplayManager;
import android.hardware.display.DisplayManager;
import android.hardware.input.InputManager;
import android.hardware.usb.UsbManager;
import android.location.LocationManager;
import android.media.AudioManager;
import android.media.MediaRouter;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.*;
import android.os.storage.StorageManager;
import android.telephony.TelephonyManager;
import android.util.Log;
import android.util.Slog;
import android.view.Display;
import android.view.LayoutInflater;
import android.view.WindowManager;
import android.view.WindowManagerImpl;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.CaptioningManager;
import android.view.inputmethod.InputMethodManager;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;

public final class ContextImpl extends Context {
	private static final int ATL_FLAG_NO_CODE = 0x00000001;
	private static final int ATL_FLAG_RESTRICTED = 0x00000002;
	private static final int ATL_FLAG_PROTECTED_STORAGE = 0x00000004;
	private final static String TAG = "ContextImpl";
	private final Resources resources;
	private final ATLLoadedApp atl_loaded_app;
	private final ATLLoadedApp process_app; // another than atl_loaded_app for a package context
	/**
	 * While not being part of the official Android API, some applications use it to reset/reload the theme in the context.
	 */
	@UnsupportedAppUsage
	private Resources.Theme mTheme;
	/**
	 * While not being part of the official Android API, some application use it to get the theme resource ID.
	 */
	@UnsupportedAppUsage
	private int mThemeResource;

	private final LayoutInflater layout_inflater = new LayoutInflater(this);
	private final JobScheduler job_scheduler = new JobScheduler(this);
	private final WindowManagerImpl window_manager = new WindowManagerImpl(this, null);

	private final int atl_flags;

	public ContextImpl(Resources resources, ATLLoadedApp loadedApp, Resources.Theme theme) {
		this(resources, loadedApp, loadedApp, 0, 0);
		getTheme().setTo(theme);
	}

	private ContextImpl(Resources resources, ATLLoadedApp loadedApp, ATLLoadedApp processApp, Resources.Theme theme, int flags) {
		this(resources, loadedApp, processApp, 0, flags);
		getTheme().setTo(theme);
	}

	public ContextImpl(Resources resources, ATLLoadedApp loadedApp, int themeResource) {
		this(resources, loadedApp, loadedApp, themeResource, 0);
	}

	/** processApp: the running app the context lives in (atl_process_app) */
	public ContextImpl(Resources resources, ATLLoadedApp loadedApp, ATLLoadedApp processApp, int themeResource) {
		this(resources, loadedApp, processApp, themeResource, 0);
	}

	private ContextImpl(Resources resources, ATLLoadedApp loadedApp, ATLLoadedApp processApp, int themeResource, int flags) {
		this.resources = resources;
		this.atl_loaded_app = loadedApp;
		this.process_app = processApp;
		mThemeResource = themeResource;
		this.atl_flags = flags;
	}

	@Override
	public Looper getMainLooper() {
		return process_app.main_looper;
	}

	@Override
	public ATLLoadedApp atl_process_app() {
		return process_app;
	}

	@Nullable
	private ATLLoadedApp atl_get_intent_target(Intent intent) {
		ATLLoadedApp targetApp;
		String targetPackage = intent.getComponent() != null ? intent.getComponent().getPackageName() : null;
		if (targetPackage != null || (targetPackage = intent.getPackage()) != null) {
			if (targetPackage.equals(this.atl_loaded_app.pkg.packageName)) {
				targetApp = this.atl_loaded_app;
			} else {
				targetApp = ATLLoadedAppManager.getAppFromPackageName(targetPackage);
			}
		} else {
			targetApp = this.atl_loaded_app;
		}
		return targetApp;
	}

	@Override
	public ApplicationInfo getApplicationInfo() {
		return atl_loaded_app.pkg.applicationInfo;
	}

	@Override
	public void setTheme(int resId) {
		mThemeResource = resId;
		if (mTheme != null) {
			mTheme.applyStyle(resId, true);
		}
	}

	@Override
	public boolean isRestricted() {
		return (this.atl_flags & ATL_FLAG_RESTRICTED) != 0;
	}

	@Override
	public boolean stopService(Intent intent) {
		ATLLoadedApp targetApp = this.atl_get_intent_target(intent);
		if (targetApp == null) {
			return false;
		}
		return targetApp.stopService(intent);
	}

	@Override
	public Resources.Theme getTheme() {
		if (mTheme == null) {
			mThemeResource = Resources.selectDefaultTheme(mThemeResource, getApplicationInfo().targetSdkVersion);
			mTheme = resources.newTheme();
			mTheme.applyStyle(mThemeResource, true);
		}
		return mTheme;
	}

	@Override
	public Object getSystemService(String name) {
		switch (name) {
			case "window":
				return window_manager;
			case "clipboard":
				return process_app.clipboardManager();
			case "sensor":
				return process_app.sensorManager();
			case "connectivity":
				return process_app.connectivityManager();
			case "keyguard":
				return new KeyguardManager();
			case "phone":
				return new TelephonyManager();
			case "audio":
				return new AudioManager();
			case "activity":
				return new ActivityManager(this);
			case "usb":
				return new UsbManager();
			case "vibrator":
				return process_app.vibrator();
			case "power":
				return new PowerManager();
			case "display":
				return new DisplayManager();
			case "media_router":
				return new MediaRouter();
			case "notification":
				return new NotificationManager(this);
			case "alarm":
				return new AlarmManager(this);
			case "input":
				return new InputManager();
			case "location":
				return new LocationManager(this);
			case "uimode":
				return new UiModeManager(this);
			case "input_method":
				return process_app.input_method;
			case "accessibility":
				return new AccessibilityManager();
			case "layout_inflater":
				return layout_inflater;
			case "wifi":
				return new WifiManager();
			case "bluetooth":
				return new BluetoothManager();
			case "jobscheduler":
				return job_scheduler;
			case "appops":
				return new AppOpsManager();
			case "user":
				return new UserManager();
			case "captioning":
				return new CaptioningManager();
			case "statusbar":
				return new StatusBarManager();
			case "camera":
				return new CameraManager();
			case "color_display":
				return new ColorDisplayManager();
			case "search":
				return new SearchManager();
			case "storage":
				return new StorageManager();
			case "batterymanager":
				return new BatteryManager();
			case "download":
				return new DownloadManager();
			default:
				Slog.e(TAG, "!!!!!!! getSystemService: case >" + name + "< is not implemented yet");
				return null;
		}
	}

	@Override
	public Object getSystemService(Class<?> serviceClass) throws InstantiationException, IllegalAccessException, InvocationTargetException {
		if (serviceClass == LayoutInflater.class)
			return layout_inflater;
		if (serviceClass == JobScheduler.class)
			return job_scheduler;
		if (serviceClass == WindowManager.class)
			return window_manager;
		if (serviceClass == InputMethodManager.class)
			return process_app.input_method;
		if (serviceClass == SensorManager.class)
			return getSystemService("sensor");
		if (serviceClass == Vibrator.class)
			return getSystemService("vibrator");
		if (serviceClass == ConnectivityManager.class)
			return getSystemService("connectivity");
		if (serviceClass == ClipboardManager.class)
			return getSystemService("clipboard");
		// services that take their Context
		if (serviceClass == ActivityManager.class)
			return getSystemService("activity");
		if (serviceClass == NotificationManager.class)
			return getSystemService("notification");
		if (serviceClass == AlarmManager.class)
			return getSystemService("alarm");
		if (serviceClass == LocationManager.class)
			return getSystemService("location");
		if (serviceClass == UiModeManager.class)
			return getSystemService("uimode");
		return serviceClass.getConstructors()[0].newInstance();
	}

	@Override
	public Resources getResources() {
		return resources;
	}

	@Override
	public ClassLoader getClassLoader() {
		if ((this.atl_flags & ATL_FLAG_NO_CODE) != 0) {
			return null;
		}
		return this.atl_loaded_app.class_loader;
	}

	public ComponentName startService(Intent intent) {
		// One way Messenger interface for GCM. Request per intent and response per Messenger.
		// Wrap the response part in a BroadcastReceiver for compatibility with our gcm_service
		if ("com.google.android.c2dm.intent.REGISTER".equals(intent.getAction()) && intent.getParcelableExtra("google.messenger") instanceof Messenger) {
			final Messenger messenger = (Messenger)intent.getParcelableExtra("google.messenger");
			this.registerReceiver(new BroadcastReceiver() {
				@Override
				public void onReceive(Context context, Intent resultIntent) {
					try {
						messenger.send(Message.obtain(null, 0, resultIntent));
					} catch (RemoteException e) {
						e.printStackTrace();
					}
				}
			}, new IntentFilter("com.google.android.c2dm.intent.REGISTRATION"));
		}
		ATLLoadedApp targetApp = this.atl_get_intent_target(intent);
		// Cloud Messaging (c2dm) intents always go to the host: delivering them to the in process gstub is pointless
		if (targetApp == null || (intent.getAction() != null && intent.getAction().startsWith("com.google.android.c2dm"))) {
			// another app's service, outside the VM: the host sends no ComponentName back
			if (intent.getPackage() != null)
				nativeStartExternalService(this, intent);
			return null;
		}
		return targetApp.startOrBindService(intent, null, process_app);
	}

	@Override
	public boolean bindService(Intent intent, ServiceConnection serviceConnection, int flags) {
		// Two way Messenger interface for GCM. Request and response are send over Messenger.
		// Wrap it on top of the old intent interface for compatibility with our gcm_service
		if ("com.google.android.c2dm.intent.REGISTER".equals(intent.getAction())) {
			// AOSP 10 bindServiceCommon: false when no app has the service
			if (!nativeStartsExternalServices())
				return false;
			Messenger requestMessenger = new Messenger(new Handler(getMainLooper()) {
				@Override
				public void handleMessage(Message requestMessage) {
					int request_id = requestMessage.arg1;
					Messenger responseMessenger = requestMessage.replyTo;
					registerReceiver(new BroadcastReceiver() {
						@Override
						public void onReceive(Context context, Intent responseIntent) {
							try {
								// map response Intent to Message
								Message responseMessage = Message.obtain(null, 0, request_id, 0);
								Bundle data = new Bundle();
								data.putBundle("data", responseIntent.getExtras());
								responseMessage.setData(data);
								responseMessenger.send(responseMessage);
							} catch (RemoteException e) {
								e.printStackTrace();
							}
						}
					}, new IntentFilter("com.google.android.c2dm.intent.REGISTRATION"));
					// map request Message to Intent
					Intent requestIntent = new Intent("com.google.android.c2dm.intent.REGISTER");
					requestIntent.setPackage("com.google.android.gms");
					requestIntent.putExtras(requestMessage.getData().getBundle("data"));
					nativeStartExternalService(ContextImpl.this, requestIntent);
				}
			});
			serviceConnection.onServiceConnected(intent.getComponent(), requestMessenger.getBinder());
			return true;
		}
		ATLLoadedApp targetApp = this.atl_get_intent_target(intent);
		if (targetApp == null) {
			return false;
		}
		return targetApp.startOrBindService(intent, serviceConnection, process_app) != null;
	}

	@Override
	public void startActivity(Intent intent) {
		Slog.i(TAG, "startActivity(" + intent + ") called");
		atlStartActivity(this, atl_loaded_app, process_app, process_app.getNativeWindow(), intent, null, -1);
	}

	/**
	 * startActivity and startActivityForResult (resultTo null for the former): the first entry resolution
	 * answers of the app's own or the host's (ATLShell); another package's waits for multi-app MA7.
	 */
	static void atlStartActivity(Context context, ATLLoadedApp app, ATLLoadedApp processApp, long nativeWindow, Intent intent,
	                             Activity resultTo, int requestCode) {
		final Activity answerTo = requestCode >= 0 ? resultTo : null; // as AOSP: a negative code asks for none
		if (ATLInstallerUi.startActivity(context, intent, answerTo, requestCode))
			return;
		if (Intent.ACTION_CHOOSER.equals(intent.getAction()))
			intent = (Intent)intent.getExtras().get(Intent.EXTRA_INTENT);
		if (intent.getComponent() == null && Intent.ACTION_SEND.equals(intent.getAction())) {
			legacyShare(context, intent);
			cancelResult(context, answerTo, requestCode);
			return;
		}
		ResolveInfo target = resolveStart(app, intent);
		if (target.activityInfo.packageName.equals(ATLShell.PACKAGE)) {
			ATLShell.start(context, processApp, target.activityInfo.name, intent);
			cancelResult(context, answerTo, requestCode);
			return;
		}
		final Intent started = intent.getComponent() != null ? intent
		    : new Intent(intent).setComponent(new ComponentName(target.activityInfo.packageName, target.activityInfo.name));
		final String className = target.activityInfo.targetActivity != null ? target.activityInfo.targetActivity : target.activityInfo.name;
		// posted: Android starts no activity inside the caller's call
		new Handler(context.getMainLooper()).post(new Runnable() {
			@Override
			public void run() {
				try {
					if (answerTo == null && (started.getFlags() & Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0) {
						boolean found = Activity.nativeResumeActivity(context, app.loadClass(className).asSubclass(Activity.class), started);
						if (found)
							return;
					}
					Activity activity = Activity.internalCreateActivity(app, processApp, className, nativeWindow, started);
					if (answerTo != null)
						activity.atlResultTo(answerTo, requestCode);
					Activity.nativeStartActivity(activity);
				} catch (Exception e) {
					e.printStackTrace();
				}
			}
		});
	}

	/* Copyright (C) 2006 The Android Open Source Project: Instrumentation.checkStartActivityResult's
	 * messages for START_CLASS_NOT_FOUND and START_INTENT_NOT_RESOLVED */
	private static ResolveInfo resolveStart(ATLLoadedApp app, Intent intent) {
		PackageManager pm = app.getPackageManager();
		if (intent.getComponent() != null) {
			ResolveInfo info = pm.resolveActivity(intent, 0);
			if (info == null)
				throw new ActivityNotFoundException("Unable to find explicit activity class " + intent.getComponent().toShortString()
				                                    + "; have you declared this activity in your AndroidManifest.xml?");
			return info;
		}
		for (ResolveInfo info : pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)) {
			String pkg = info.activityInfo.packageName;
			if (pkg.equals(app.pkg.packageName) || pkg.equals(ATLShell.PACKAGE))
				return info;
		}
		throw new ActivityNotFoundException("No Activity found to handle " + intent);
	}

	// an activity of another task ends the wait for its result at once, as AOSP's ActivityStarter does
	private static void cancelResult(Context context, Activity resultTo, int requestCode) {
		if (resultTo != null)
			new Handler(context.getMainLooper()).post(() -> resultTo.dispatchActivityResult(requestCode, Activity.RESULT_CANCELED, null));
	}

	// the gtk build's share dialog; headless and iOS throw UnsatisfiedLinkError
	private static void legacyShare(Context context, Intent intent) {
		Slog.i(TAG, "sharing intent via composeMail: " + intent);
		String text = intent.getStringExtra("android.intent.extra.TEXT");
		ParcelFileDescriptor fd = null;
		if (intent.hasExtra(Intent.EXTRA_STREAM)) {
			try {
				fd = context.getContentResolver().openFileDescriptor((Uri)intent.getParcelableExtra(Intent.EXTRA_STREAM), "r");
			} catch (FileNotFoundException e) {
				e.printStackTrace();
			}
		}
		final ParcelFileDescriptor fd_final = fd;
		Runnable runnable = new Runnable() {
			@Override
			public void run() {
				nativeShareFile(text, fd_final != null ? fd_final.getFd() : -1);
				if (fd_final != null) {
					try {
						fd_final.close();
					} catch (IOException e) {
						e.printStackTrace();
					}
				}
			}
		};
		if (Looper.myLooper() == context.getMainLooper()) {
			runnable.run();
		} else {
			new Handler(context.getMainLooper()).post(runnable);
		}
	}

	@Override
	public Context createPackageContext(String packageName, int flags) throws PackageManager.NameNotFoundException {
		if (packageName.equals(atl_loaded_app.pkg.packageName)) {
			return this;
		}
		if (packageName.equals("android")) {
			// Shortcut for system application
			ATLLoadedApp system = ATLLoadedApp.getSystemApplication();
			return new ContextImpl(Resources.getSystem(), system, process_app,
			                       Resources.selectDefaultTheme(0, Build.VERSION.SDK_INT));
		}
		ATLLoadedApp loadedApplication = ATLLoadedAppManager.getAppFromPackageName(packageName);
		if (loadedApplication != null) {
			int atl_flags = 0;
			if ((flags & Context.CONTEXT_INCLUDE_CODE) == 0) {
				atl_flags |= ATL_FLAG_NO_CODE;
			}
			if ((flags & Context.CONTEXT_RESTRICTED) != 0) {
				atl_flags |= ATL_FLAG_RESTRICTED;
			}
			return new ContextImpl(loadedApplication.createDefaultResources(), loadedApplication, process_app,
			                       loadedApplication.pkg.applicationInfo.theme, atl_flags);
		}
		throw new PackageManager.NameNotFoundException(packageName);
	}

	@Override
	public Context createConfigurationContext(Configuration config_override) {
		Configuration config = new Configuration();
		config.setTo(getResources().getConfiguration());
		if (config_override != null)
			config.updateFrom(config_override);
		return new ContextImpl(this.atl_loaded_app.createResources(null, config), this.atl_loaded_app, process_app, getTheme(), 0);
	}

	@Override
	public Context createDisplayContext(Display display) {
		return new ContextImpl(getResources(), this.atl_loaded_app, process_app, getTheme(), this.atl_flags);
	}

	@Override
	public boolean isDeviceProtectedStorage() {
		return (this.atl_flags & ATL_FLAG_PROTECTED_STORAGE) != 0;
	}

	@Override
	public Context createDeviceProtectedStorageContext() {
		return new ContextImpl(getResources(), this.atl_loaded_app, process_app, getTheme(),
		                       this.atl_flags | ATL_FLAG_PROTECTED_STORAGE);
	}

	@Override
	public int getThemeResId() {
		return mThemeResource;
	}

	@Override
	public ATLLoadedApp get_atl_loaded_app() {
		return atl_loaded_app;
	}
}

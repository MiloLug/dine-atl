/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/app/Activity.java and core/java/android/app/ActivityThread.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md.
 */
package android.app;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UnsupportedAppUsage;
import android.atl.ATLLoadedApp;
import android.atl.ATLPermissions;
import android.atl.ATLShell;
import android.content.ActivityNotFoundException;
import android.content.ComponentCallbacks2;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageParser;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.database.Cursor;
import android.graphics.drawable.Drawable;
import android.media.session.MediaController;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.os.PersistableBundle;
import android.util.ArrayMap;
import android.util.AttributeSet;
import android.util.Log;
import android.util.SparseArray;
import android.util.SuperNotCalledException;
import android.view.ActionMode;
import android.view.ContextMenu;
import android.view.ContextThemeWrapper;
import android.view.Display;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.function.Consumer;

/*
 * src/shared/activity.c drives the lifecycle: the atl* methods, onPostCreate, onRestart and
 * onNewIntent are its calls, and it reads finishing after each. It passes null Bundles, calls
 * onPostCreate before the first start, and calls onRestart and onPostCreate past any check here.
 */
public class Activity extends ContextThemeWrapper
    implements Window.Callback, KeyEvent.Callback, LayoutInflater.Factory2, View.OnCreateContextMenuListener, ComponentCallbacks2 {
	private static final String TAG = "Activity";

	public static final int RESULT_CANCELED = 0;
	public static final int RESULT_OK = -1;
	public static final int RESULT_FIRST_USER = 1;

	public static final int DEFAULT_KEYS_DISABLE = 0;
	public static final int DEFAULT_KEYS_DIALER = 1;
	public static final int DEFAULT_KEYS_SHORTCUT = 2;
	public static final int DEFAULT_KEYS_SEARCH_LOCAL = 3;
	public static final int DEFAULT_KEYS_SEARCH_GLOBAL = 4;

	protected static final int[] FOCUSED_STATE_SET = {com.android.internal.R.attr.state_focused};

	static final String FRAGMENTS_TAG = "android:fragments";

	// native code gets or sets these six by name; an app's subclass may have fields of the same names
	private Window window;
	private int lifecycle;
	private volatile boolean finishing;
	private boolean soft_forward;
	private volatile boolean destroyed;
	public Intent intent;

	// made at attach: an activity may be created on a thread without a Looper
	Handler mHandler;
	FragmentController mFragments;

	private boolean created;
	private boolean mCalled;
	private boolean mResumed;
	private int themeResId;
	private boolean mStopped;
	private boolean mChangingConfigurations;

	private CharSequence mTitle;
	private int mTitleColor;
	private boolean mTitleReady;
	private ActionBar mActionBar;
	private MenuInflater mMenuInflater;
	private boolean window_focused;
	private int requested_orientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
	private boolean orientation_requested;
	private int volume_stream = Integer.MIN_VALUE; // AudioManager.USE_DEFAULT_STREAM_TYPE
	private MediaController media_controller;
	private boolean immersive;

	private final ArrayList<Application.ActivityLifecycleCallbacks> mActivityLifecycleCallbacks = new ArrayList<>();

	private int mResultCode = RESULT_CANCELED; // guarded by this
	private Intent mResultData;                // guarded by this
	private Activity result_to;
	private int result_request = -1;
	private final ArrayList<Result> results = new ArrayList<>(); // guarded by itself
	private ArrayList<Activity> started_for_result = new ArrayList<>(); // guarded by itself; recreate() hands it on
	private FragmentRequests fragment_requests = new FragmentRequests();
	private boolean mHasCurrentPermissionsRequest;

	private volatile boolean recreating; // finishing is set too
	private volatile Activity recreated_as;
	private Bundle saved_state; // of the last stop, until the next resume
	private Bundle restored_state;
	private NonConfigurationInstances mLastNonConfigurationInstances;

	private SparseArray<ManagedDialog> mManagedDialogs;
	private final ArrayList<ManagedCursor> mManagedCursors = new ArrayList<>(); // guarded by itself

	private static final class Result {
		final int request_code, result_code;
		final Intent data;

		Result(int requestCode, int resultCode, Intent data) {
			this.request_code = requestCode;
			this.result_code = resultCode;
			this.data = data;
		}
	}

	/* What a fragment starts goes out under a request code of its own: the start path carries an int only. */
	private static final class FragmentRequests {
		private static final class Request {
			final String who;
			final int code;

			Request(String who, int code) {
				this.who = who;
				this.code = code;
			}
		}

		private final SparseArray<Request> requests = new SparseArray<>();
		private int next = Integer.MAX_VALUE;

		synchronized int add(String who, int code) {
			requests.put(next, new Request(who, code));
			return next--;
		}

		synchronized Request take(int code) {
			Request request = requests.get(code);
			requests.remove(code);
			return request;
		}
	}

	private static final class NonConfigurationInstances {
		Object activity;
		FragmentManagerNonConfig fragments;
		ArrayMap<String, LoaderManager> loaders;
	}

	private static final class ManagedDialog {
		Dialog mDialog;
		Bundle mArgs;
	}

	private static final class ManagedCursor {
		final Cursor mCursor;
		boolean mReleased;

		ManagedCursor(Cursor cursor) {
			mCursor = cursor;
		}
	}

	public Activity() {
		super(null);
	}

	/** Made and attached, not started; nativeStartActivity starts it. */
	public static Activity internalCreateActivity(ATLLoadedApp app, ATLLoadedApp processApp, String className, long nativeWindow, Intent intent) throws ReflectiveOperationException {
		Activity activity = app.createActivity(className, intent, processApp);
		activity.window.set_native_window(nativeWindow);
		return activity;
	}

	/** The app's first activity, for startup.c; className null: the launcher's, or the one that views uri. */
	private static Activity createMainActivity(ATLLoadedApp app, String className, long nativeWindow, String uri) throws ReflectiveOperationException {
		Intent intent = uri != null ? new Intent(Intent.ACTION_VIEW, Uri.parse(uri)) : new Intent();
		className = className != null ? className.replace('/', '.') : mainActivity(app.pkg, intent.getData());
		if (className == null)
			throw new ActivityNotFoundException("No activity of " + app.pkg.packageName + " to start" + (uri != null ? " for " + uri : ""));
		intent.setComponent(new ComponentName(app.pkg.packageName, className));
		return internalCreateActivity(app, app, className, nativeWindow, intent);
	}

	private static String mainActivity(PackageParser.Package pkg, Uri uri) {
		for (PackageParser.Activity activity : pkg.activities) {
			if (!activity.info.enabled)
				continue;
			for (PackageParser.ActivityIntentInfo filter : activity.intents) {
				boolean matches = uri != null
				    ? filter.hasDataScheme(uri.getScheme()) && filter.hasCategory(Intent.CATEGORY_DEFAULT)
				    : filter.hasAction(Intent.ACTION_MAIN) && filter.hasCategory(Intent.CATEGORY_LAUNCHER);
				if (matches)
					return activity.info.targetActivity != null ? activity.info.targetActivity : activity.className;
			}
		}
		return null;
	}

	@Override
	public void atl_attach_base_context(Context base) {
		mHandler = new Handler(base.getMainLooper());
		mFragments = FragmentController.createController(new HostCallbacks());
		super.atl_attach_base_context(base);
		mFragments.attachHost(null /*parent*/);
		window = new Window(this, this);
		getLayoutInflater().setPrivateFactory(this);
	}

	/** AOSP's title at attach: no onTitleChanged. */
	public void atlAttachTitle(CharSequence title) {
		mTitle = title;
	}

	/** Its result goes to the caller under that request code. */
	final void atlResultTo(Activity caller, int requestCode) {
		result_to = caller;
		result_request = requestCode;
		synchronized (caller.started_for_result) {
			caller.started_for_result.add(this);
		}
	}

	/** A start or relaunch in the context's app is posted, or (false) its message runs: no activity below comes to the front between. */
	static native void nativeStartPosted(Context context, boolean posted);

	public static native void nativeStartActivity(Activity activity);

	/** False when the context's app has no activity of exactly that class. */
	public static native boolean nativeResumeActivity(Context context, Class<? extends Activity> activityClass, Intent intent);

	private native void nativeFinish();

	/** Posts a check that ends the app when no activity is left. */
	private native void nativeEndIfEmpty();

	/** The move itself is a later main-thread message; false when the host refuses. */
	private native boolean nativeMoveTaskToBack();

	/** Native code calls onNewIntent directly: AOSP lifts the ban on commits after a saved state before it. */
	static void atlStateNotSaved(ATLLoadedApp processApp, Class<? extends Activity> activityClass) {
		for (Activity activity : processApp.activities())
			if (activity.getClass() == activityClass)
				activity.toFront();
	}

	/** What the last stop saved is outdated from here on; fragment commits are allowed again. */
	private void stateNotSaved() {
		saved_state = null;
		mFragments.noteStateNotSaved();
	}

	private void toFront() {
		onStateNotSaved();
		stateNotSaved();
	}

	/* Copyright (C) 2006 The Android Open Source Project: the perform methods, with ActivityThread's checks and saves */
	final void atlPerformCreate(Bundle icicle) {
		atl_process_app().activityCreated(this);
		if (icicle == null)
			icicle = restored_state;
		if (icicle != null)
			icicle.setClassLoader(getClassLoader());
		final Bundle state = icicle;
		callbacksFirst(false, callback -> callback.onActivityPreCreated(this, state));
		mCalled = false;
		onCreate(state);
		checkCalled("onCreate");
		created = true;
		mFragments.dispatchActivityCreated();
		callbacksLast(false, callback -> callback.onActivityPostCreated(this, state));
	}

	private void atlPerformStart() {
		callbacksFirst(false, callback -> callback.onActivityPreStarted(this));
		if (mStopped) {
			mStopped = false;
			requeryManagedCursors();
		}
		stateNotSaved();
		mFragments.execPendingActions();
		mCalled = false;
		onStart();
		checkCalled("onStart");
		mFragments.dispatchStart();
		mFragments.reportLoaderStart();
		callbacksLast(false, callback -> callback.onActivityPostStarted(this));
		Bundle state = restored_state;
		restored_state = null;
		if (state != null && !finishing) {
			onRestoreInstanceState(state);
			deliverResults(); // held back, so that the restore doesn't undo them
		}
	}

	/** Fragments resume here and not in the post resume, which activity.c skips for a finish() in onResume. */
	private void atlPerformResume() {
		callbacksFirst(false, callback -> callback.onActivityPreResumed(this));
		mFragments.execPendingActions();
		mLastNonConfigurationInstances = null;
		saved_state = null;
		mResumed = true;
		mCalled = false;
		onResume();
		checkCalled("onResume");
		mFragments.dispatchResume();
		mFragments.execPendingActions();
	}

	private void atlPerformPostResume() {
		mCalled = false;
		onPostResume();
		checkCalled("onPostResume");
		callbacksLast(false, callback -> callback.onActivityPostResumed(this));
		ATLPermissions.review(this);
	}

	/** @hide */
	public final boolean isResumed() {
		return mResumed;
	}

	@Override
	public void setTheme(int resid) {
		if (resid != 0) // getTheme() asks for 0 when the app set none
			themeResId = resid;
		super.setTheme(resid);
	}

	@Override
	public int getThemeResId() {
		return themeResId != 0 ? themeResId : super.getThemeResId();
	}

	private void atlPerformPause() {
		callbacksFirst(true, callback -> callback.onActivityPrePaused(this));
		mFragments.dispatchPause();
		mCalled = false;
		onPause();
		mResumed = false;
		checkCalled("onPause");
		callbacksLast(true, callback -> callback.onActivityPostPaused(this));
	}

	private void atlPerformStop() {
		boolean save_first = getApplicationInfo().targetSdkVersion < Build.VERSION_CODES.P;
		if (save_first)
			saveState();
		mFragments.doLoaderStop(mChangingConfigurations /*retain*/);
		callbacksFirst(true, callback -> callback.onActivityPreStopped(this));
		mFragments.dispatchStop();
		mCalled = false;
		onStop();
		checkCalled("onStop");
		deactivateManagedCursors();
		mStopped = true;
		callbacksLast(true, callback -> callback.onActivityPostStopped(this));
		if (!save_first)
			saveState();
	}

	private void atlPerformDestroy() {
		if (recreating) {
			saveState(); // not saved yet when it never started
			mLastNonConfigurationInstances = retainNonConfigurationInstances();
		}
		callbacksFirst(true, callback -> callback.onActivityPreDestroyed(this));
		destroyed = true;
		mFragments.dispatchDestroy();
		mCalled = false;
		onDestroy();
		checkCalled("onDestroy");
		mFragments.doLoaderDestroy();
		callbacksLast(true, callback -> callback.onActivityPostDestroyed(this));
		atl_process_app().activityDestroyed(this);
	}

	/** ATL's own activities are let off: the keyboard viewer's onCreate calls no super. */
	private void checkCalled(String method) {
		if (!mCalled && getClass().getClassLoader() != Activity.class.getClassLoader())
			throw new SuperNotCalledException("Activity " + getComponentName().toShortString() + " did not call through to super." + method + "()");
	}

	private void saveState() {
		if (saved_state != null || (finishing && !recreating))
			return;
		final Bundle state = new Bundle();
		callbacksFirst(true, callback -> callback.onActivityPreSaveInstanceState(this, state));
		onSaveInstanceState(state);
		callbacksLast(true, callback -> callback.onActivityPostSaveInstanceState(this, state));
		saved_state = state;
	}

	private NonConfigurationInstances retainNonConfigurationInstances() {
		NonConfigurationInstances nci = new NonConfigurationInstances();
		nci.activity = onRetainNonConfigurationInstance();
		nci.fragments = mFragments.retainNestedNonConfig();
		// as AOSP: started and stopped again so that loaders already destroyed get cleaned up
		mFragments.doLoaderStart();
		mFragments.doLoaderStop(true);
		nci.loaders = mFragments.retainLoaderNonConfig();
		return nci;
	}

	private void atlWindowFocusChanged(boolean hasFocus) {
		if (window_focused == hasFocus)
			return;
		window_focused = hasFocus;
		ATLLoadedApp app = atl_process_app();
		if (hasFocus) {
			app.focused_activity = this;
			onWindowFocusChanged(true);
			window.atlSoftInputState(soft_forward);
		} else {
			if (app.focused_activity == this)
				app.focused_activity = null;
			onWindowFocusChanged(false);
		}
	}

	/** The application's callbacks, then the activity's; reversed: the activity's last to first, as on the way down. */
	private void callbacksFirst(boolean reversed, Consumer<Application.ActivityLifecycleCallbacks> call) {
		run(getApplication().collectActivityLifecycleCallbacks(), false, call);
		run(collectActivityLifecycleCallbacks(), reversed, call);
	}

	private void callbacksLast(boolean reversed, Consumer<Application.ActivityLifecycleCallbacks> call) {
		run(collectActivityLifecycleCallbacks(), reversed, call);
		run(getApplication().collectActivityLifecycleCallbacks(), false, call);
	}

	private static void run(Application.ActivityLifecycleCallbacks[] callbacks, boolean reversed, Consumer<Application.ActivityLifecycleCallbacks> call) {
		if (callbacks == null)
			return;
		for (int i = 0; i < callbacks.length; i++)
			call.accept(callbacks[reversed ? callbacks.length - 1 - i : i]);
	}

	private Application.ActivityLifecycleCallbacks[] collectActivityLifecycleCallbacks() {
		synchronized (mActivityLifecycleCallbacks) {
			return mActivityLifecycleCallbacks.toArray(new Application.ActivityLifecycleCallbacks[0]);
		}
	}

	public void registerActivityLifecycleCallbacks(@NonNull Application.ActivityLifecycleCallbacks callback) {
		synchronized (mActivityLifecycleCallbacks) {
			mActivityLifecycleCallbacks.add(callback);
		}
	}

	public void unregisterActivityLifecycleCallbacks(@NonNull Application.ActivityLifecycleCallbacks callback) {
		synchronized (mActivityLifecycleCallbacks) {
			mActivityLifecycleCallbacks.remove(callback);
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project: from here on, unless a method says otherwise */
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		if (mLastNonConfigurationInstances != null)
			mFragments.restoreLoaderNonConfig(mLastNonConfigurationInstances.loaders);
		if (savedInstanceState != null) {
			Parcelable p = savedInstanceState.getParcelable(FRAGMENTS_TAG);
			mFragments.restoreAllState(p, mLastNonConfigurationInstances != null ? mLastNonConfigurationInstances.fragments : null);
		}
		mFragments.dispatchCreate();
		callbacksFirst(false, callback -> callback.onActivityCreated(this, savedInstanceState));
		mCalled = true;
	}

	public void onCreate(@Nullable Bundle savedInstanceState, @Nullable PersistableBundle persistentState) {
		onCreate(savedInstanceState);
	}

	protected void onRestoreInstanceState(@NonNull Bundle savedInstanceState) {
	}

	public void onRestoreInstanceState(@Nullable Bundle savedInstanceState, @Nullable PersistableBundle persistentState) {
		if (savedInstanceState != null)
			onRestoreInstanceState(savedInstanceState);
	}

	protected void onPostCreate(@Nullable Bundle savedInstanceState) {
		mTitleReady = true;
		onTitleChanged(getTitle(), getTitleColor());
		mCalled = true;
	}

	public void onPostCreate(@Nullable Bundle savedInstanceState, @Nullable PersistableBundle persistentState) {
		onPostCreate(savedInstanceState);
	}

	protected void onStart() {
		mCalled = true;
		mFragments.doLoaderStart();
		callbacksFirst(false, callback -> callback.onActivityStarted(this));
	}

	protected void onRestart() {
		mCalled = true;
	}

	public void onStateNotSaved() {
	}

	protected void onResume() {
		Log.i(TAG, "- onResume - yay!"); // test rows wait for it
		callbacksFirst(false, callback -> callback.onActivityResumed(this));
		mCalled = true;
	}

	protected void onPostResume() {
		mCalled = true;
	}

	public void onTopResumedActivityChanged(boolean isTopResumedActivity) {
	}

	protected void onNewIntent(Intent intent) {
	}

	protected void onSaveInstanceState(@NonNull Bundle outState) {
		Parcelable p = mFragments.saveAllState();
		if (p != null)
			outState.putParcelable(FRAGMENTS_TAG, p);
		callbacksLast(true, callback -> callback.onActivitySaveInstanceState(this, outState));
	}

	public void onSaveInstanceState(@NonNull Bundle outState, @NonNull PersistableBundle outPersistentState) {
		onSaveInstanceState(outState);
	}

	protected void onPause() {
		callbacksLast(true, callback -> callback.onActivityPaused(this));
		mCalled = true;
	}

	protected void onUserLeaveHint() {
	}

	@Nullable
	public CharSequence onCreateDescription() {
		return null;
	}

	public void onProvideAssistData(Bundle data) {
	}

	protected void onStop() {
		Log.i(TAG, "- onStop - yay!"); // test rows wait for it
		callbacksLast(true, callback -> callback.onActivityStopped(this));
		mCalled = true;
	}

	protected void onDestroy() {
		mCalled = true;
		if (mManagedDialogs != null) {
			for (int i = 0; i < mManagedDialogs.size(); i++) {
				ManagedDialog md = mManagedDialogs.valueAt(i);
				if (md.mDialog.isShowing())
					md.mDialog.dismiss();
			}
			mManagedDialogs = null;
		}
		synchronized (mManagedCursors) {
			for (ManagedCursor c : mManagedCursors)
				c.mCursor.close();
			mManagedCursors.clear();
		}
		if (mActionBar != null)
			mActionBar.onDestroy();
		callbacksLast(true, callback -> callback.onActivityDestroyed(this));
	}

	public void onConfigurationChanged(@NonNull Configuration newConfig) {
		mCalled = true;
		mFragments.dispatchConfigurationChanged(newConfig);
		if (mActionBar != null)
			mActionBar.onConfigurationChanged(newConfig);
	}

	public void onLowMemory() {
		mCalled = true;
		mFragments.dispatchLowMemory();
	}

	public void onTrimMemory(int level) {
		mCalled = true;
		mFragments.dispatchTrimMemory(level);
	}

	public void onMultiWindowModeChanged(boolean isInMultiWindowMode, Configuration newConfig) {
		onMultiWindowModeChanged(isInMultiWindowMode);
	}

	public void onMultiWindowModeChanged(boolean isInMultiWindowMode) {
	}

	public native boolean isInMultiWindowMode();

	public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
		onPictureInPictureModeChanged(isInPictureInPictureMode);
	}

	public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode) {
	}

	public boolean isInPictureInPictureMode() {
		return false;
	}

	public void enterPictureInPictureMode() {
	}

	public int getMaxNumPictureInPictureActions() {
		return 0;
	}

	public void reportFullyDrawn() {
	}

	public Intent getIntent() {
		return intent;
	}

	public void setIntent(Intent newIntent) {
		intent = newIntent;
	}

	public final Application getApplication() {
		return get_atl_loaded_app().getApplication();
	}

	public final boolean isChild() {
		return false;
	}

	public final Activity getParent() {
		return null;
	}

	/** The class, also when an alias started it. */
	public ComponentName getComponentName() {
		return new ComponentName(getPackageName(), getClass().getName());
	}

	@NonNull
	public String getLocalClassName() {
		final String pkg = getPackageName();
		final String cls = getClass().getName();
		int packageLen = pkg.length();
		if (!cls.startsWith(pkg) || cls.length() <= packageLen || cls.charAt(packageLen) != '.')
			return cls;
		return cls.substring(packageLen + 1);
	}

	public SharedPreferences getPreferences(int mode) {
		return getSharedPreferences(getLocalClassName(), mode);
	}

	@Nullable
	public String getCallingPackage() {
		return result_to != null ? result_to.getPackageName() : null;
	}

	@Nullable
	public ComponentName getCallingActivity() {
		return result_to != null ? result_to.getComponentName() : null;
	}

	@Nullable
	public Uri getReferrer() {
		Intent intent = getIntent();
		if (intent == null)
			return null;
		Uri referrer = (Uri)intent.getParcelableExtra(Intent.EXTRA_REFERRER);
		if (referrer != null)
			return referrer;
		String referrerName = intent.getStringExtra(Intent.EXTRA_REFERRER_NAME);
		return referrerName != null ? Uri.parse(referrerName) : null;
	}

	public Uri onProvideReferrer() {
		return null;
	}

	/** One task per app. */
	public int getTaskId() {
		return 1;
	}

	/** True also for the root while it is being created. */
	public native boolean isTaskRoot();

	public boolean moveTaskToBack(boolean nonRoot) {
		return (nonRoot || isTaskRoot()) && nativeMoveTaskToBack();
	}

	public boolean isFinishing() {
		return finishing;
	}

	public boolean isDestroyed() {
		return destroyed;
	}

	public boolean isChangingConfigurations() {
		return mChangingConfigurations;
	}

	public int getChangingConfigurations() {
		return 0;
	}

	@Nullable
	public Object getLastNonConfigurationInstance() {
		return mLastNonConfigurationInstances != null ? mLastNonConfigurationInstances.activity : null;
	}

	public Object onRetainNonConfigurationInstance() {
		return null;
	}

	/** Kept for the app to read back; nothing rotates. */
	public void setRequestedOrientation(int requestedOrientation) {
		requested_orientation = requestedOrientation;
		orientation_requested = true;
	}

	public int getRequestedOrientation() {
		if (!orientation_requested) {
			for (PackageParser.Activity activity : get_atl_loaded_app().pkg.activities)
				if (activity.info.targetActivity == null && activity.className.equals(getClass().getName()))
					return activity.info.screenOrientation;
		}
		return requested_orientation;
	}

	public final void setVolumeControlStream(int streamType) {
		volume_stream = streamType;
	}

	public final int getVolumeControlStream() {
		return volume_stream;
	}

	public final void setMediaController(MediaController controller) {
		media_controller = controller;
	}

	public final MediaController getMediaController() {
		return media_controller;
	}

	public boolean isImmersive() {
		return immersive;
	}

	public void setImmersive(boolean i) {
		immersive = i;
	}

	public final void runOnUiThread(Runnable action) {
		if (Looper.myLooper() != getMainLooper())
			mHandler.post(action);
		else
			action.run();
	}

	public Window getWindow() {
		return window;
	}

	public WindowManager getWindowManager() {
		return window.getWindowManager();
	}

	public Display getDisplay() {
		return getWindowManager().getDefaultDisplay();
	}

	@Override
	public Object getSystemService(String name) {
		if (WINDOW_SERVICE.equals(name))
			return getWindowManager();
		return super.getSystemService(name);
	}

	@Override
	public Object getSystemService(Class<?> serviceClass) throws InstantiationException, IllegalAccessException, InvocationTargetException {
		if (serviceClass == WindowManager.class)
			return getWindowManager();
		return super.getSystemService(serviceClass);
	}

	@NonNull
	public LayoutInflater getLayoutInflater() {
		return (LayoutInflater)getSystemService(LAYOUT_INFLATER_SERVICE);
	}

	@NonNull
	public MenuInflater getMenuInflater() {
		if (mMenuInflater == null) {
			ActionBar bar = getActionBar();
			mMenuInflater = bar != null ? new MenuInflater(bar.getThemedContext(), this) : new MenuInflater(this);
		}
		return mMenuInflater;
	}

	/** The decor is the content frame: the layout goes straight into it, a merge's children included. */
	public void setContentView(int layoutResID) {
		window.setContentView(new View(this)); // the decor's theme and background, which come first
		ViewGroup content = (ViewGroup)window.getDecorView();
		content.removeAllViews();
		getLayoutInflater().inflate(layoutResID, content);
		contentChanged();
	}

	public void setContentView(View view) {
		setContentView(view, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
	}

	public void setContentView(View view, ViewGroup.LayoutParams params) {
		view.setLayoutParams(params);
		window.setContentView(view);
		contentChanged();
	}

	public void addContentView(View view, ViewGroup.LayoutParams params) {
		ViewGroup content = (ViewGroup)window.getDecorView();
		if (content.getChildCount() == 0) {
			setContentView(view, params);
			return;
		}
		content.addView(view, params);
		contentChanged();
	}

	private void contentChanged() {
		Window.Callback callback = window.getCallback();
		if (callback != null && !destroyed)
			callback.onContentChanged();
		getActionBar();
	}

	public void onContentChanged() {
	}

	@SuppressWarnings("unchecked")
	@Nullable
	public <T extends View> T findViewById(int id) {
		return (T)window.findViewById(id);
	}

	@NonNull
	public final <T extends View> T requireViewById(int id) {
		T view = findViewById(id);
		if (view == null)
			throw new IllegalArgumentException("ID does not reference a View inside this Activity");
		return view;
	}

	@Nullable
	public View getCurrentFocus() {
		return window != null ? window.getCurrentFocus() : null;
	}

	public boolean hasWindowFocus() {
		return window_focused;
	}

	public void onWindowFocusChanged(boolean hasFocus) {
		Log.i(TAG, "onWindowFocusChanged hasFocus: " + hasFocus); // test rows wait for it
	}

	public void onWindowAttributesChanged(WindowManager.LayoutParams params) {
	}

	public void onAttachedToWindow() {
	}

	public void onDetachedFromWindow() {
	}

	public void onUserInteraction() {
	}

	public void setFinishOnTouchOutside(boolean finish) {
		window.setCloseOnTouchOutside(finish);
	}

	public void setVisible(boolean visible) {
		window.getDecorView().setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
	}

	public final boolean requestWindowFeature(int featureId) {
		return window.requestFeature(featureId);
	}

	public final void setFeatureDrawableResource(int featureId, int resId) {
	}

	public final void setFeatureDrawableUri(int featureId, Uri uri) {
	}

	public final void setFeatureDrawable(int featureId, Drawable drawable) {
	}

	public final void setFeatureDrawableAlpha(int featureId, int alpha) {
	}

	public final void setProgressBarVisibility(boolean visible) {
	}

	public final void setProgressBarIndeterminateVisibility(boolean visible) {
	}

	public final void setProgressBarIndeterminate(boolean indeterminate) {
	}

	public final void setProgress(int progress) {
	}

	public final void setSecondaryProgress(int secondaryProgress) {
	}

	public void takeKeyEvents(boolean get) {
	}

	public void setTitle(CharSequence title) {
		mTitle = title;
		onTitleChanged(title, mTitleColor);
	}

	public void setTitle(int titleId) {
		setTitle(getText(titleId));
	}

	public void setTitleColor(int textColor) {
		mTitleColor = textColor;
		onTitleChanged(mTitle, textColor);
	}

	public final CharSequence getTitle() {
		return mTitle;
	}

	public final int getTitleColor() {
		return mTitleColor;
	}

	protected void onTitleChanged(CharSequence title, int color) {
		if (mTitleReady) {
			window.setTitle(title);
			if (mActionBar != null)
				mActionBar.setWindowTitle(title);
		}
	}

	protected void onChildTitleChanged(Activity childActivity, CharSequence title) {
	}

	@Nullable
	public ActionBar getActionBar() {
		window.getDecorView(); // applies the theme's window features
		if (mActionBar == null && window.hasFeature(Window.FEATURE_ACTION_BAR))
			mActionBar = new ATLActionBar(this);
		return mActionBar;
	}

	public void setTaskDescription(ActivityManager.TaskDescription taskDescription) {
	}

	public void overridePendingTransition(int enterAnim, int exitAnim) {
	}

	public void postponeEnterTransition() {
	}

	public void startPostponedEnterTransition() {
	}

	public void setEnterSharedElementCallback(SharedElementCallback callback) {
	}

	public void setExitSharedElementCallback(SharedElementCallback callback) {
	}

	public boolean isActivityTransitionRunning() {
		return false;
	}

	public void onEnterAnimationComplete() {
	}

	public void setDisablePreviewScreenshots(boolean disable) {
	}

	public void setShowWhenLocked(boolean showWhenLocked) {
	}

	public void setInheritShowWhenLocked(boolean inheritShowWhenLocked) {
	}

	public void setTurnScreenOn(boolean turnScreenOn) {
	}

	public void startLockTask() {
	}

	public void stopLockTask() {
	}

	public final void setDefaultKeyMode(int mode) {
		if (mode < DEFAULT_KEYS_DISABLE || mode > DEFAULT_KEYS_SEARCH_GLOBAL)
			throw new IllegalArgumentException();
	}

	public boolean dispatchKeyEvent(KeyEvent event) {
		onUserInteraction();
		if (event.getKeyCode() == KeyEvent.KEYCODE_MENU && mActionBar != null && mActionBar.onMenuKeyEvent(event))
			return true;
		if (window.superDispatchKeyEvent(event))
			return true;
		return event.dispatch(this, window.getDecorView().getKeyDispatcherState(), this);
	}

	public boolean dispatchKeyShortcutEvent(KeyEvent event) {
		onUserInteraction();
		return onKeyShortcut(event.getKeyCode(), event);
	}

	public boolean dispatchTouchEvent(MotionEvent ev) {
		if (ev.getAction() == MotionEvent.ACTION_DOWN)
			onUserInteraction();
		if (window.superDispatchTouchEvent(ev))
			return true;
		return onTouchEvent(ev);
	}

	public boolean dispatchTrackballEvent(MotionEvent ev) {
		onUserInteraction();
		return onTrackballEvent(ev);
	}

	public boolean dispatchGenericMotionEvent(MotionEvent ev) {
		onUserInteraction();
		if (window.getDecorView().dispatchGenericMotionEvent(ev))
			return true;
		return onGenericMotionEvent(ev);
	}

	public boolean onKeyDown(int keyCode, KeyEvent event) {
		if (keyCode == KeyEvent.KEYCODE_BACK) {
			if (getApplicationInfo().targetSdkVersion >= Build.VERSION_CODES.ECLAIR)
				event.startTracking();
			else
				onBackPressed();
			return true;
		}
		return false;
	}

	public boolean onKeyLongPress(int keyCode, KeyEvent event) {
		return false;
	}

	public boolean onKeyUp(int keyCode, KeyEvent event) {
		if (getApplicationInfo().targetSdkVersion >= Build.VERSION_CODES.ECLAIR && keyCode == KeyEvent.KEYCODE_BACK &&
		    event.isTracking() && !event.isCanceled()) {
			onBackPressed();
			return true;
		}
		return false;
	}

	public boolean onKeyMultiple(int keyCode, int repeatCount, KeyEvent event) {
		return false;
	}

	public boolean onKeyShortcut(int keyCode, KeyEvent event) {
		ActionBar bar = getActionBar();
		return bar != null && bar.onKeyShortcut(keyCode, event);
	}

	/** On the task root: moves the task to the back where the host can, as release 12 does for a launcher's activity. */
	public void onBackPressed() {
		if (mActionBar != null && mActionBar.collapseActionView())
			return;
		FragmentManager fragmentManager = mFragments.getFragmentManager();
		if (!fragmentManager.isStateSaved() && fragmentManager.popBackStackImmediate())
			return;
		if (isTaskRoot() && nativeMoveTaskToBack())
			return;
		finishAfterTransition();
	}

	public boolean onTouchEvent(MotionEvent event) {
		if (window.shouldCloseOnTouch(this, event)) {
			finish();
			return true;
		}
		return false;
	}

	public boolean onTrackballEvent(MotionEvent event) {
		return false;
	}

	public boolean onGenericMotionEvent(MotionEvent event) {
		return false;
	}

	public boolean onSearchRequested() {
		return false;
	}

	public void startSearch(@Nullable String initialQuery, boolean selectInitialQuery, @Nullable Bundle appSearchData, boolean globalSearch) {
	}

	public void triggerSearch(String query, @Nullable Bundle appSearchData) {
	}

	@Nullable
	public View onCreatePanelView(int featureId) {
		return null;
	}

	public boolean onCreatePanelMenu(int featureId, @NonNull Menu menu) {
		if (featureId == Window.FEATURE_OPTIONS_PANEL) {
			boolean show = onCreateOptionsMenu(menu);
			show |= mFragments.dispatchCreateOptionsMenu(menu, getMenuInflater());
			return show;
		}
		return false;
	}

	public boolean onPreparePanel(int featureId, @Nullable View view, @NonNull Menu menu) {
		if (featureId == Window.FEATURE_OPTIONS_PANEL) {
			boolean goforit = onPrepareOptionsMenu(menu);
			goforit |= mFragments.dispatchPrepareOptionsMenu(menu);
			return goforit;
		}
		return true;
	}

	public boolean onMenuOpened(int featureId, @NonNull Menu menu) {
		if (featureId == Window.FEATURE_ACTION_BAR) {
			ActionBar bar = getActionBar();
			if (bar != null)
				bar.dispatchMenuVisibilityChanged(true);
		}
		return true;
	}

	public boolean onMenuItemSelected(int featureId, @NonNull MenuItem item) {
		switch (featureId) {
			case Window.FEATURE_OPTIONS_PANEL:
				if (onOptionsItemSelected(item) || mFragments.dispatchOptionsItemSelected(item))
					return true;
				if (item.getItemId() == android.R.id.home && mActionBar != null &&
				    (mActionBar.getDisplayOptions() & ActionBar.DISPLAY_HOME_AS_UP) != 0)
					return onNavigateUp();
				return false;
			case Window.FEATURE_CONTEXT_MENU:
				return onContextItemSelected(item) || mFragments.dispatchContextItemSelected(item);
			default:
				return false;
		}
	}

	public void onPanelClosed(int featureId, @NonNull Menu menu) {
		switch (featureId) {
			case Window.FEATURE_OPTIONS_PANEL:
				mFragments.dispatchOptionsMenuClosed(menu);
				onOptionsMenuClosed(menu);
				break;
			case Window.FEATURE_CONTEXT_MENU:
				onContextMenuClosed(menu);
				break;
			case Window.FEATURE_ACTION_BAR:
				ActionBar bar = getActionBar();
				if (bar != null)
					bar.dispatchMenuVisibilityChanged(false);
				break;
		}
	}

	public void invalidateOptionsMenu() {
	}

	public boolean onCreateOptionsMenu(Menu menu) {
		return true;
	}

	public boolean onPrepareOptionsMenu(Menu menu) {
		return true;
	}

	public boolean onOptionsItemSelected(@NonNull MenuItem item) {
		return false;
	}

	public void onOptionsMenuClosed(Menu menu) {
	}

	public void openOptionsMenu() {
	}

	public void closeOptionsMenu() {
	}

	public void onCreateContextMenu(ContextMenu menu, View v, ContextMenu.ContextMenuInfo menuInfo) {
	}

	public void registerForContextMenu(View view) {
		view.setOnCreateContextMenuListener(this);
	}

	public void unregisterForContextMenu(View view) {
		view.setOnCreateContextMenuListener(null);
	}

	public void openContextMenu(View view) {
		view.showContextMenu();
	}

	public void closeContextMenu() {
	}

	public boolean onContextItemSelected(@NonNull MenuItem item) {
		return false;
	}

	public void onContextMenuClosed(@NonNull Menu menu) {
	}

	@Nullable
	public ActionMode startActionMode(ActionMode.Callback callback) {
		return null;
	}

	@Nullable
	public ActionMode startActionMode(ActionMode.Callback callback, int type) {
		return null;
	}

	@Nullable
	public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) {
		return null;
	}

	@Nullable
	public ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type) {
		return null;
	}

	public void onActionModeStarted(ActionMode mode) {
	}

	public void onActionModeFinished(ActionMode mode) {
	}

	protected Dialog onCreateDialog(int id) {
		return null;
	}

	@Nullable
	protected Dialog onCreateDialog(int id, Bundle args) {
		return onCreateDialog(id);
	}

	protected void onPrepareDialog(int id, Dialog dialog) {
		dialog.setOwnerActivity(this);
	}

	protected void onPrepareDialog(int id, Dialog dialog, Bundle args) {
		onPrepareDialog(id, dialog);
	}

	public final void showDialog(int id) {
		showDialog(id, null);
	}

	public final boolean showDialog(int id, Bundle args) {
		if (mManagedDialogs == null)
			mManagedDialogs = new SparseArray<ManagedDialog>();
		ManagedDialog md = mManagedDialogs.get(id);
		if (md == null) {
			md = new ManagedDialog();
			md.mDialog = onCreateDialog(id, args);
			if (md.mDialog == null)
				return false;
			mManagedDialogs.put(id, md);
		}
		md.mArgs = args;
		onPrepareDialog(id, md.mDialog, args);
		md.mDialog.show();
		return true;
	}

	public final void dismissDialog(int id) {
		ManagedDialog md = mManagedDialogs != null ? mManagedDialogs.get(id) : null;
		if (md == null)
			throw new IllegalArgumentException("no dialog with id " + id + " was ever shown via Activity#showDialog");
		md.mDialog.dismiss();
	}

	public final void removeDialog(int id) {
		ManagedDialog md = mManagedDialogs != null ? mManagedDialogs.get(id) : null;
		if (md != null) {
			md.mDialog.dismiss();
			mManagedDialogs.remove(id);
		}
	}

	@UnsupportedAppUsage
	public final Cursor managedQuery(Uri uri, String[] projection, String selection, String sortOrder) {
		return managedQuery(uri, projection, selection, null, sortOrder);
	}

	public final Cursor managedQuery(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
		Cursor c = getContentResolver().query(uri, projection, selection, selectionArgs, sortOrder);
		if (c != null)
			startManagingCursor(c);
		return c;
	}

	public void startManagingCursor(Cursor c) {
		synchronized (mManagedCursors) {
			mManagedCursors.add(new ManagedCursor(c));
		}
	}

	public void stopManagingCursor(Cursor c) {
		synchronized (mManagedCursors) {
			for (int i = 0; i < mManagedCursors.size(); i++) {
				if (mManagedCursors.get(i).mCursor == c) {
					mManagedCursors.remove(i);
					break;
				}
			}
		}
	}

	private void deactivateManagedCursors() {
		synchronized (mManagedCursors) {
			for (ManagedCursor mc : mManagedCursors) {
				if (!mc.mReleased) {
					mc.mCursor.deactivate();
					mc.mReleased = true;
				}
			}
		}
	}

	private void requeryManagedCursors() {
		synchronized (mManagedCursors) {
			for (ManagedCursor mc : mManagedCursors) {
				if (!mc.mReleased)
					continue;
				if (!mc.mCursor.requery() && getApplicationInfo().targetSdkVersion >= Build.VERSION_CODES.ICE_CREAM_SANDWICH)
					throw new IllegalStateException("trying to requery an already closed cursor  " + mc.mCursor);
				mc.mReleased = false;
			}
		}
	}

	public FragmentManager getFragmentManager() {
		return mFragments != null ? mFragments.getFragmentManager() : null;
	}

	public LoaderManager getLoaderManager() {
		return mFragments.getLoaderManager();
	}

	public void onAttachFragment(Fragment fragment) {
	}

	@Nullable
	public View onCreateView(@NonNull String name, @NonNull Context context, @NonNull AttributeSet attrs) {
		return null;
	}

	@Nullable
	public View onCreateView(@Nullable View parent, @NonNull String name, @NonNull Context context, @NonNull AttributeSet attrs) {
		if (!"fragment".equals(name))
			return onCreateView(name, context, attrs);
		return mFragments.onCreateView(parent, name, context, attrs);
	}

	public void dump(@NonNull String prefix, @Nullable FileDescriptor fd, @NonNull PrintWriter writer, @Nullable String[] args) {
		writer.print(prefix);
		writer.println("Local Activity " + Integer.toHexString(System.identityHashCode(this)) + " State:");
		String innerPrefix = prefix + "  ";
		writer.print(innerPrefix);
		writer.println("mResumed=" + mResumed + " mStopped=" + mStopped + " mFinished=" + finishing);
		writer.print(innerPrefix);
		writer.println("mChangingConfigurations=" + mChangingConfigurations);
		mFragments.dumpLoaders(innerPrefix, fd, writer, args);
		mFragments.getFragmentManager().dump(innerPrefix, fd, writer, args);
	}

	private class HostCallbacks extends FragmentHostCallback<Activity> {
		HostCallbacks() {
			super(Activity.this);
		}

		@Override
		public void onDump(String prefix, FileDescriptor fd, PrintWriter writer, String[] args) {
			Activity.this.dump(prefix, fd, writer, args);
		}

		@Override
		public boolean onShouldSaveFragmentState(Fragment fragment) {
			return !finishing || recreating;
		}

		@Override
		public LayoutInflater onGetLayoutInflater() {
			final LayoutInflater result = Activity.this.getLayoutInflater();
			return onUseFragmentManagerInflaterFactory() ? result.cloneInContext(Activity.this) : result;
		}

		@Override
		public boolean onUseFragmentManagerInflaterFactory() {
			return getApplicationInfo().targetSdkVersion >= Build.VERSION_CODES.LOLLIPOP;
		}

		@Override
		public Activity onGetHost() {
			return Activity.this;
		}

		@Override
		public void onInvalidateOptionsMenu() {
			Activity.this.invalidateOptionsMenu();
		}

		@Override
		public void onStartActivityFromFragment(Fragment fragment, Intent intent, int requestCode, Bundle options) {
			Activity.this.startActivityFromFragment(fragment, intent, requestCode, options);
		}

		@Override
		public void onStartIntentSenderFromFragment(Fragment fragment, IntentSender intent, int requestCode, @Nullable Intent fillInIntent, int flagsMask, int flagsValues, int extraFlags, Bundle options) throws IntentSender.SendIntentException {
			send(intent, fragmentCode(fragment, requestCode), requestCode, fillInIntent);
		}

		@Override
		public void onRequestPermissionsFromFragment(Fragment fragment, String[] permissions, int requestCode) {
			request(fragment, permissions, requestCode);
		}

		@Override
		public boolean onHasWindowAnimations() {
			return getWindow() != null;
		}

		@Override
		public int onGetWindowAnimations() {
			final Window w = getWindow();
			return w == null ? 0 : w.getAttributes().windowAnimations;
		}

		@Override
		public void onAttachFragment(Fragment fragment) {
			Activity.this.onAttachFragment(fragment);
		}

		@Nullable
		@Override
		public <T extends View> T onFindViewById(int id) {
			return Activity.this.findViewById(id);
		}

		@Override
		public boolean onHasView() {
			return getWindow() != null;
		}
	}

	public final void requestPermissions(@NonNull String[] permissions, int requestCode) {
		if (requestCode < 0)
			throw new IllegalArgumentException("requestCode should be >= 0");
		request(null, permissions, requestCode);
	}

	private void request(Fragment fragment, String[] permissions, int requestCode) {
		if (mHasCurrentPermissionsRequest) {
			Log.w(TAG, "Can request only one set of permissions at a time");
			if (fragment != null)
				fragment.onRequestPermissionsResult(requestCode, new String[0], new int[0]);
			else
				onRequestPermissionsResult(requestCode, new String[0], new int[0]);
			return;
		}
		mHasCurrentPermissionsRequest = true;
		ATLPermissions.request(this, permissions, requestCode, fragment);
	}

	/** The answer to the request in flight, from ATLPermissions on the main thread. */
	public final void atlPermissionsResult(Fragment fragment, int requestCode, String[] permissions, int[] grantResults) {
		mHasCurrentPermissionsRequest = false;
		stateNotSaved();
		if (fragment == null)
			onRequestPermissionsResult(requestCode, permissions, grantResults);
		else if (mFragments.findFragmentByWho(fragment.mWho) == fragment) // else removed meanwhile
			fragment.onRequestPermissionsResult(requestCode, permissions, grantResults);
	}

	public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
	}

	public boolean shouldShowRequestPermissionRationale(@NonNull String permission) {
		return ATLPermissions.shouldShowRationale(permission, getPackageName());
	}

	@Override
	public void startActivity(Intent intent) {
		startActivity(intent, null);
	}

	@Override
	public void startActivity(Intent intent, @Nullable Bundle options) {
		if (options != null)
			startActivityForResult(intent, -1, options);
		else
			startActivityForResult(intent, -1); // apps override either form
	}

	public void startActivityForResult(Intent intent, int requestCode) {
		startActivityForResult(intent, requestCode, null);
	}

	public void startActivityForResult(Intent intent, int requestCode, @Nullable Bundle options) {
		start(intent, requestCode);
	}

	private void start(Intent intent, int requestCode) {
		ContextImpl.atlStartActivity(this, get_atl_loaded_app(), atl_process_app(), window.native_window, intent, this, requestCode);
	}

	public void startActivityFromFragment(@NonNull Fragment fragment, Intent intent, int requestCode) {
		startActivityFromFragment(fragment, intent, requestCode, null);
	}

	public void startActivityFromFragment(@NonNull Fragment fragment, Intent intent, int requestCode, @Nullable Bundle options) {
		start(intent, fragmentCode(fragment, requestCode));
	}

	private int fragmentCode(Fragment fragment, int requestCode) {
		return requestCode >= 0 ? fragment_requests.add(fragment.mWho, requestCode) : requestCode;
	}

	public boolean startActivityIfNeeded(@NonNull Intent intent, int requestCode) {
		return startActivityIfNeeded(intent, requestCode, null);
	}

	public boolean startActivityIfNeeded(@NonNull Intent intent, int requestCode, @Nullable Bundle options) {
		startActivityForResult(intent, requestCode, options);
		return true;
	}

	public boolean startNextMatchingActivity(@NonNull Intent intent) {
		return false;
	}

	public boolean startNextMatchingActivity(@NonNull Intent intent, @Nullable Bundle options) {
		return false;
	}

	public void startIntentSenderForResult(IntentSender intent, int requestCode, @Nullable Intent fillInIntent, int flagsMask, int flagsValues, int extraFlags) throws IntentSender.SendIntentException {
		startIntentSenderForResult(intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags, null);
	}

	public void startIntentSenderForResult(IntentSender intent, int requestCode, @Nullable Intent fillInIntent, int flagsMask, int flagsValues, int extraFlags, Bundle options) throws IntentSender.SendIntentException {
		send(intent, requestCode, requestCode, fillInIntent);
	}

	/** What the sender starts answers nobody: the result is a cancel. */
	private void send(IntentSender intent, int resultRequest, int requestCode, Intent fillInIntent) throws IntentSender.SendIntentException {
		intent.sendIntent(this, requestCode, fillInIntent, null, null);
		if (requestCode >= 0)
			mHandler.post(() -> dispatchActivityResult(resultRequest, RESULT_CANCELED, null));
	}

	public final void setResult(int resultCode) {
		setResult(resultCode, null);
	}

	public final void setResult(int resultCode, Intent data) {
		synchronized (this) {
			mResultCode = resultCode;
			mResultData = data;
		}
	}

	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
	}

	public void onActivityReenter(int resultCode, Intent data) {
	}

	/** Now, on the calling thread; a recreated activity's new instance gets it, once its state is restored. */
	public void dispatchActivityResult(int requestCode, int resultCode, Intent data) {
		Activity target = current();
		if (!target.created || target.restored_state != null)
			target.addResult(requestCode, resultCode, data);
		else
			target.deliver(requestCode, resultCode, data);
	}

	private void deliver(int requestCode, int resultCode, Intent data) {
		stateNotSaved();
		FragmentRequests.Request request = fragment_requests.take(requestCode);
		if (request == null) {
			onActivityResult(requestCode, resultCode, data);
			return;
		}
		Fragment fragment = mFragments.findFragmentByWho(request.who);
		if (fragment != null)
			fragment.onActivityResult(request.code, resultCode, data);
	}

	private void atlDeliverResults() {
		toFront();
		if (restored_state == null)
			deliverResults();
	}

	private void deliverResults() {
		while (true) {
			Result result;
			synchronized (results) {
				if (results.isEmpty())
					return;
				result = results.remove(0);
			}
			deliver(result.request_code, result.result_code, result.data);
		}
	}

	private void addResult(int requestCode, int resultCode, Intent data) {
		synchronized (results) {
			results.add(new Result(requestCode, resultCode, data));
		}
	}

	private Activity current() {
		Activity activity = this;
		while (activity.recreated_as != null)
			activity = activity.recreated_as;
		return activity;
	}

	private void answerCaller() {
		if (result_to == null)
			return;
		int code;
		Intent data;
		synchronized (this) {
			code = mResultCode;
			data = mResultData;
		}
		Activity caller = result_to.current();
		caller.addResult(result_request, code, data);
		synchronized (caller.started_for_result) {
			caller.started_for_result.remove(this);
		}
	}

	/** Native code closes it itself: a start with FLAG_ACTIVITY_CLEAR_TOP goes to one below. */
	private void atlFinishing() {
		synchronized (this) {
			if (finishing && !recreating)
				return;
			finishing = true;
			cancelRecreate();
		}
		answerCaller();
	}

	/** From any thread; the close is a later main-thread message. Once recreated, the new instance finishes with this one's result. */
	public void finish() {
		boolean was_recreating;
		Activity successor = null;
		int code;
		Intent data;
		synchronized (this) {
			code = mResultCode;
			data = mResultData;
			was_recreating = recreating;
			if (finishing && !was_recreating) {
				successor = recreated_as;
				if (successor == null)
					return;
			} else {
				finishing = true;
				cancelRecreate();
			}
		}
		if (successor != null) {
			successor.setResult(code, data);
			successor.finish();
			return;
		}
		answerCaller();
		if (!was_recreating) // else recreate() posted the close
			mHandler.post(this::close);
	}

	private void close() {
		nativeFinish();
		endIfEmpty();
	}

	/** In a message of its own: one that the app posted before may still start an activity. */
	private void endIfEmpty() {
		if (!get_atl_loaded_app().instrumented)
			mHandler.post(this::nativeEndIfEmpty);
	}

	private void cancelRecreate() {
		if (recreated_as != null)
			ATLShell.recreated(recreated_as, this);
		recreating = false;
		mChangingConfigurations = false;
		recreated_as = null;
	}

	/**
	 * The new instance exists on return. The old one's close saves the state, then the new one
	 * starts. A finish() in between keeps the new one from starting.
	 */
	public void recreate() {
		if (Looper.myLooper() != getMainLooper())
			throw new IllegalStateException("Must be called from main thread");
		if (finishing)
			return;
		Activity now;
		try {
			now = internalCreateActivity(get_atl_loaded_app(), atl_process_app(), getClass().getName(), window.native_window, intent);
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException("Unable to recreate activity " + getComponentName().toShortString(), e);
		}
		now.result_to = result_to;
		now.result_request = result_request;
		now.started_for_result = started_for_result;
		now.fragment_requests = fragment_requests;
		synchronized (this) {
			if (finishing)
				return;
			finishing = true;
			recreating = true;
			mChangingConfigurations = true;
			recreated_as = now;
			ATLShell.recreated(this, now);
		}
		nativeStartPosted(this, true);
		mHandler.post(() -> relaunch(now));
	}

	private void relaunch(Activity now) {
		nativeStartPosted(this, false);
		if (!recreating) {
			close();
			return;
		}
		nativeFinish();
		boolean finished; // while it closed
		synchronized (this) {
			finished = !recreating;
			recreating = false;
		}
		if (finished) {
			close();
			return;
		}
		now.intent = intent;
		if (result_to != null) {
			ArrayList<Activity> started = result_to.current().started_for_result;
			synchronized (started) {
				started.remove(this);
				started.add(now);
			}
		}
		synchronized (results) {
			for (Result result : results)
				now.addResult(result.request_code, result.result_code, result.data);
			results.clear();
		}
		now.restored_state = saved_state;
		now.mLastNonConfigurationInstances = mLastNonConfigurationInstances;
		nativeStartActivity(now);
	}

	/** This one and those below it: the app's activities share one task. */
	public void finishAffinity() {
		if (destroyed) { // no longer in the list below
			Activity now = current();
			if (now != this)
				now.finishAffinity();
			return;
		}
		synchronized (this) {
			if (mResultCode != RESULT_CANCELED || mResultData != null)
				throw new IllegalStateException("Can not be called to deliver a result");
		}
		for (Activity activity : atl_process_app().activities()) {
			if (activity == this)
				break;
			activity.finish();
		}
		finish();
	}

	public void finishFromChild(Activity child) {
		finish();
	}

	public void finishAfterTransition() {
		finish();
	}

	public void finishAndRemoveTask() {
		finish();
	}

	public void finishActivity(int requestCode) {
		ArrayList<Activity> started;
		synchronized (started_for_result) {
			started = new ArrayList<>(started_for_result);
		}
		for (Activity activity : started)
			if (activity.result_request == requestCode)
				activity.finish();
	}

	public boolean releaseInstance() {
		return false;
	}

	public boolean onNavigateUp() {
		Intent upIntent = getParentActivityIntent();
		if (upIntent == null)
			return false;
		navigateUpTo(upIntent);
		return true;
	}

	public boolean onNavigateUpFromChild(Activity child) {
		return onNavigateUp();
	}

	@Nullable
	public Intent getParentActivityIntent() {
		for (PackageParser.Activity activity : get_atl_loaded_app().pkg.activities) {
			if (activity.info.targetActivity == null && activity.className.equals(getClass().getName())) {
				String parentName = activity.info.parentActivityName;
				return parentName != null ? new Intent().setComponent(new ComponentName(getPackageName(), parentName)) : null;
			}
		}
		return null;
	}

	public boolean shouldUpRecreateTask(Intent targetIntent) {
		return false;
	}

	/** ATL's: the parent already open comes to the front, else a new one starts in this one's place. */
	public boolean navigateUpTo(Intent upIntent) {
		startActivity(new Intent(upIntent).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
		finish();
		return true;
	}
}

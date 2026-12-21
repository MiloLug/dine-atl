/*
 * Copyright (C) 2006 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * From core/java/android/app/Application.java at android-security-10.0.0_r75, modified for ATL:
 * no LoadedApk, attach, autofill client, dispatchActivity* or dispatchOnProvideAssistData
 * (Activity walks collectActivityLifecycleCallbacks itself; there is no assist, so assist
 * listeners are kept and never called); getProcessName is the package name; the window handle
 * and the icon, label and MIME type queries of the gtk start (main.c) added.
 */

package android.app;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ComponentCallbacks;
import android.content.ComponentCallbacks2;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageParser;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.os.Bundle;

import java.util.ArrayList;

/**
 * Base class for maintaining global application state. You can provide your own
 * implementation by creating a subclass and specifying the fully-qualified name
 * of this subclass as the <code>"android:name"</code> attribute in your
 * AndroidManifest.xml's <code>&lt;application&gt;</code> tag. The Application
 * class, or your subclass of the Application class, is instantiated before any
 * other class when the process for your application/package is created.
 *
 * <p class="note"><strong>Note: </strong>There is normally no need to subclass
 * Application.  In most situations, static singletons can provide the same
 * functionality in a more modular way.  If your singleton needs a global
 * context (for example to register broadcast receivers), include
 * {@link android.content.Context#getApplicationContext() Context.getApplicationContext()}
 * as a {@link android.content.Context} argument when invoking your singleton's
 * <code>getInstance()</code> method.
 * </p>
 */
public class Application extends ContextWrapper implements ComponentCallbacks2 {
    private static final ActivityLifecycleCallbacks[] NO_ACTIVITY_CALLBACKS =
            new ActivityLifecycleCallbacks[0];

    private final ArrayList<ComponentCallbacks> mComponentCallbacks =
            new ArrayList<ComponentCallbacks>();
    private final ArrayList<ActivityLifecycleCallbacks> mActivityLifecycleCallbacks =
            new ArrayList<ActivityLifecycleCallbacks>();
    private ArrayList<OnProvideAssistDataListener> mAssistCallbacks = null;

    /** The app's toolkit window handle; 0 until ATLLoadedApp.start. */
    public long native_window;

    // the paintable holds only a weak reference to its drawable, and main.c draws it after
    // get_app_icon_paintable returns
    private Drawable mIconDrawable;

    public interface ActivityLifecycleCallbacks {

        /**
         * Called as the first step of the Activity being created. This is always called before
         * {@link Activity#onCreate}.
         */
        default void onActivityPreCreated(@NonNull Activity activity,
                @Nullable Bundle savedInstanceState) {
        }

        /**
         * Called when the Activity calls {@link Activity#onCreate super.onCreate()}.
         */
        void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState);

        /**
         * Called as the last step of the Activity being created. This is always called after
         * {@link Activity#onCreate}.
         */
        default void onActivityPostCreated(@NonNull Activity activity,
                @Nullable Bundle savedInstanceState) {
        }

        /**
         * Called as the first step of the Activity being started. This is always called before
         * {@link Activity#onStart}.
         */
        default void onActivityPreStarted(@NonNull Activity activity) {
        }

        /**
         * Called when the Activity calls {@link Activity#onStart super.onStart()}.
         */
        void onActivityStarted(@NonNull Activity activity);

        /**
         * Called as the last step of the Activity being started. This is always called after
         * {@link Activity#onStart}.
         */
        default void onActivityPostStarted(@NonNull Activity activity) {
        }

        /**
         * Called as the first step of the Activity being resumed. This is always called before
         * {@link Activity#onResume}.
         */
        default void onActivityPreResumed(@NonNull Activity activity) {
        }

        /**
         * Called when the Activity calls {@link Activity#onResume super.onResume()}.
         */
        void onActivityResumed(@NonNull Activity activity);

        /**
         * Called as the last step of the Activity being resumed. This is always called after
         * {@link Activity#onResume} and {@link Activity#onPostResume}.
         */
        default void onActivityPostResumed(@NonNull Activity activity) {
        }

        /**
         * Called as the first step of the Activity being paused. This is always called before
         * {@link Activity#onPause}.
         */
        default void onActivityPrePaused(@NonNull Activity activity) {
        }

        /**
         * Called when the Activity calls {@link Activity#onPause super.onPause()}.
         */
        void onActivityPaused(@NonNull Activity activity);

        /**
         * Called as the last step of the Activity being paused. This is always called after
         * {@link Activity#onPause}.
         */
        default void onActivityPostPaused(@NonNull Activity activity) {
        }

        /**
         * Called as the first step of the Activity being stopped. This is always called before
         * {@link Activity#onStop}.
         */
        default void onActivityPreStopped(@NonNull Activity activity) {
        }

        /**
         * Called when the Activity calls {@link Activity#onStop super.onStop()}.
         */
        void onActivityStopped(@NonNull Activity activity);

        /**
         * Called as the last step of the Activity being stopped. This is always called after
         * {@link Activity#onStop}.
         */
        default void onActivityPostStopped(@NonNull Activity activity) {
        }

        /**
         * Called as the first step of the Activity saving its instance state. This is always
         * called before {@link Activity#onSaveInstanceState}.
         */
        default void onActivityPreSaveInstanceState(@NonNull Activity activity,
                @NonNull Bundle outState) {
        }

        /**
         * Called when the Activity calls
         * {@link Activity#onSaveInstanceState super.onSaveInstanceState()}.
         */
        void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState);

        /**
         * Called as the last step of the Activity saving its instance state. This is always
         * called after{@link Activity#onSaveInstanceState}.
         */
        default void onActivityPostSaveInstanceState(@NonNull Activity activity,
                @NonNull Bundle outState) {
        }

        /**
         * Called as the first step of the Activity being destroyed. This is always called before
         * {@link Activity#onDestroy}.
         */
        default void onActivityPreDestroyed(@NonNull Activity activity) {
        }

        /**
         * Called when the Activity calls {@link Activity#onDestroy super.onDestroy()}.
         */
        void onActivityDestroyed(@NonNull Activity activity);

        /**
         * Called as the last step of the Activity being destroyed. This is always called after
         * {@link Activity#onDestroy}.
         */
        default void onActivityPostDestroyed(@NonNull Activity activity) {
        }
    }

    /**
     * Callback interface for use with {@link Application#registerOnProvideAssistDataListener}
     * and {@link Application#unregisterOnProvideAssistDataListener}.
     */
    public interface OnProvideAssistDataListener {
        /**
         * This is called when the user is requesting an assist, to build a full
         * {@link Intent#ACTION_ASSIST} Intent with all of the context of the current
         * application.  You can override this method to place into the bundle anything
         * you would like to appear in the {@link Intent#EXTRA_ASSIST_CONTEXT} part
         * of the assist Intent.
         */
        public void onProvideAssistData(Activity activity, Bundle data);
    }

    public Application() {
        super(null);
    }

    /**
     * Called when the application is starting, before any activity, service,
     * or receiver objects (excluding content providers) have been created.
     *
     * <p>Implementations should be as quick as possible (for example using
     * lazy initialization of state) since the time spent in this function
     * directly impacts the performance of starting the first activity,
     * service, or receiver in a process.</p>
     *
     * <p>If you override this method, be sure to call {@code super.onCreate()}.</p>
     */
    public void onCreate() {
    }

    /**
     * This method is for use in emulated process environments.  It will
     * never be called on a production Android device, where processes are
     * removed by simply killing them; no user code (including this callback)
     * is executed when doing so.
     */
    public void onTerminate() {
    }

    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        for (ComponentCallbacks callback : collectComponentCallbacks()) {
            callback.onConfigurationChanged(newConfig);
        }
    }

    public void onLowMemory() {
        for (ComponentCallbacks callback : collectComponentCallbacks()) {
            callback.onLowMemory();
        }
    }

    public void onTrimMemory(int level) {
        for (ComponentCallbacks callback : collectComponentCallbacks()) {
            if (callback instanceof ComponentCallbacks2) {
                ((ComponentCallbacks2) callback).onTrimMemory(level);
            }
        }
    }

    public void registerComponentCallbacks(ComponentCallbacks callback) {
        synchronized (mComponentCallbacks) {
            mComponentCallbacks.add(callback);
        }
    }

    public void unregisterComponentCallbacks(ComponentCallbacks callback) {
        synchronized (mComponentCallbacks) {
            mComponentCallbacks.remove(callback);
        }
    }

    public void registerActivityLifecycleCallbacks(ActivityLifecycleCallbacks callback) {
        synchronized (mActivityLifecycleCallbacks) {
            mActivityLifecycleCallbacks.add(callback);
        }
    }

    public void unregisterActivityLifecycleCallbacks(ActivityLifecycleCallbacks callback) {
        synchronized (mActivityLifecycleCallbacks) {
            mActivityLifecycleCallbacks.remove(callback);
        }
    }

    public void registerOnProvideAssistDataListener(OnProvideAssistDataListener callback) {
        synchronized (this) {
            if (mAssistCallbacks == null) {
                mAssistCallbacks = new ArrayList<OnProvideAssistDataListener>();
            }
            mAssistCallbacks.add(callback);
        }
    }

    public void unregisterOnProvideAssistDataListener(OnProvideAssistDataListener callback) {
        synchronized (this) {
            if (mAssistCallbacks != null) {
                mAssistCallbacks.remove(callback);
            }
        }
    }

    /**
     * Returns the name of the current process: the package name, since every app here shares
     * one process and <code>android:process</code> is ignored.
     */
    public static String getProcessName() {
        return ActivityThread.currentPackageName();
    }

    // copies, so a callback may register or unregister while they are walked
    private ComponentCallbacks[] collectComponentCallbacks() {
        synchronized (mComponentCallbacks) {
            return mComponentCallbacks.toArray(new ComponentCallbacks[mComponentCallbacks.size()]);
        }
    }

    ActivityLifecycleCallbacks[] collectActivityLifecycleCallbacks() {
        synchronized (mActivityLifecycleCallbacks) {
            if (mActivityLifecycleCallbacks.isEmpty()) {
                return NO_ACTIVITY_CALLBACKS;
            }
            return mActivityLifecycleCallbacks.toArray(
                    new ActivityLifecycleCallbacks[mActivityLifecycleCallbacks.size()]);
        }
    }

    private ApplicationInfo appInfo() {
        return get_atl_loaded_app().pkg.applicationInfo;
    }

    /**
     * The icon's path inside its APK; null for an XML icon, which main.c draws through
     * get_app_icon_paintable.
     */
    private String get_app_icon_path() {
        String path = resourcePath(appInfo().icon);
        if (path == null) {
            path = resourcePath(android.R.mipmap.sym_def_app_icon);
        }
        return path == null || path.endsWith(".xml") ? null : path;
    }

    // id 0 is no resource, as in AOSP, and AssetManager throws for it
    private String resourcePath(int id) {
        if (id == 0) {
            return null;
        }
        try {
            return getResources().getString(id);
        } catch (Resources.NotFoundException e) {
            return null;
        }
    }

    private long get_app_icon_paintable() {
        mIconDrawable = getPackageManager().getApplicationIcon(appInfo());
        return mIconDrawable != null ? mIconDrawable.paintable : 0;
    }

    /** PackageItemInfo.loadLabel's order without its class-name step; never null. */
    String get_app_label() {
        ApplicationInfo info = appInfo();
        if (info.nonLocalizedLabel != null) {
            return info.nonLocalizedLabel.toString();
        }
        if (info.labelRes != 0) {
            try {
                return getResources().getText(info.labelRes).toString().trim();
            } catch (Resources.NotFoundException e) {
            }
        }
        return info.packageName;
    }

    /**
     * The desktop entry's MimeType value; http and https are left out, as an entry can't claim
     * only some hosts.
     */
    String get_supported_mime_types() {
        StringBuilder types = new StringBuilder();
        for (PackageParser.Activity activity : get_atl_loaded_app().pkg.activities) {
            for (PackageParser.ActivityIntentInfo filter : activity.intents) {
                for (int i = 0; i < filter.countDataSchemes(); i++) {
                    String scheme = filter.getDataScheme(i);
                    if (!scheme.equals("http") && !scheme.equals("https")) {
                        types.append("x-scheme-handler/").append(scheme).append(';');
                    }
                }
            }
        }
        return types.length() > 0 ? types.toString() : null;
    }
}

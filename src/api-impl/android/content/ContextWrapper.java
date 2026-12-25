/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/content/ContextWrapper.java at android-security-10.0.0_r75,
 * Apache License 2.0; see licensing/AOSP.md.
 */
package android.content;

import android.atl.ATLLoadedApp;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Looper;
import android.view.Display;
import java.lang.reflect.InvocationTargetException;

/* Copyright (C) 2006 The Android Open Source Project */
/**
 * Proxying implementation of Context that simply delegates all of its calls to
 * another Context.  Can be subclassed to modify behavior without changing
 * the original Context.
 *
 * <p>Only what {@link Context} leaves to its implementation is delegated: it answers the rest
 * itself, for the app of {@link #get_atl_loaded_app}.
 */
public class ContextWrapper extends Context {
    /** Not to be cached: MutableContextWrapper replaces it. */
    protected Context mBase;

    public ContextWrapper(Context base) {
        mBase = base;
    }

    /**
     * Set the base context for this ContextWrapper.  All calls will then be
     * delegated to the base context.  Throws
     * IllegalStateException if a base context has already been set.
     *
     * @param base The new base context for this wrapper.
     */
    protected void attachBaseContext(Context base) {
        if (mBase != null) {
            throw new IllegalStateException("Base context already set");
        }
        mBase = base;
    }

    /** For ATL's own callers outside the package: apps override {@link #attachBaseContext}. */
    public void atl_attach_base_context(Context base) {
        attachBaseContext(base);
    }

    /**
     * @return the base context as set by the constructor or setBaseContext
     */
    public Context getBaseContext() {
        return mBase;
    }

    @Override
    public ATLLoadedApp get_atl_loaded_app() {
        return mBase.get_atl_loaded_app();
    }

    @Override
    public ATLLoadedApp atl_process_app() {
        return mBase.atl_process_app();
    }

    @Override
    public ApplicationInfo getApplicationInfo() {
        return mBase.getApplicationInfo();
    }

    @Override
    public ClassLoader getClassLoader() {
        return mBase.getClassLoader();
    }

    @Override
    public Looper getMainLooper() {
        return mBase.getMainLooper();
    }

    @Override
    public Resources getResources() {
        return mBase.getResources();
    }

    @Override
    public Resources.Theme getTheme() {
        return mBase.getTheme();
    }

    @Override
    public int getThemeResId() {
        return mBase.getThemeResId();
    }

    @Override
    public void setTheme(int resid) {
        mBase.setTheme(resid);
    }

    @Override
    public Object getSystemService(String name) {
        return mBase.getSystemService(name);
    }

    @Override
    public Object getSystemService(Class<?> serviceClass)
            throws InstantiationException, IllegalAccessException, InvocationTargetException {
        return mBase.getSystemService(serviceClass);
    }

    @Override
    public void startActivity(Intent intent) {
        mBase.startActivity(intent);
    }

    @Override
    public ComponentName startService(Intent service) {
        return mBase.startService(service);
    }

    @Override
    public boolean stopService(Intent name) {
        return mBase.stopService(name);
    }

    @Override
    public boolean bindService(Intent service, ServiceConnection conn, int flags) {
        return mBase.bindService(service, conn, flags);
    }

    @Override
    public Context createPackageContext(String packageName, int flags)
            throws PackageManager.NameNotFoundException {
        return mBase.createPackageContext(packageName, flags);
    }

    @Override
    public Context createConfigurationContext(Configuration overrideConfiguration) {
        return mBase.createConfigurationContext(overrideConfiguration);
    }

    @Override
    public Context createDisplayContext(Display display) {
        return mBase.createDisplayContext(display);
    }

    @Override
    public Context createDeviceProtectedStorageContext() {
        return mBase.createDeviceProtectedStorageContext();
    }

    @Override
    public boolean isDeviceProtectedStorage() {
        return mBase.isDeviceProtectedStorage();
    }

    @Override
    public boolean isRestricted() {
        return mBase.isRestricted();
    }
}

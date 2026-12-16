package android.content;

import android.atl.ATLLoadedApp;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Looper;
import android.view.Display;
import java.lang.reflect.InvocationTargetException;
import java.util.Objects;

public class ContextWrapper extends Context {
	protected Context mBase;

	public ContextWrapper(Context baseContext) {
		this.mBase = baseContext;
	}

	public Context getBaseContext() {
		return mBase;
	}

	protected void attachBaseContext(Context baseContext) {
		if (this.mBase != null) {
			throw new IllegalStateException("Base context already set");
		}
		this.mBase = baseContext;
	}

	public void atl_attach_base_context(Context baseContext) {
		Objects.requireNonNull(baseContext, "baseContext must not be null");
		this.attachBaseContext(baseContext);
	}

	@Override
	public Resources.Theme getTheme() {
		return this.mBase.getTheme();
	}

	@Override
	public ApplicationInfo getApplicationInfo() {
		return this.mBase.getApplicationInfo();
	}

	@Override
	public Object getSystemService(String name) {
		return this.mBase.getSystemService(name);
	}

	@Override
	public Object getSystemService(Class<?> serviceClass) throws InstantiationException, IllegalAccessException, InvocationTargetException {
		return this.mBase.getSystemService(serviceClass);
	}

	@Override
	public Resources getResources() {
		return this.mBase.getResources();
	}

	@Override
	public ClassLoader getClassLoader() {
		return this.mBase.getClassLoader();
	}

	@Override
	public ComponentName startService(Intent intent) {
		return this.mBase.startService(intent);
	}

	@Override
	public boolean bindService(Intent intent, ServiceConnection serviceConnection, int flags) {
		return this.mBase.bindService(intent, serviceConnection, flags);
	}

	@Override
	public void startActivity(Intent intent) {
		this.mBase.startActivity(intent);
	}

	@Override
	public void setTheme(int resId) {
		this.mBase.setTheme(resId);
	}

	@Override
	public boolean isRestricted() {
		return this.mBase.isRestricted();
	}

	@Override
	public boolean stopService(Intent intent) {
		return this.mBase.stopService(intent);
	}

	@Override
	public Context createPackageContext(String packageName, int flags) throws PackageManager.NameNotFoundException {
		return this.mBase.createPackageContext(packageName, flags);
	}

	@Override
	public Context createConfigurationContext(Configuration configuration) {
		return this.mBase.createConfigurationContext(configuration);
	}

	@Override
	public Context createDisplayContext(Display display) {
		return this.mBase.createDisplayContext(display);
	}

	@Override
	public boolean isDeviceProtectedStorage() {
		return this.mBase.isDeviceProtectedStorage();
	}

	@Override
	public Context createDeviceProtectedStorageContext() {
		return this.mBase.createDeviceProtectedStorageContext();
	}

	@Override
	public int getThemeResId() {
		return this.mBase.getThemeResId();
	}

	@Override
	public Looper getMainLooper() {
		return this.mBase.getMainLooper();
	}

	@Override
	public ATLLoadedApp get_atl_loaded_app() {
		return this.mBase.get_atl_loaded_app();
	}

	@Override
	public ATLLoadedApp atl_process_app() {
		return this.mBase.atl_process_app();
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.appcode.installer;

import android.app.Application;
import android.content.ComponentCallbacks;
import android.content.pm.ApplicationInfo;
import android.content.res.Configuration;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

// gtk's main.c calls the private queries at every start (icon) and under --install (the rest), and
// exits on a pending exception
@SuppressWarnings("deprecation")
public class ApplicationTest extends android.test.InstrumentationTestCase {
	private Application application() {
		return (Application)getInstrumentation().getTargetContext().getApplicationContext();
	}

	private Object call(String name) throws Exception {
		Method method = Application.class.getDeclaredMethod(name);
		method.setAccessible(true);
		try {
			return method.invoke(application());
		} catch (InvocationTargetException e) {
			throw (Exception)e.getCause();
		}
	}

	private String defaultIconPath() {
		return application().getResources().getString(android.R.mipmap.sym_def_app_icon);
	}

	// this APK declares no icon
	public void testNoIconGivesTheDefaultIconPath() throws Exception {
		assertEquals(0, application().getApplicationInfo().icon);
		String path = (String)call("get_app_icon_path");
		assertEquals(defaultIconPath(), path);
		assertTrue(path, path.endsWith(".png"));
	}

	public void testAnIconGivesItsOwnPath() throws Exception {
		ApplicationInfo info = application().getApplicationInfo();
		int icon = info.icon;
		info.icon = android.R.drawable.ic_menu_add;
		try {
			String path = (String)call("get_app_icon_path");
			assertEquals(application().getResources().getString(android.R.drawable.ic_menu_add), path);
			assertTrue(path, path.endsWith(".png"));
		} finally {
			info.icon = icon;
		}
	}

	public void testAnUnresolvedIconCountsAsNoIcon() throws Exception {
		ApplicationInfo info = application().getApplicationInfo();
		int icon = info.icon;
		info.icon = 0x7f0fff00;
		try {
			assertEquals(defaultIconPath(), call("get_app_icon_path"));
		} finally {
			info.icon = icon;
		}
	}

	public void testAnXmlIconHasNoPathButAPaintable() throws Exception {
		ApplicationInfo info = application().getApplicationInfo();
		int icon = info.icon;
		info.icon = android.R.drawable.sym_def_app_icon; // an adaptive icon
		try {
			assertNull(call("get_app_icon_path"));
			assertTrue(0 != (Long)call("get_app_icon_paintable"));
		} finally {
			info.icon = icon;
		}
	}

	public void testLabelOrder() throws Exception {
		ApplicationInfo info = application().getApplicationInfo();
		CharSequence label = info.nonLocalizedLabel;
		int labelRes = info.labelRes;
		try {
			assertEquals("app-code installer", call("get_app_label"));
			info.nonLocalizedLabel = null;
			info.labelRes = android.R.string.ok;
			assertEquals(application().getResources().getString(android.R.string.ok), call("get_app_label"));
			info.labelRes = 0x7f0fff00;
			assertEquals(info.packageName, call("get_app_label"));
			info.labelRes = 0;
			assertEquals(info.packageName, call("get_app_label"));
		} finally {
			info.nonLocalizedLabel = label;
			info.labelRes = labelRes;
		}
	}

	// WindowActivity's SCHEMES filter
	public void testSupportedMimeTypesLeaveOutTheWeb() throws Exception {
		assertEquals("x-scheme-handler/dine-installer;x-scheme-handler/dine-installer-two;", call("get_supported_mime_types"));
	}

	public void testProcessNameIsThePackageName() {
		final String[] name = new String[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				name[0] = Application.getProcessName();
			}
		});
		assertEquals(getInstrumentation().getTargetContext().getPackageName(), name[0]);
	}

	private static class Counted implements ComponentCallbacks {
		final List<String> calls;
		final String name;
		final boolean leaves;
		Application application;

		Counted(List<String> calls, String name, boolean leaves) {
			this.calls = calls;
			this.name = name;
			this.leaves = leaves;
		}

		public void onConfigurationChanged(Configuration config) {
			calls.add(name);
			if (leaves)
				application.unregisterComponentCallbacks(this);
		}

		public void onLowMemory() {}
	}

	public void testACallbackMayUnregisterItselfWhileCalled() {
		final Application application = application();
		final List<String> calls = new ArrayList<>();
		final Counted leaving = new Counted(calls, "leaving", true);
		final Counted staying = new Counted(calls, "staying", false);
		leaving.application = application;
		application.registerComponentCallbacks(leaving);
		application.registerComponentCallbacks(staying);
		try {
			getInstrumentation().runOnMainSync(new Runnable() {
				public void run() {
					Configuration config = new Configuration(application.getResources().getConfiguration());
					application.onConfigurationChanged(config);
					application.onConfigurationChanged(config);
				}
			});
			assertEquals("[leaving, staying, staying]", calls.toString());
		} finally {
			application.unregisterComponentCallbacks(leaving);
			application.unregisterComponentCallbacks(staying);
		}
	}
}

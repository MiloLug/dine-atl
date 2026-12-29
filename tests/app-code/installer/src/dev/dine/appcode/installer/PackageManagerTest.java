// SPDX-License-Identifier: MIT
package dev.dine.appcode.installer;

import android.app.ActivityManager;
import android.atl.ATLInstallerUi;
import android.atl.ATLLoadedApp;
import android.atl.ATLLoadedAppManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ServiceInfo;
import android.content.pm.Signature;
import android.graphics.drawable.Drawable;
import android.os.Parcel;
import dev.dine.appcode.helpers.EchoService;
import dev.dine.appcode.helpers.TopActivity;
import dev.dine.appcode.helpers.TwoNamesProvider;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;

/** PackageManager's answers about an app without an icon, and its info objects in a parcel. */
public class PackageManagerTest extends android.test.InstrumentationTestCase {
	private Context context;
	private PackageManager manager;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		manager = context.getPackageManager();
	}

	private static void assertDrawn(Drawable icon) {
		assertNotNull(icon);
		assertTrue(icon.getIntrinsicWidth() > 0);
	}

	public void testAnAppWithoutAnIconGetsTheDefaultOne() throws Exception {
		ApplicationInfo app = context.getApplicationInfo();
		assertEquals(0, app.icon);
		assertDrawn(manager.getDefaultActivityIcon());
		assertDrawn(manager.getApplicationIcon(app));
		assertDrawn(manager.getApplicationIcon(context.getPackageName()));
		assertDrawn(manager.getActivityIcon(new ComponentName(context, TopActivity.class)));
		assertDrawn(app.loadIcon(manager));
	}

	public void testAnAppsSubclass() {
		PackageManager mock = new PackageManager() {
			@Override
			public boolean hasSystemFeature(String name) {
				return "mock".equals(name);
			}
		};
		assertTrue(mock.hasSystemFeature("mock"));
		assertEquals(PackageManager.PERMISSION_DENIED, mock.checkPermission("a.b", context.getPackageName()));
		PackageManager noApp = new PackageManager(null) {};
		try {
			noApp.verifyPendingInstall(1, PackageManager.VERIFICATION_ALLOW);
			fail("verified an install without the permission");
		} catch (SecurityException expected) {
		}
	}

	public void testTheGlesVersion() {
		ActivityManager activities = (ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
		assertEquals("3.0", activities.getDeviceConfigurationInfo().getGlEsVersion());
	}

	// the end of the old app after an install finds the package's next run instead
	public void testAnAppThatRunsFromWhatIsInstalledIsNoOldOne() throws Exception {
		ATLLoadedApp app = ATLLoadedAppManager.peekAppFromPackageName(context.getPackageName());
		Method endOld = ATLInstallerUi.class.getDeclaredMethod("endOld", String.class);
		endOld.setAccessible(true);
		endOld.invoke(null, context.getPackageName());
		getInstrumentation().waitForIdleSync();
		assertFalse(app.hasEnded());
	}

	// else the package's next run wouldn't close what this one had open
	public void testARunWhoseCleanUpFailsIsStillLetGo() throws Exception {
		ATLLoadedApp run = ATLLoadedApp.load(ATLLoadedAppManager.peekAppFromPackageName(context.getPackageName()).pkg);
		Method letGo = ATLLoadedApp.class.getDeclaredMethod("atlLetGo");
		letGo.setAccessible(true);
		try {
			letGo.invoke(run);
			fail("cleaned up after a run that hasn't ended");
		} catch (InvocationTargetException e) {
			assertTrue(e.getCause() instanceof IllegalStateException);
		}
		Field opened = ATLLoadedApp.class.getDeclaredField("opened");
		opened.setAccessible(true);
		Field marked = opened.getType().getDeclaredField("let_go");
		marked.setAccessible(true);
		assertTrue(marked.getBoolean(opened.get(run)));
	}

	private String receiverProcess(String name) throws Exception {
		String packageName = context.getPackageName();
		return manager.getReceiverInfo(new ComponentName(packageName, packageName + name), 0).processName;
	}

	// the manifest's application names no process
	public void testTheProcessIsNamedAfterThePackage() throws Exception {
		String packageName = context.getPackageName();
		assertEquals(packageName, context.getApplicationInfo().processName);
		assertEquals(packageName, manager.getApplicationInfo(packageName, 0).processName);
		assertEquals(packageName, manager.getActivityInfo(new ComponentName(context, TopActivity.class), 0).processName);
		assertEquals(packageName, manager.getServiceInfo(new ComponentName(context, EchoService.class), 0).processName);
		assertEquals(packageName, manager.getProviderInfo(new ComponentName(context, TwoNamesProvider.class), 0).processName);
		assertEquals(packageName, receiverProcess(".DefaultProcess"));
	}

	public void testAComponentsOwnProcess() throws Exception {
		assertEquals(context.getPackageName() + ":private", receiverProcess(".PrivateProcess"));
		assertEquals("dev.dine.appcode.shared", receiverProcess(".GlobalProcess"));
	}

	public void testProvidersOfAProcess() {
		String packageName = context.getPackageName();
		int uid = context.getApplicationInfo().uid;
		List<ProviderInfo> providers = manager.queryContentProviders(packageName, uid, 0);
		assertEquals(1, providers.size());
		assertEquals(TwoNamesProvider.class.getName(), providers.get(0).name);
	}

	public void testTheRunningProcess() {
		List<ActivityManager.RunningAppProcessInfo> running =
		    ((ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE)).getRunningAppProcesses();
		assertEquals(1, running.size());
		assertEquals(context.getPackageName(), running.get(0).processName);
		assertEquals(context.getPackageName(), getInstrumentation().getProcessName());
		final ActivityManager.RunningAppProcessInfo state = new ActivityManager.RunningAppProcessInfo();
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				ActivityManager.getMyMemoryState(state);
			}
		});
		assertEquals(context.getPackageName(), state.processName);
	}

	public void testAnActivityInfoParcels() throws Exception {
		ActivityInfo info = manager.getActivityInfo(new ComponentName(context, TopActivity.class), 0);
		ActivityInfo copy = copy(info);
		assertEquals(info.name, copy.name);
		assertEquals(context.getPackageName(), copy.applicationInfo.packageName);
	}

	public void testAComponentWithoutAnApplicationParcels() {
		ActivityInfo activity = new ActivityInfo();
		activity.name = "a.B";
		activity.configChanges = ActivityInfo.CONFIG_ORIENTATION;
		ActivityInfo copy = copy(activity);
		assertEquals("a.B", copy.name);
		assertEquals(ActivityInfo.CONFIG_ORIENTATION, copy.configChanges);
		assertNull(copy.applicationInfo);

		Parcel parcel = Parcel.obtain();
		ServiceInfo service = new ServiceInfo();
		service.permission = "p";
		service.writeToParcel(parcel, 0);
		parcel.setDataPosition(0);
		assertEquals("p", ServiceInfo.CREATOR.createFromParcel(parcel).permission);
		assertEquals(0, parcel.dataAvail());
		parcel.recycle();
	}

	public void testSeveralSignersMatchNoCertificate() throws Exception {
		Method has = PackageManager.class.getDeclaredMethod("hasCertificate", Signature[].class, byte[].class, int.class);
		has.setAccessible(true);
		Signature one = new Signature(new byte[] {1});
		Signature two = new Signature(new byte[] {2});
		byte[] certificate = one.toByteArray();
		assertEquals(true, has.invoke(null, new Signature[] {one}, certificate, PackageManager.CERT_INPUT_RAW_X509));
		assertEquals(false, has.invoke(null, new Signature[] {one, two}, certificate, PackageManager.CERT_INPUT_RAW_X509));
	}

	private static ActivityInfo copy(ActivityInfo info) {
		Parcel parcel = Parcel.obtain();
		info.writeToParcel(parcel, 0);
		parcel.setDataPosition(0);
		ActivityInfo copy = ActivityInfo.CREATOR.createFromParcel(parcel);
		assertEquals(0, parcel.dataAvail());
		parcel.recycle();
		return copy;
	}
}

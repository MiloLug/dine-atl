// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.pm.Signature;
import android.graphics.drawable.Drawable;
import android.os.Parcel;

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
		java.lang.reflect.Method has = PackageManager.class.getDeclaredMethod("hasCertificate", Signature[].class, byte[].class, int.class);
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

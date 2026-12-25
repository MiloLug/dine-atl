// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.media.AudioManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Message;
import android.os.Messenger;
import android.util.TypedValue;
import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/** Context's receivers, services, the GCM bridge and activity starts within this app. */
public class ContextTest extends android.test.InstrumentationTestCase {
	private static final String PKG = "dev.dine.framework.basics";
	private static final String ECHO = PKG + ".ECHO";
	private static final String GCM_REGISTER = "com.google.android.c2dm.intent.REGISTER";
	// longer than a posted call through the main loop takes
	private static final int SETTLE_MS = 300;

	private Context context;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		EchoService.calls.clear();
	}

	@Override
	protected void tearDown() throws Exception {
		context.stopService(new Intent(context, EchoService.class));
		super.tearDown();
	}

	private static final class Recorder extends BroadcastReceiver {
		private final List<String> heard;
		private final String name;

		Recorder(List<String> heard, String name) {
			this.heard = heard;
			this.name = name;
		}

		@Override
		public void onReceive(Context context, Intent intent) {
			heard.add(name);
		}
	}

	public void testEachServiceNameHasItsManager() {
		Object[][] services = {
		    {Context.ACCESSIBILITY_SERVICE, android.view.accessibility.AccessibilityManager.class},
		    {Context.CAPTIONING_SERVICE, android.view.accessibility.CaptioningManager.class},
		    {Context.ACTIVITY_SERVICE, android.app.ActivityManager.class},
		    {Context.ALARM_SERVICE, android.app.AlarmManager.class},
		    {Context.AUDIO_SERVICE, android.media.AudioManager.class},
		    {Context.MEDIA_ROUTER_SERVICE, android.media.MediaRouter.class},
		    {Context.BLUETOOTH_SERVICE, android.bluetooth.BluetoothManager.class},
		    {Context.DOWNLOAD_SERVICE, android.app.DownloadManager.class},
		    {Context.BATTERY_SERVICE, android.os.BatteryManager.class},
		    {Context.INPUT_SERVICE, android.hardware.input.InputManager.class},
		    {Context.DISPLAY_SERVICE, android.hardware.display.DisplayManager.class},
		    {Context.KEYGUARD_SERVICE, android.app.KeyguardManager.class},
		    {Context.LAYOUT_INFLATER_SERVICE, android.view.LayoutInflater.class},
		    {Context.NOTIFICATION_SERVICE, android.app.NotificationManager.class},
		    {Context.POWER_SERVICE, android.os.PowerManager.class},
		    {Context.SEARCH_SERVICE, android.app.SearchManager.class},
		    {Context.STORAGE_SERVICE, android.os.storage.StorageManager.class},
		    {Context.TELEPHONY_SERVICE, android.telephony.TelephonyManager.class},
		    {Context.UI_MODE_SERVICE, android.app.UiModeManager.class},
		    {Context.USB_SERVICE, android.hardware.usb.UsbManager.class},
		    {Context.WALLPAPER_SERVICE, android.app.WallpaperManager.class},
		    {Context.WIFI_SERVICE, android.net.wifi.WifiManager.class},
		    {Context.WINDOW_SERVICE, android.view.WindowManager.class},
		    {Context.USER_SERVICE, android.os.UserManager.class},
		    {Context.APP_OPS_SERVICE, android.app.AppOpsManager.class},
		    {Context.CAMERA_SERVICE, android.hardware.camera2.CameraManager.class},
		    {Context.JOB_SCHEDULER_SERVICE, android.app.job.JobScheduler.class},
		};
		for (Object[] row : services) {
			String name = (String)row[0];
			Object service = context.getSystemService(name);
			assertTrue(name + ": " + service, ((Class<?>)row[1]).isInstance(service));
		}
		assertNull(context.getSystemService("dine.no_such_service"));
	}

	/* CONFIG_MNC, not MCC: AOSP's activityInfoConfigNativeToJava swaps the two */
	public void testATypedArrayNamesTheConfigurationItDependsOn() {
		TypedArray array = context.getResources().obtainTypedArray(R.array.country);
		TypedValue value = new TypedValue();
		assertTrue(array.getValue(0, value));
		assertEquals(ActivityInfo.CONFIG_MNC, array.getChangingConfigurations());
		assertEquals(ActivityInfo.CONFIG_MNC, value.changingConfigurations);
		array.recycle();
	}

	// the behaviour spec's stub row: at least as the two-argument form
	public void testTheLongRegistrationsHear() {
		List<String> heard = new ArrayList<>();
		BroadcastReceiver withHandler = new Recorder(heard, "five");
		BroadcastReceiver withFlags = new Recorder(heard, "three");
		context.registerReceiver(withHandler, new IntentFilter(PKG + ".LONG"), null, null, 0);
		context.registerReceiver(withFlags, new IntentFilter(PKG + ".LONG"), 0);
		try {
			context.sendBroadcast(new Intent(PKG + ".LONG"));
		} finally {
			context.unregisterReceiver(withHandler);
			context.unregisterReceiver(withFlags);
		}
		assertEquals(2, heard.size());
		assertTrue(heard.containsAll(Arrays.asList("five", "three")));
	}

	// an intent that reaches the app over D-Bus carries no package
	public void testAnUnpackagedStartFindsTheServiceByAction() throws Exception {
		assertEquals(new ComponentName(PKG, PKG + ".EchoService"), context.startService(new Intent(ECHO)));
		assertEquals("create", EchoService.next());
		assertEquals("start 1", EchoService.next());
		context.startService(new Intent(ECHO));
		assertEquals("start 2", EchoService.next());
		assertTrue(context.stopService(new Intent(context, EchoService.class)));
		assertEquals("destroy", EchoService.next());
	}

	private static final class Connection implements ServiceConnection {
		final BlockingQueue<IBinder> binders = new ArrayBlockingQueue<>(2);

		@Override
		public void onServiceConnected(ComponentName name, IBinder service) {
			binders.add(service);
		}

		@Override
		public void onServiceDisconnected(ComponentName name) {}
	}

	public void testOnBindOncePerIntent() throws Exception {
		Connection first = new Connection();
		Connection second = new Connection();
		assertTrue(context.bindService(new Intent(ECHO).setPackage(PKG), first, Context.BIND_AUTO_CREATE));
		assertTrue(context.bindService(new Intent(ECHO).setPackage(PKG), second, Context.BIND_AUTO_CREATE));
		IBinder binder = first.binders.poll(5, TimeUnit.SECONDS);
		assertNotNull(binder);
		assertSame(binder, second.binders.poll(5, TimeUnit.SECONDS));
		assertEquals(Arrays.asList("create", "bind"), new ArrayList<>(EchoService.calls));
	}

	// unbindService releases nothing (:=general-todo::ATL-281=:), so holding the connection would leak it
	public void testABoundServiceDoesNotKeepItsConnection() throws Exception {
		WeakReference<Connection> connection = bindAndForget();
		for (long end = System.currentTimeMillis() + 10_000; connection.get() != null && System.currentTimeMillis() < end;) {
			Runtime.getRuntime().gc();
			Thread.sleep(50);
		}
		assertNull("the bound service keeps its connection", connection.get());
	}

	private WeakReference<Connection> bindAndForget() throws Exception {
		Connection connection = new Connection();
		assertTrue(context.bindService(new Intent(ECHO).setPackage(PKG), connection, Context.BIND_AUTO_CREATE));
		assertNotNull(connection.binders.poll(5, TimeUnit.SECONDS));
		return new WeakReference<>(connection);
	}

	// the GCM bridge: Cloud Messaging intents go to the host even when the app has the service
	public void testGcmStartsGoToTheHost() throws Exception {
		assertNull(context.startService(new Intent(GCM_REGISTER).setPackage(PKG)));
		assertNull(context.startService(new Intent(GCM_REGISTER).setPackage("com.google.android.gms")));
		Thread.sleep(SETTLE_MS);
		assertTrue("the app's own service ran: " + EchoService.calls, EchoService.calls.isEmpty());
	}

	public void testTheGcmReplyHearsTheRegistration() throws Exception {
		HandlerThread thread = new HandlerThread("gcm reply");
		thread.start();
		BlockingQueue<Message> replies = new ArrayBlockingQueue<>(4);
		Messenger reply = new Messenger(new Handler(thread.getLooper()) {
			@Override
			public void handleMessage(Message msg) {
				replies.add(Message.obtain(msg));
			}
		});
		try {
			assertNull(context.startService(new Intent(GCM_REGISTER).setPackage("com.google.android.gms").putExtra("google.messenger", reply)));
			context.sendBroadcast(new Intent("com.google.android.c2dm.intent.REGISTRATION").setPackage(PKG).putExtra("registration_id", "token"));
			Message got = replies.poll(5, TimeUnit.SECONDS);
			assertNotNull("no reply", got);
			assertEquals("token", ((Intent)got.obj).getStringExtra("registration_id"));
			assertEquals("token", got.getData().getBundle("data").getString("registration_id"));
		} finally {
			thread.quitSafely();
		}
	}

	public void testClearTopTakesTheInstance() throws Exception {
		TopActivity.created = 0;
		TopActivity top = (TopActivity)getInstrumentation().startActivitySync(new Intent(context, TopActivity.class));
		try {
			context.startActivity(new Intent(context, TopActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
			for (long end = System.currentTimeMillis() + 5000; top.new_intents == 0 && System.currentTimeMillis() < end;)
				Thread.sleep(10);
			assertEquals(1, top.new_intents);
			Thread.sleep(SETTLE_MS);
			assertEquals(1, TopActivity.created);
		} finally {
			top.finish();
		}
	}

	// ATL's natives first: an app's library of the same name doesn't replace ATL's
	public void testAtlsLibrariesComeFirst() {
		String atl = new File(System.getProperty("java.library.path").split(":")[0]).getPath();
		String app = context.getApplicationInfo().nativeLibraryDir;
		assertNotNull(app);
		// ART's DexPathList prints the directories findLibrary searches, in order
		String loader = context.getClassLoader().toString();
		String key = "nativeLibraryDirectories=[";
		int at = loader.indexOf(key);
		assertTrue(loader, at >= 0);
		List<String> dirs = Arrays.asList(loader.substring(at + key.length(), loader.indexOf(']', at)).split(", "));
		assertEquals(loader, atl, dirs.get(0));
		assertTrue(loader, dirs.indexOf(app) > 0);
	}

	public void testAudioManagerByClass() throws Exception {
		assertTrue(context.getSystemService(AudioManager.class) instanceof AudioManager);
	}

	public void testNotificationManagerByClass() throws Exception {
		assertTrue(context.getSystemService(NotificationManager.class) instanceof NotificationManager);
	}

	// an expected failure on gtk, which has notifications: the first assertion keeps the rest off the real desktop
	public void testWithNoDesktopNotificationsAreOff() throws Exception {
		NotificationManager manager = (NotificationManager)context.getSystemService(NotificationManager.class);
		assertFalse(manager.areNotificationsEnabled());
		manager.notify("tag", 1, new Notification());
		manager.cancel("tag", 1);
		manager.cancelAll();
	}

	public void testANullOverrideThrows() {
		try {
			context.createConfigurationContext((Configuration)null);
			fail("a context of no configuration");
		} catch (IllegalArgumentException expected) {
		}
	}
}

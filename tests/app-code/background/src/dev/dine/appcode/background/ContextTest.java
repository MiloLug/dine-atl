// SPDX-License-Identifier: MIT
package dev.dine.appcode.background;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.media.AudioManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Message;
import android.os.Messenger;
import dev.dine.appcode.helpers.EchoService;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/** Context's services within this app, the managers it hands out and the GCM bridge. */
public class ContextTest extends android.test.InstrumentationTestCase {
	private static final String PKG = "dev.dine.appcode.background";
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

	public void testStartsAndAStop() throws Exception {
		Intent echo = new Intent(ECHO).setPackage(PKG);
		assertEquals(new ComponentName(PKG, EchoService.class.getName()), context.startService(echo));
		assertEquals("create", EchoService.next());
		assertEquals("start 1", EchoService.next());
		context.startService(echo);
		assertEquals("start 2", EchoService.next());
		assertTrue(context.stopService(new Intent(context, EchoService.class)));
		assertEquals("destroy", EchoService.next());
	}

	// ContextImpl.validateServiceIntent, from target 21 on; an expected failure (:=bug-tracker::ATL-210=:)
	public void testAnIntentWithoutAPackageStartsNoService() {
		for (Runnable call : new Runnable[] {() -> context.startService(new Intent(ECHO)), () -> context.bindService(new Intent(ECHO), new Connection(), Context.BIND_AUTO_CREATE)}) {
			try {
				call.run();
			} catch (IllegalArgumentException e) {
				assertEquals("Service Intent must be explicit: Intent { act=" + ECHO + " }", e.getMessage());
				continue;
			}
			fail("no IllegalArgumentException");
		}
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
		context.unbindService(first);
		context.unbindService(second);
	}

	// an expected failure (:=general-todo::ATL-281=:)
	public void testAnUnbindEndsTheServiceAndLetsTheConnectionGo() throws Exception {
		WeakReference<Connection> connection = bindAndUnbind();
		for (String call = EchoService.next(); !"bind".equals(call); call = EchoService.next())
			assertEquals("create", call); // none for one that runs still
		assertEquals("unbind", EchoService.next());
		assertEquals("destroy", EchoService.next());
		for (long end = System.currentTimeMillis() + 10_000; connection.get() != null && System.currentTimeMillis() < end;) {
			Runtime.getRuntime().gc();
			Thread.sleep(50);
		}
		assertNull("something keeps the connection", connection.get());
	}

	private WeakReference<Connection> bindAndUnbind() throws Exception {
		Connection connection = new Connection();
		assertTrue(context.bindService(new Intent(ECHO).setPackage(PKG), connection, Context.BIND_AUTO_CREATE));
		assertNotNull(connection.binders.poll(5, TimeUnit.SECONDS));
		context.unbindService(connection);
		return new WeakReference<>(connection);
	}

	// Google's package isn't there; the host gets the intent
	public void testGcmStartsAnswerNull() throws Exception {
		assertNull(context.startService(new Intent(GCM_REGISTER).setPackage("com.google.android.gms")));
		Thread.sleep(SETTLE_MS);
		assertTrue("the app's own service ran: " + EchoService.calls, EchoService.calls.isEmpty());
	}

	// an expected failure (:=bug-tracker::ATL-519=:)
	public void testTheAppsOwnGcmServiceStarts() throws Exception {
		assertEquals(new ComponentName(PKG, EchoService.class.getName()), context.startService(new Intent(GCM_REGISTER).setPackage(PKG)));
		assertEquals("create", EchoService.next());
		assertEquals("start 1", EchoService.next());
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

	public void testAudioManagerByClass() throws Exception {
		assertTrue(context.getSystemService(AudioManager.class) instanceof AudioManager);
	}

	public void testNotificationManagerByClass() throws Exception {
		assertTrue(context.getSystemService(NotificationManager.class) instanceof NotificationManager);
	}
}

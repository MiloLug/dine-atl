// SPDX-License-Identifier: MIT
package dev.dine.appcode.installer;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.content.pm.VersionedPackage;
import android.os.Handler;
import android.os.HandlerThread;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/** Install sessions up to the user's answer; what an answer installs is the package suite's. */
public class InstallSessionTest extends android.test.InstrumentationTestCase {
	private static final String STATUS = "dev.dine.appcode.installer.STATUS";

	private final BlockingQueue<Intent> statuses = new ArrayBlockingQueue<>(8);
	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override
		public void onReceive(Context context, Intent intent) {
			statuses.add(intent);
		}
	};
	private Context context;
	private PackageInstaller installer;
	private int id;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		context.registerReceiver(receiver, new IntentFilter(STATUS));
		installer = context.getPackageManager().getPackageInstaller();
		id = installer.createSession(new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL));
	}

	@Override
	protected void tearDown() throws Exception {
		context.unregisterReceiver(receiver);
		if (installer.getSessionInfo(id) != null)
			installer.abandonSession(id);
		super.tearDown();
	}

	private static void write(PackageInstaller.Session session, String name, long offset, String text) throws IOException {
		try (OutputStream out = session.openWrite(name, offset, -1)) {
			out.write(text.getBytes());
			session.fsync(out);
		}
	}

	private void commit(PackageInstaller.Session session) {
		session.commit(PendingIntent.getBroadcast(context, id, new Intent(STATUS).setPackage(context.getPackageName()), 0).getIntentSender());
	}

	private Intent status() throws InterruptedException {
		Intent status = statuses.poll(5, TimeUnit.SECONDS);
		assertNotNull("no status", status);
		assertEquals(id, status.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1));
		return status;
	}

	private void assertRefusedAsInvalid() throws InterruptedException {
		Intent status = status();
		assertEquals(PackageInstaller.STATUS_FAILURE_INVALID, status.getIntExtra(PackageInstaller.EXTRA_STATUS, 99));
		assertNotNull(status.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
		assertNull("the session ended", installer.getSessionInfo(id));
	}

	public void testNames() throws Exception {
		try (PackageInstaller.Session session = installer.openSession(id)) {
			for (String name : new String[] {"", ".hidden", "..", "a/b", "/a"}) {
				try {
					session.openWrite(name, 0, -1);
					fail("opened '" + name + "'");
				} catch (IllegalArgumentException expected) {
				}
			}
			write(session, "a.apk", 0, "one");
			write(session, "b.apk", 0, "two");
			assertEquals(Arrays.asList("a.apk", "b.apk"), Arrays.asList(session.getNames()));
		}
	}

	public void testAWriteAtAnOffsetContinues() throws Exception {
		try (PackageInstaller.Session session = installer.openSession(id)) {
			write(session, "a.apk", 0, "one two");
			write(session, "a.apk", 4, "six");
			byte[] read = new byte[16];
			try (InputStream in = session.openRead("a.apk")) {
				assertEquals("one six", new String(read, 0, in.read(read)));
			}
		}
	}

	public void testNoFileIsInvalid() throws Exception {
		try (PackageInstaller.Session session = installer.openSession(id)) {
			commit(session);
		}
		assertRefusedAsInvalid();
	}

	public void testWhatIsNoApkIsInvalid() throws Exception {
		try (PackageInstaller.Session session = installer.openSession(id)) {
			write(session, "base.apk", 0, "no zip");
			commit(session);
			assertRefusedAsInvalid();
			try {
				session.openWrite("late.apk", 0, -1);
				fail("wrote after the commit");
			} catch (SecurityException expected) {
			}
		}
	}

	public void testAnOpenFileStopsTheCommit() throws Exception {
		try (PackageInstaller.Session session = installer.openSession(id);
		     OutputStream out = session.openWrite("base.apk", 0, -1)) {
			commit(session);
			fail("committed with a file open");
		} catch (SecurityException expected) {
			assertEquals("Files still open", expected.getMessage());
		}
	}

	public void testAnotherVersionIsNotUninstalled() throws Exception {
		String name = context.getPackageName();
		long version = context.getPackageManager().getPackageInfo(name, 0).getLongVersionCode();
		PendingIntent sent = PendingIntent.getBroadcast(context, id, new Intent(STATUS).setPackage(name), 0);
		installer.uninstall(new VersionedPackage(name, version + 1), sent.getIntentSender());
		Intent status = statuses.poll(5, TimeUnit.SECONDS);
		assertNotNull("no status", status);
		assertEquals(PackageInstaller.STATUS_FAILURE, status.getIntExtra(PackageInstaller.EXTRA_STATUS, 99));
		assertEquals(name, status.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME));
	}

	public void testTheInstallerSeesOneSessionObject() {
		PackageInstaller.Session session = PackageInstaller.session(id);
		assertNotNull(session);
		assertSame(session, PackageInstaller.session(id));
		installer.abandonSession(id);
		assertNull(PackageInstaller.session(id));
	}

	public void testCallbacks() throws Exception {
		HandlerThread thread = new HandlerThread("session callbacks");
		thread.start();
		List<String> heard = new CopyOnWriteArrayList<>();
		BlockingQueue<Integer> ended = new ArrayBlockingQueue<>(8);
		PackageInstaller.SessionCallback callback = new PackageInstaller.SessionCallback() {
			@Override
			public void onCreated(int session) {
				heard.add("created");
			}

			@Override
			public void onBadgingChanged(int session) {
				if (session == id)
					heard.add("badging");
			}

			@Override
			public void onActiveChanged(int session, boolean active) {
				if (session == id)
					heard.add(active ? "active" : "inactive");
			}

			@Override
			public void onProgressChanged(int session, float progress) {}

			@Override
			public void onFinished(int session, boolean success) {
				heard.add("finished " + success);
				ended.add(session);
			}
		};
		installer.registerSessionCallback(callback, new Handler(thread.getLooper()));
		try {
			PackageInstaller.Session session = installer.openSession(id);
			assertTrue(installer.getSessionInfo(id).isActive());
			installer.updateSessionAppLabel(id, "label");
			assertEquals("label", installer.getSessionInfo(id).getAppLabel());
			session.close();
			session.close();
			assertFalse(installer.getSessionInfo(id).isActive());
			session.abandon();
			assertEquals((Integer)id, ended.poll(5, TimeUnit.SECONDS));
			assertEquals(Arrays.asList("active", "badging", "inactive", "finished false"), heard);
		} finally {
			installer.unregisterSessionCallback(callback);
			thread.quitSafely();
		}
	}
}

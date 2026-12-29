// SPDX-License-Identifier: MIT
package dev.dine.appcode.isolation.target29;

import android.atl.ATLLoadedApp;
import android.atl.ATLTestHooks;
import android.os.Looper;
import java.lang.ref.CleanupDomain;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import junit.framework.TestCase;

// the app's objects are finalized and cleaned on a thread of the app, which sees it
public class CleanupTest extends TestCase {
	static volatile String finalizedIn;
	static volatile boolean finalizerHasLooper;

	static class Finalizable {
		final CountDownLatch done;

		Finalizable(CountDownLatch done) {
			this.done = done;
		}

		@Override
		protected void finalize() {
			finalizedIn = Thread.currentThread().getThreadGroup().getName();
			finalizerHasLooper = Looper.getMainLooper() != null;
			done.countDown();
		}
	}

	public void testFinalizerRunsInTheApp() throws Exception {
		CountDownLatch done = new CountDownLatch(1);
		makeFinalizable(done);
		collectUntil(done);
		assertEquals("dev.dine.appcode.isolation.target29", finalizedIn);
		assertTrue(finalizerHasLooper);
	}

	// made on a thread of no app: the class's loader names the app
	public void testFinalizerOfAnObjectMadeOutsideTheApp() throws Exception {
		final CountDownLatch done = new CountDownLatch(1);
		final ATLLoadedApp[] app = new ATLLoadedApp[1];
		// libcore's hidden constructor for a thread of no app
		Thread maker = new Thread(new Runnable() {
			public void run() {
				app[0] = ATLLoadedApp.ofCurrentThread();
				makeFinalizable(done);
			}
		}, "no app", 0);
		maker.start();
		maker.join();
		assertNull(app[0]);
		collectUntil(done);
		assertEquals("dev.dine.appcode.isolation.target29", finalizedIn);
	}

	// a group made before the app's start hands its domain on
	public void testThreadsOfAnAppThatHasNotStartedHaveItsDomain() throws Exception {
		ATLLoadedApp other = ATLTestHooks.newApp(ATLLoadedApp.ofCurrentThread().pkg);
		try {
			CleanupDomain domain = domainIn(other.group);
			assertNotNull(domain);
			assertNotSame(Thread.currentCleanupDomain(), domain);
			assertSame(domain, domainIn(new ThreadGroup(other.group, "sub")));
		} finally {
			ATLTestHooks.endApp(other);
		}
	}

	private static CleanupDomain domainIn(ThreadGroup group) throws InterruptedException {
		final CleanupDomain[] domain = new CleanupDomain[1];
		Thread thread = new Thread(group, new Runnable() {
			public void run() {
				domain[0] = Thread.currentCleanupDomain();
			}
		});
		thread.start();
		thread.join();
		return domain[0];
	}

	public void testCleanerRunsInTheApp() throws Exception {
		CountDownLatch done = new CountDownLatch(1);
		String[] cleanedIn = new String[1];
		makeCleaner(done, cleanedIn);
		collectUntil(done);
		assertEquals("dev.dine.appcode.isolation.target29", cleanedIn[0]);
	}

	private static void makeFinalizable(CountDownLatch done) {
		new Finalizable(done);
	}

	// sun.misc.Cleaner isn't on the test APK's compile class path
	private static void makeCleaner(final CountDownLatch done, final String[] cleanedIn) throws Exception {
		Class.forName("sun.misc.Cleaner").getMethod("create", Object.class, Runnable.class).invoke(null, new Object(), new Runnable() {
			public void run() {
				cleanedIn[0] = Thread.currentThread().getThreadGroup().getName();
				done.countDown();
			}
		});
	}

	private static void collectUntil(CountDownLatch done) throws InterruptedException {
		for (int i = 0; i < 50 && !done.await(100, TimeUnit.MILLISECONDS); i++) {
			Runtime.getRuntime().gc();
			System.runFinalization();
		}
	}
}

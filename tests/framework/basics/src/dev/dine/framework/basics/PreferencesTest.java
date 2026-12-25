// SPDX-License-Identifier: MIT
package dev.dine.framework.basics;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import android.system.ErrnoException;
import java.io.File;
import java.io.FileDescriptor;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import libcore.io.ForwardingOs;
import libcore.io.Libcore;
import libcore.io.Os;

public class PreferencesTest extends android.test.InstrumentationTestCase {
	// two instances of one name would each write their own map to the file, and one write would lose the other's keys
	public void testOneInstanceUnderConcurrentFirstUse() throws Exception {
		final Context context = getInstrumentation().getTargetContext();
		ExecutorService pool = Executors.newFixedThreadPool(8);
		try {
			for (int round = 0; round < 50; round++) {
				final String name = "race_" + round;
				final CountDownLatch start = new CountDownLatch(1);
				List<Future<SharedPreferences>> got = new ArrayList<>();
				for (int i = 0; i < 8; i++) {
					got.add(pool.submit(new Callable<SharedPreferences>() {
						public SharedPreferences call() throws Exception {
							start.await();
							return context.getSharedPreferences(name, 0);
						}
					}));
				}
				start.countDown();
				SharedPreferences first = got.get(0).get();
				for (Future<SharedPreferences> prefs : got)
					assertSame(name, first, prefs.get());
			}
		} finally {
			pool.shutdownNow();
		}
	}

	public void testListenersHearOfEachChangeOnTheMainThread() throws Exception {
		SharedPreferences prefs = getInstrumentation().getTargetContext().getSharedPreferences("listeners", 0);
		prefs.edit().clear().putString("kept", "same").commit();
		getInstrumentation().waitForIdleSync();
		final BlockingQueue<String> changes = new LinkedBlockingQueue<>();
		SharedPreferences.OnSharedPreferenceChangeListener listener = new SharedPreferences.OnSharedPreferenceChangeListener() {
			@Override
			public void onSharedPreferenceChanged(SharedPreferences changed, String key) {
				changes.add(key + (Looper.myLooper() == Looper.getMainLooper() ? "" : " off the main thread"));
			}
		};
		prefs.registerOnSharedPreferenceChangeListener(listener);
		prefs.edit().putString("kept", "same").putInt("applied", 1).apply();
		assertEquals("applied", changes.poll(5, TimeUnit.SECONDS));
		prefs.edit().remove("applied").commit();
		assertEquals("applied", changes.poll(5, TimeUnit.SECONDS));
		prefs.unregisterOnSharedPreferenceChangeListener(listener);
		prefs.edit().putInt("applied", 2).commit();
		assertNull(changes.poll(300, TimeUnit.MILLISECONDS));
	}

	/** Counts and holds back the syncs of one file: other suites of the VM may commit meanwhile. */
	private static final class Syncs extends ForwardingOs {
		private final File file;
		final AtomicInteger count = new AtomicInteger();
		final CountDownLatch entered = new CountDownLatch(1);
		final CountDownLatch release = new CountDownLatch(1);

		Syncs(Os os, File file) {
			super(os);
			this.file = file;
		}

		@Override
		public void fsync(FileDescriptor fd) throws ErrnoException {
			if (!file.exists() || fstat(fd).st_ino != stat(file.getPath()).st_ino) {
				super.fsync(fd);
				return;
			}
			count.incrementAndGet();
			entered.countDown();
			try {
				release.await(10, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
			super.fsync(fd);
		}
	}

	private static boolean contains(File file, String text) throws Exception {
		return file.exists() && new String(Files.readAllBytes(file.toPath()), "UTF-8").contains(text);
	}

	public void testApplyNeverWaitsForASync() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		final SharedPreferences prefs = context.getSharedPreferences("syncs", 0);
		File file = new File(context.getApplicationInfo().dataDir, "shared_prefs/syncs.xml");
		ExecutorService pool = Executors.newFixedThreadPool(2);
		Os os = Libcore.os;
		Syncs syncs = new Syncs(os, file);
		Libcore.os = syncs;
		try {
			prefs.edit().putString("a", "applied alone").apply();
			assertEquals(0, syncs.count.get());
			assertTrue(contains(file, "applied alone"));

			Future<Boolean> commit = pool.submit(new Callable<Boolean>() {
				public Boolean call() {
					return prefs.edit().putString("b", "committed").commit();
				}
			});
			assertTrue("no sync in commit()", syncs.entered.await(5, TimeUnit.SECONDS));
			Future<?> apply = pool.submit(new Runnable() {
				public void run() {
					prefs.edit().putString("c", "older").apply();
					prefs.edit().putString("c", "applied meanwhile").apply();
				}
			});
			apply.get(5, TimeUnit.SECONDS);
			assertEquals("applied meanwhile", prefs.getString("c", null));
			syncs.release.countDown();
			assertTrue(commit.get(5, TimeUnit.SECONDS));
			assertTrue(contains(file, "committed"));
			assertTrue("the commit's thread writes it", contains(file, "applied meanwhile"));
			assertEquals(1, syncs.count.get());
			assertTrue(prefs.edit().commit());
			assertEquals("a commit syncs what apply() wrote", 2, syncs.count.get());
			assertTrue(prefs.edit().commit());
			assertEquals(2, syncs.count.get());
		} finally {
			syncs.release.countDown();
			Libcore.os = os;
			pool.shutdownNow();
		}
	}
}

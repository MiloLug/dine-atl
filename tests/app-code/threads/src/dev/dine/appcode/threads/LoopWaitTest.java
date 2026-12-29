// SPDX-License-Identifier: MIT
package dev.dine.appcode.threads;

import android.os.Debug;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/* A loop's waits last, on next to no CPU time (a wait that returns at once spins through them), and end when a message
 * comes from another thread. */
public class LoopWaitTest extends android.test.InstrumentationTestCase {
	private static final int WAIT_MS = 5000, PAUSE_MS = 50, CPU_MS = 10;

	private HandlerThread worker;
	private Handler work;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		worker = new HandlerThread("loop-wait");
		worker.start();
		work = new Handler(worker.getLooper());
	}

	@Override
	protected void tearDown() throws Exception {
		worker.quit();
		super.tearDown();
	}

	private final class Wait {
		private long start, cpu, ms, cpuMs;
		private final CountDownLatch ended = new CountDownLatch(1);

		// on the thread whose loop waits
		void begin() {
			start = SystemClock.uptimeMillis();
			cpu = Debug.threadCpuTimeNanos();
		}

		void end() {
			ms = SystemClock.uptimeMillis() - start;
			cpuMs = (Debug.threadCpuTimeNanos() - cpu) / 1000000;
			ended.countDown();
		}

		void check() throws InterruptedException {
			assertTrue("no message ended the wait", ended.await(WAIT_MS, TimeUnit.MILLISECONDS));
			assertTrue("a wait of " + ms + " ms took " + cpuMs + " ms of CPU", ms >= PAUSE_MS && cpuMs < CPU_MS);
		}
	}

	private void waitUntilIdle(Looper looper) throws InterruptedException {
		for (int waited = 0; !looper.getQueue().isIdle() || !looper.isIdling(); waited += 10) {
			assertTrue("the loop never idles", waited < WAIT_MS);
			Thread.sleep(10);
		}
	}

	public void testATimedWait() throws Exception {
		Wait wait = new Wait();
		work.post(() -> {
			wait.begin();
			work.postDelayed(wait::end, PAUSE_MS);
		});
		wait.check();
	}

	public void testAMessageWakesAWorkersUntimedWait() throws Exception {
		Wait wait = new Wait();
		work.post(wait::begin);
		waitUntilIdle(worker.getLooper());
		Thread.sleep(PAUSE_MS);
		work.post(wait::end);
		wait.check();
	}

	public void testAMessageWakesTheMainLoopsUntimedWait() throws Exception {
		Handler main = new Handler(Looper.getMainLooper());
		getInstrumentation().waitForIdleSync();
		Wait wait = new Wait();
		main.post(() -> {
			wait.begin();
			work.postDelayed(() -> main.post(wait::end), PAUSE_MS);
		});
		wait.check();
	}

	public void testQuitSafelyEndsAWaitingLoop() throws Exception {
		waitUntilIdle(worker.getLooper());
		worker.quitSafely();
		worker.join(WAIT_MS);
		assertFalse(worker.isAlive());
	}
}

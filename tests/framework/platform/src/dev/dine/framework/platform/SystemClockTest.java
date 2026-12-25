// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.os.SystemClock;

public class SystemClockTest extends junit.framework.TestCase {
	private static volatile long sink;

	// CPU time of this thread, not wall time: the machine may be busy
	private static void burn(long threadMillis) {
		long end = SystemClock.currentThreadTimeMillis() + threadMillis;
		while (SystemClock.currentThreadTimeMillis() < end)
			sink++;
	}

	// Choreographer schedules from one against the other
	public void testUptimeIsNanoTimesClock() {
		long before = System.nanoTime() / 1000000;
		long uptime = SystemClock.uptimeMillis();
		long after = System.nanoTime() / 1000000;
		assertTrue(before + " <= " + uptime + " <= " + after, before <= uptime && uptime <= after);
	}

	public void testElapsedRealtimeCountsFromBootToo() {
		long uptime = SystemClock.uptimeMillis();
		long elapsed = SystemClock.elapsedRealtime();
		assertTrue(elapsed + " >= " + uptime, elapsed >= uptime);
	}

	public void testElapsedRealtimeInBothUnits() {
		long before = SystemClock.elapsedRealtime();
		long nanos = SystemClock.elapsedRealtimeNanos() / 1000000;
		long after = SystemClock.elapsedRealtime();
		assertTrue(before + " <= " + nanos + " <= " + after, before <= nanos && nanos <= after);
	}

	public void testClocksRunInSleep() throws Exception {
		long uptime = SystemClock.uptimeMillis(), elapsed = SystemClock.elapsedRealtime();
		Thread.sleep(50);
		assertTrue(SystemClock.uptimeMillis() - uptime >= 50);
		assertTrue(SystemClock.elapsedRealtime() - elapsed >= 50);
	}

	public void testThreadTimeGrowsUnderLoadAndNotInSleep() throws Exception {
		long start = SystemClock.currentThreadTimeMillis();
		Thread.sleep(300);
		long slept = SystemClock.currentThreadTimeMillis() - start;
		assertTrue("slept for " + slept + " ms of CPU", slept < 150);
		long wall = SystemClock.uptimeMillis();
		burn(30);
		assertTrue("30 ms of CPU take as long at least", SystemClock.uptimeMillis() - wall >= 29);
	}

	public void testThreadTimeInMicroseconds() {
		long before = SystemClock.currentThreadTimeMillis();
		long micros = SystemClock.currentThreadTimeMicro() / 1000;
		long after = SystemClock.currentThreadTimeMillis();
		assertTrue(before + " <= " + micros + " <= " + after, before <= micros && micros <= after);
	}

	public void testCurrentTimeInMicroseconds() {
		long before = System.currentTimeMillis();
		long micros = SystemClock.currentTimeMicro() / 1000;
		long after = System.currentTimeMillis();
		assertTrue(before + " <= " + micros + " <= " + after, before <= micros && micros <= after);
	}

	// an Android app may not set the clock
	public void testSetCurrentTimeIsRefused() {
		long now = System.currentTimeMillis();
		assertFalse(SystemClock.setCurrentTimeMillis(now - 3600000));
		assertTrue(System.currentTimeMillis() >= now);
	}
}

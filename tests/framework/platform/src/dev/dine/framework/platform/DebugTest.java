// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.os.Debug;

public class DebugTest extends junit.framework.TestCase {
	private static volatile long sink;

	public void testTheRuntimeReportsItsGcCount() {
		String count = Debug.getRuntimeStat("art.gc.gc-count");
		assertNotNull(count);
		assertTrue(count, Long.parseLong(count) >= 0);
		assertNotNull(Debug.getRuntimeStats().get("art.gc.gc-count"));
	}

	public void testThreadCpuTimeGrowsWithWork() {
		long before = Debug.threadCpuTimeNanos();
		long end = System.nanoTime() + 50000000;
		while (System.nanoTime() < end)
			sink++;
		long spent = Debug.threadCpuTimeNanos() - before;
		assertTrue(spent + " ns", spent > 0);
	}
}

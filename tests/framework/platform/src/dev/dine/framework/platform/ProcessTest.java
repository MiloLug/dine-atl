// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.os.Process;
import android.os.SystemClock;

public class ProcessTest extends junit.framework.TestCase {
	public void testCpuTimeGrowsUnderLoad() {
		long start = Process.getElapsedCpuTime();
		assertTrue(start > 0);
		long end = SystemClock.currentThreadTimeMillis() + 50;
		while (SystemClock.currentThreadTimeMillis() < end) {
		}
		long grown = Process.getElapsedCpuTime() - start;
		assertTrue("50 ms of one thread are in the process's " + grown, grown >= 49);
	}

	// else each open file and database keeps the stack of its opener
	public void testCloseGuardsAreOff() throws Exception {
		assertEquals(false, Class.forName("dalvik.system.CloseGuard").getMethod("isEnabled").invoke(null));
	}

	public void testANewThreadsPriority() throws Exception {
		final int[] priority = {-1000};
		Thread thread = new Thread() {
			@Override
			public void run() {
				priority[0] = Process.getThreadPriority(Process.myTid());
			}
		};
		thread.start();
		thread.join();
		assertEquals(Process.THREAD_PRIORITY_DEFAULT, priority[0]);
	}

	// above Linux's largest thread id, 2^22
	public void testAnUnknownThreadsPriority() {
		try {
			fail("priority " + Process.getThreadPriority(Integer.MAX_VALUE));
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testIs64Bit() {
		assertTrue(Process.is64Bit());
	}
}

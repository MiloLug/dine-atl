// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;

public class PowerManagerTest extends android.test.InstrumentationTestCase {
	private PowerManager.WakeLock lock() {
		PowerManager power = (PowerManager)getInstrumentation().getTargetContext().getSystemService(Context.POWER_SERVICE);
		return power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "test");
	}

	public void testReleaseWithFlagsReleases() {
		PowerManager.WakeLock lock = lock();
		lock.acquire();
		lock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY);
		assertFalse(lock.isHeld());
	}

	public void testALockCountsItsAcquires() {
		PowerManager.WakeLock lock = lock();
		lock.acquire();
		lock.acquire();
		lock.release();
		assertTrue(lock.isHeld());
		lock.release();
		assertFalse(lock.isHeld());
		try {
			lock.release();
			fail();
		} catch (RuntimeException e) {
			assertEquals("WakeLock under-locked test", e.getMessage());
		}
	}

	public void testAnUncountedLockGoesOnOneRelease() {
		PowerManager.WakeLock lock = lock();
		lock.setReferenceCounted(false);
		lock.acquire();
		lock.acquire();
		lock.release();
		assertFalse(lock.isHeld());
	}

	public void testATimeoutReleases() {
		PowerManager.WakeLock lock = lock();
		lock.acquire(20);
		assertTrue(lock.isHeld());
		long end = SystemClock.uptimeMillis() + 5000;
		while (lock.isHeld() && SystemClock.uptimeMillis() < end)
			SystemClock.sleep(10);
		assertFalse(lock.isHeld());
	}

	public void testABadLevelThrows() {
		PowerManager power = (PowerManager)getInstrumentation().getTargetContext().getSystemService(Context.POWER_SERVICE);
		try {
			power.newWakeLock(0, "test");
			fail();
		} catch (IllegalArgumentException e) {
		}
	}
}

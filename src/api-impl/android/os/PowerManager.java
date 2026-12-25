/* Portions Copyright (C) 2007 The Android Open Source Project, from core/java/android/os/PowerManager.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.os;

import java.util.concurrent.Executor;

/* No power state reaches the OS: wake locks only count (general-todo ATL-184), and the state
 * queries answer an awake, unrestricted device (ATL-299). ContextImpl makes a new one per call. */
public final class PowerManager {
	public static final int PARTIAL_WAKE_LOCK = 0x00000001;
	public static final int SCREEN_DIM_WAKE_LOCK = 0x00000006;
	public static final int SCREEN_BRIGHT_WAKE_LOCK = 0x0000000a;
	public static final int FULL_WAKE_LOCK = 0x0000001a;
	public static final int PROXIMITY_SCREEN_OFF_WAKE_LOCK = 0x00000020;
	/** @hide */
	public static final int DOZE_WAKE_LOCK = 0x00000040;
	/** @hide */
	public static final int DRAW_WAKE_LOCK = 0x00000080;
	/** @hide */
	public static final int WAKE_LOCK_LEVEL_MASK = 0x0000ffff;
	public static final int ACQUIRE_CAUSES_WAKEUP = 0x10000000;
	public static final int ON_AFTER_RELEASE = 0x20000000;
	/** @hide */
	public static final int UNIMPORTANT_FOR_LOGGING = 0x40000000;
	public static final int RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY = 1 << 0;
	/** @hide */
	public static final int RELEASE_FLAG_TIMEOUT = 1 << 16;

	public static final int LOCATION_MODE_NO_CHANGE = 0;
	public static final int LOCATION_MODE_GPS_DISABLED_WHEN_SCREEN_OFF = 1;
	public static final int LOCATION_MODE_ALL_DISABLED_WHEN_SCREEN_OFF = 2;
	public static final int LOCATION_MODE_FOREGROUND_ONLY = 3;
	public static final int LOCATION_MODE_THROTTLE_REQUESTS_WHEN_SCREEN_OFF = 4;

	public static final int THERMAL_STATUS_NONE = 0;
	public static final int THERMAL_STATUS_LIGHT = 1;
	public static final int THERMAL_STATUS_MODERATE = 2;
	public static final int THERMAL_STATUS_SEVERE = 3;
	public static final int THERMAL_STATUS_CRITICAL = 4;
	public static final int THERMAL_STATUS_EMERGENCY = 5;
	public static final int THERMAL_STATUS_SHUTDOWN = 6;

	public static final String ACTION_POWER_SAVE_MODE_CHANGED = "android.os.action.POWER_SAVE_MODE_CHANGED";
	public static final String ACTION_DEVICE_IDLE_MODE_CHANGED = "android.os.action.DEVICE_IDLE_MODE_CHANGED";

	public PowerManager() {}

	public WakeLock newWakeLock(int levelAndFlags, String tag) {
		validateWakeLockParameters(levelAndFlags, tag);
		return new WakeLock(levelAndFlags, tag);
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	/** @hide */
	public static void validateWakeLockParameters(int levelAndFlags, String tag) {
		switch (levelAndFlags & WAKE_LOCK_LEVEL_MASK) {
			case PARTIAL_WAKE_LOCK:
			case SCREEN_DIM_WAKE_LOCK:
			case SCREEN_BRIGHT_WAKE_LOCK:
			case FULL_WAKE_LOCK:
			case PROXIMITY_SCREEN_OFF_WAKE_LOCK:
			case DOZE_WAKE_LOCK:
			case DRAW_WAKE_LOCK:
				break;
			default:
				throw new IllegalArgumentException("Must specify a valid wake lock level.");
		}
		if (tag == null) {
			throw new IllegalArgumentException("The tag must not be null.");
		}
	}

	public boolean isWakeLockLevelSupported(int level) {
		return false;
	}

	@Deprecated
	public boolean isScreenOn() {
		return isInteractive();
	}

	public boolean isInteractive() {
		return true;
	}

	public boolean isPowerSaveMode() {
		return false;
	}

	public int getLocationPowerSaveMode() {
		return LOCATION_MODE_NO_CHANGE;
	}

	public boolean isDeviceIdleMode() {
		return false;
	}

	public boolean isIgnoringBatteryOptimizations(String packageName) {
		return true;
	}

	public boolean isSustainedPerformanceModeSupported() {
		return false;
	}

	public int getCurrentThermalStatus() {
		return THERMAL_STATUS_NONE;
	}

	/* The status never changes, so a listener is never called. */
	public void addThermalStatusListener(OnThermalStatusChangedListener listener) {
		if (listener == null)
			throw new NullPointerException("listener cannot be null");
	}

	public void addThermalStatusListener(Executor executor, OnThermalStatusChangedListener listener) {
		if (listener == null)
			throw new NullPointerException("listener cannot be null");
		if (executor == null)
			throw new NullPointerException("executor cannot be null");
	}

	public void removeThermalStatusListener(OnThermalStatusChangedListener listener) {
		if (listener == null)
			throw new NullPointerException("listener cannot be null");
	}

	public void reboot(String reason) {
		throw new SecurityException("reboot needs android.permission.REBOOT");
	}

	/** @hide an app holds no DEVICE_POWER */
	public void goToSleep(long time) {
		throw new SecurityException("goToSleep needs android.permission.DEVICE_POWER");
	}

	/** @hide */
	public void userActivity(long when, boolean noChangeLights) {}

	public interface OnThermalStatusChangedListener {
		void onThermalStatusChanged(int status);
	}

	/* AOSP's reference counting; acquire(long)'s release runs on the app's main loop. */
	public final class WakeLock {
		private final int flags;
		private String tag;
		private int internalCount;
		private int externalCount;
		private boolean refCounted = true;
		private boolean held;
		private Handler handler;
		private final Runnable releaser = new Runnable() {
			public void run() {
				release(RELEASE_FLAG_TIMEOUT);
			}
		};

		WakeLock(int flags, String tag) {
			this.flags = flags;
			this.tag = tag;
		}

		public void setReferenceCounted(boolean value) {
			synchronized (this) {
				refCounted = value;
			}
		}

		public void acquire() {
			synchronized (this) {
				acquireLocked();
			}
		}

		/* Off-app, where there is no main loop, the lock is held with no timeout. */
		public void acquire(long timeout) {
			synchronized (this) {
				acquireLocked();
				if (handler == null && Looper.getMainLooper() != null)
					handler = new Handler(Looper.getMainLooper());
				if (handler != null)
					handler.postDelayed(releaser, timeout);
			}
		}

		/* Copyright (C) 2007 The Android Open Source Project */
		private void acquireLocked() {
			internalCount++;
			externalCount++;
			if (!refCounted || internalCount == 1) {
				if (handler != null)
					handler.removeCallbacks(releaser);
				held = true;
			}
		}

		public void release() {
			release(0);
		}

		/* Copyright (C) 2007 The Android Open Source Project */
		public void release(int flags) {
			synchronized (this) {
				if (internalCount > 0) {
					// internal count must only be decreased if it is > 0 or state of
					// the WakeLock object is broken.
					internalCount--;
				}
				if ((flags & RELEASE_FLAG_TIMEOUT) == 0) {
					externalCount--;
				}
				if (!refCounted || internalCount == 0) {
					if (handler != null)
						handler.removeCallbacks(releaser);
					held = false;
				}
				if (refCounted && externalCount < 0) {
					throw new RuntimeException("WakeLock under-locked " + tag);
				}
			}
		}

		public boolean isHeld() {
			synchronized (this) {
				return held;
			}
		}

		public void setWorkSource(WorkSource ws) {}

		/** @hide */
		public void setTag(String tag) {
			this.tag = tag;
		}

		/** @hide */
		public String getTag() {
			return tag;
		}

		@Override
		public String toString() {
			synchronized (this) {
				return "WakeLock{" + Integer.toHexString(System.identityHashCode(this)) + " held=" + held + ", refCount=" + internalCount + "}";
			}
		}
	}
}

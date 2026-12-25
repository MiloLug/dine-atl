/* Portions Copyright (C) 2007 The Android Open Source Project, from core/java/android/os/Debug.java at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.os;

import dalvik.system.VMDebug;
import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/* The VM's figures, tracing and heap dumps come from VMDebug as in AOSP; what AOSP reads from the
 * kernel, malloc and Binder is zero, and no debugger is waited for (general-todo ATL-295). */
public final class Debug {
	public static final int TRACE_COUNT_ALLOCS = VMDebug.TRACE_COUNT_ALLOCS;

	public static final int SHOW_FULL_DETAIL = 1;
	public static final int SHOW_CLASSLOADER = (1 << 1);
	public static final int SHOW_INITIALIZED = (1 << 2);

	private static final String DEFAULT_TRACE_BODY = "dmtrace";
	private static final String DEFAULT_TRACE_EXTENSION = ".trace";

	private Debug() {}

	/* Nothing fills it in: every figure is zero. */
	public static class MemoryInfo {
		public int dalvikPss;
		public int dalvikSwappablePss;
		public int dalvikRss;
		public int dalvikPrivateDirty;
		public int dalvikSharedDirty;
		public int dalvikPrivateClean;
		public int dalvikSharedClean;
		public int dalvikSwappedOut;
		public int dalvikSwappedOutPss;
		public int nativePss;
		public int nativeSwappablePss;
		public int nativeRss;
		public int nativePrivateDirty;
		public int nativeSharedDirty;
		public int nativePrivateClean;
		public int nativeSharedClean;
		public int nativeSwappedOut;
		public int nativeSwappedOutPss;
		public int otherPss;
		public int otherSwappablePss;
		public int otherRss;
		public int otherPrivateDirty;
		public int otherSharedDirty;
		public int otherPrivateClean;
		public int otherSharedClean;
		public int otherSwappedOut;
		public int otherSwappedOutPss;
		public boolean hasSwappedOutPss;

		public MemoryInfo() {}

		/* Copyright (C) 2007 The Android Open Source Project */
		public int getTotalPss() {
			return dalvikPss + nativePss + otherPss + getTotalSwappedOutPss();
		}

		/* Copyright (C) 2007 The Android Open Source Project */
		public int getTotalUss() {
			return dalvikPrivateClean + dalvikPrivateDirty + nativePrivateClean + nativePrivateDirty + otherPrivateClean + otherPrivateDirty;
		}

		/* Copyright (C) 2007 The Android Open Source Project */
		public int getTotalSwappablePss() {
			return dalvikSwappablePss + nativeSwappablePss + otherSwappablePss;
		}

		/* Copyright (C) 2007 The Android Open Source Project */
		public int getTotalRss() {
			return dalvikRss + nativeRss + otherRss;
		}

		/* Copyright (C) 2007 The Android Open Source Project */
		public int getTotalPrivateDirty() {
			return dalvikPrivateDirty + nativePrivateDirty + otherPrivateDirty;
		}

		/* Copyright (C) 2007 The Android Open Source Project */
		public int getTotalSharedDirty() {
			return dalvikSharedDirty + nativeSharedDirty + otherSharedDirty;
		}

		/* Copyright (C) 2007 The Android Open Source Project */
		public int getTotalPrivateClean() {
			return dalvikPrivateClean + nativePrivateClean + otherPrivateClean;
		}

		/* Copyright (C) 2007 The Android Open Source Project */
		public int getTotalSharedClean() {
			return dalvikSharedClean + nativeSharedClean + otherSharedClean;
		}

		/* Copyright (C) 2007 The Android Open Source Project */
		public int getTotalSwappedOut() {
			return dalvikSwappedOut + nativeSwappedOut + otherSwappedOut;
		}

		/* Copyright (C) 2007 The Android Open Source Project */
		public int getTotalSwappedOutPss() {
			return dalvikSwappedOutPss + nativeSwappedOutPss + otherSwappedOutPss;
		}

		public boolean hasSwappedOutPss() {
			return hasSwappedOutPss;
		}

		/* Copyright (C) 2007 The Android Open Source Project */
		public String getMemoryStat(String statName) {
			switch (statName) {
				case "summary.java-heap":
					return Integer.toString(getSummaryJavaHeap());
				case "summary.native-heap":
					return Integer.toString(getSummaryNativeHeap());
				case "summary.code":
					return Integer.toString(getSummaryCode());
				case "summary.stack":
					return Integer.toString(getSummaryStack());
				case "summary.graphics":
					return Integer.toString(getSummaryGraphics());
				case "summary.private-other":
					return Integer.toString(getSummaryPrivateOther());
				case "summary.system":
					return Integer.toString(getSummarySystem());
				case "summary.total-pss":
					return Integer.toString(getSummaryTotalPss());
				case "summary.total-swap":
					return Integer.toString(getSummaryTotalSwap());
				default:
					return null;
			}
		}

		/* Copyright (C) 2007 The Android Open Source Project */
		public Map<String, String> getMemoryStats() {
			Map<String, String> stats = new HashMap<String, String>();
			stats.put("summary.java-heap", Integer.toString(getSummaryJavaHeap()));
			stats.put("summary.native-heap", Integer.toString(getSummaryNativeHeap()));
			stats.put("summary.code", Integer.toString(getSummaryCode()));
			stats.put("summary.stack", Integer.toString(getSummaryStack()));
			stats.put("summary.graphics", Integer.toString(getSummaryGraphics()));
			stats.put("summary.private-other", Integer.toString(getSummaryPrivateOther()));
			stats.put("summary.system", Integer.toString(getSummarySystem()));
			stats.put("summary.total-pss", Integer.toString(getSummaryTotalPss()));
			stats.put("summary.total-swap", Integer.toString(getSummaryTotalSwap()));
			return stats;
		}

		/* AOSP adds per-mapping figures (ART, code, stack, graphics), which no field here holds. */
		public int getSummaryJavaHeap() {
			return dalvikPrivateDirty;
		}

		public int getSummaryNativeHeap() {
			return nativePrivateDirty;
		}

		public int getSummaryCode() {
			return 0;
		}

		public int getSummaryStack() {
			return 0;
		}

		public int getSummaryGraphics() {
			return 0;
		}

		/* Copyright (C) 2007 The Android Open Source Project */
		public int getSummaryPrivateOther() {
			return getTotalPrivateClean() + getTotalPrivateDirty() - getSummaryJavaHeap() - getSummaryNativeHeap() - getSummaryCode() - getSummaryStack() - getSummaryGraphics();
		}

		/* Copyright (C) 2007 The Android Open Source Project */
		public int getSummarySystem() {
			return getTotalPss() - getTotalPrivateClean() - getTotalPrivateDirty();
		}

		public int getSummaryTotalPss() {
			return getTotalPss();
		}

		public int getSummaryTotalSwap() {
			return getTotalSwappedOut();
		}
	}

	public static void waitForDebugger() {}

	public static boolean waitingForDebugger() {
		return false;
	}

	public static boolean isDebuggerConnected() {
		return VMDebug.isDebuggerConnected();
	}

	@Deprecated
	public static void changeDebugPort(int port) {}

	/* AOSP's write to the emulator's trace switch, which no device here has. */
	public static void startNativeTracing() {}

	public static void stopNativeTracing() {}

	@Deprecated
	public static void enableEmulatorTraceOutput() {}

	/* Copyright (C) 2007 The Android Open Source Project */
	public static void startMethodTracing() {
		VMDebug.startMethodTracing(fixTracePath(null), 0, 0, false, 0);
	}

	public static void startMethodTracing(String tracePath) {
		startMethodTracing(tracePath, 0, 0);
	}

	public static void startMethodTracing(String tracePath, int bufferSize) {
		startMethodTracing(tracePath, bufferSize, 0);
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	public static void startMethodTracing(String tracePath, int bufferSize, int flags) {
		VMDebug.startMethodTracing(fixTracePath(tracePath), bufferSize, flags, false, 0);
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	public static void startMethodTracingSampling(String tracePath, int bufferSize, int intervalUs) {
		VMDebug.startMethodTracing(fixTracePath(tracePath), bufferSize, 0, true, intervalUs);
	}

	/* A relative path is under the shared storage directory: AOSP's choice when it has no
	 * application, since ATL's per-app external files dir isn't reachable from here. */
	private static String fixTracePath(String tracePath) {
		if (tracePath == null || tracePath.charAt(0) != '/') {
			final File dir = Environment.getExternalStorageDirectory();
			if (tracePath == null) {
				tracePath = new File(dir, DEFAULT_TRACE_BODY).getAbsolutePath();
			} else {
				tracePath = new File(dir, tracePath).getAbsolutePath();
			}
		}
		if (!tracePath.endsWith(DEFAULT_TRACE_EXTENSION)) {
			tracePath += DEFAULT_TRACE_EXTENSION;
		}
		return tracePath;
	}

	public static void stopMethodTracing() {
		VMDebug.stopMethodTracing();
	}

	public static long threadCpuTimeNanos() {
		return VMDebug.threadCpuTimeNanos();
	}

	@Deprecated
	public static void startAllocCounting() {
		VMDebug.startAllocCounting();
	}

	@Deprecated
	public static void stopAllocCounting() {
		VMDebug.stopAllocCounting();
	}

	@Deprecated
	public static int getGlobalAllocCount() {
		return VMDebug.getAllocCount(VMDebug.KIND_GLOBAL_ALLOCATED_OBJECTS);
	}

	@Deprecated
	public static void resetGlobalAllocCount() {
		VMDebug.resetAllocCount(VMDebug.KIND_GLOBAL_ALLOCATED_OBJECTS);
	}

	@Deprecated
	public static int getGlobalAllocSize() {
		return VMDebug.getAllocCount(VMDebug.KIND_GLOBAL_ALLOCATED_BYTES);
	}

	@Deprecated
	public static void resetGlobalAllocSize() {
		VMDebug.resetAllocCount(VMDebug.KIND_GLOBAL_ALLOCATED_BYTES);
	}

	@Deprecated
	public static int getGlobalFreedCount() {
		return VMDebug.getAllocCount(VMDebug.KIND_GLOBAL_FREED_OBJECTS);
	}

	@Deprecated
	public static void resetGlobalFreedCount() {
		VMDebug.resetAllocCount(VMDebug.KIND_GLOBAL_FREED_OBJECTS);
	}

	@Deprecated
	public static int getGlobalFreedSize() {
		return VMDebug.getAllocCount(VMDebug.KIND_GLOBAL_FREED_BYTES);
	}

	@Deprecated
	public static void resetGlobalFreedSize() {
		VMDebug.resetAllocCount(VMDebug.KIND_GLOBAL_FREED_BYTES);
	}

	@Deprecated
	public static int getGlobalGcInvocationCount() {
		return VMDebug.getAllocCount(VMDebug.KIND_GLOBAL_GC_INVOCATIONS);
	}

	@Deprecated
	public static void resetGlobalGcInvocationCount() {
		VMDebug.resetAllocCount(VMDebug.KIND_GLOBAL_GC_INVOCATIONS);
	}

	@Deprecated
	public static int getGlobalExternalAllocCount() {
		return 0;
	}

	@Deprecated
	public static void resetGlobalExternalAllocCount() {}

	@Deprecated
	public static int getGlobalExternalAllocSize() {
		return 0;
	}

	@Deprecated
	public static void resetGlobalExternalAllocSize() {}

	@Deprecated
	public static int getGlobalExternalFreedCount() {
		return 0;
	}

	@Deprecated
	public static void resetGlobalExternalFreedCount() {}

	@Deprecated
	public static int getGlobalExternalFreedSize() {
		return 0;
	}

	@Deprecated
	public static void resetGlobalExternalFreedSize() {}

	@Deprecated
	public static int getThreadAllocCount() {
		return VMDebug.getAllocCount(VMDebug.KIND_THREAD_ALLOCATED_OBJECTS);
	}

	@Deprecated
	public static void resetThreadAllocCount() {
		VMDebug.resetAllocCount(VMDebug.KIND_THREAD_ALLOCATED_OBJECTS);
	}

	@Deprecated
	public static int getThreadAllocSize() {
		return VMDebug.getAllocCount(VMDebug.KIND_THREAD_ALLOCATED_BYTES);
	}

	@Deprecated
	public static void resetThreadAllocSize() {
		VMDebug.resetAllocCount(VMDebug.KIND_THREAD_ALLOCATED_BYTES);
	}

	@Deprecated
	public static int getThreadExternalAllocCount() {
		return 0;
	}

	@Deprecated
	public static void resetThreadExternalAllocCount() {}

	@Deprecated
	public static int getThreadExternalAllocSize() {
		return 0;
	}

	@Deprecated
	public static void resetThreadExternalAllocSize() {}

	@Deprecated
	public static int getThreadGcInvocationCount() {
		return VMDebug.getAllocCount(VMDebug.KIND_THREAD_GC_INVOCATIONS);
	}

	@Deprecated
	public static void resetThreadGcInvocationCount() {
		VMDebug.resetAllocCount(VMDebug.KIND_THREAD_GC_INVOCATIONS);
	}

	@Deprecated
	public static void resetAllCounts() {
		VMDebug.resetAllocCount(VMDebug.KIND_ALL_COUNTS);
	}

	public static String getRuntimeStat(String statName) {
		return VMDebug.getRuntimeStat(statName);
	}

	public static Map<String, String> getRuntimeStats() {
		return VMDebug.getRuntimeStats();
	}

	public static long getNativeHeapSize() {
		return 0;
	}

	public static long getNativeHeapAllocatedSize() {
		return 0;
	}

	public static long getNativeHeapFreeSize() {
		return 0;
	}

	public static void getMemoryInfo(MemoryInfo memoryInfo) {}

	public static long getPss() {
		return 0;
	}

	@Deprecated
	public static int setAllocationLimit(int limit) {
		return -1;
	}

	@Deprecated
	public static int setGlobalAllocationLimit(int limit) {
		return -1;
	}

	public static void printLoadedClasses(int flags) {
		VMDebug.printLoadedClasses(flags);
	}

	public static int getLoadedClassCount() {
		return VMDebug.getLoadedClassCount();
	}

	public static void dumpHprofData(String fileName) throws IOException {
		VMDebug.dumpHprofData(fileName);
	}

	public static long countInstancesOfClass(Class cls) {
		return VMDebug.countInstancesOfClass(cls, true);
	}

	public static int getBinderSentTransactions() {
		return 0;
	}

	public static int getBinderReceivedTransactions() {
		return 0;
	}

	public static final int getBinderLocalObjectCount() {
		return 0;
	}

	public static final int getBinderProxyObjectCount() {
		return 0;
	}

	public static final int getBinderDeathObjectCount() {
		return 0;
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	@Deprecated
	public static class InstructionCount {
		public InstructionCount() {}

		public boolean resetAndStart() {
			return false;
		}

		public boolean collect() {
			return false;
		}

		public int globalTotal() {
			return 0;
		}

		public int globalMethodInvocations() {
			return 0;
		}
	}
}

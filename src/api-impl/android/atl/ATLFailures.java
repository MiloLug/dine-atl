// SPDX-License-Identifier: MIT
package android.atl;

import android.app.NativeActivity;
import dalvik.system.VMStack;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** What a failure's report says of an app and of its uncaught exception; C's src/shared/failure_exception.c asks. */
final class ATLFailures {
	private static final int CAUSES_MAX = 100;
	/**
	 * Let go before a trace is made, since the heap may be full. In pieces: ART keeps arrays from 12 KiB on
	 * in a space of their own, and small objects can't have what is freed there.
	 */
	static volatile byte[][] reserve;

	private ATLFailures() {}

	/** Does nothing while the heap has no room. */
	static void takeReserve() {
		if (reserve != null)
			return;
		try {
			reserve = new byte[64][8 * 1024];
		} catch (OutOfMemoryError e) {
		}
	}

	static String label(ATLLoadedApp app) {
		return app.getPackageManager().getApplicationLabel(app.pkg.applicationInfo).toString();
	}

	static String version(ATLLoadedApp app) {
		return app.pkg.mVersionName;
	}

	/** An OutOfMemoryError among the exception and its causes, or null. Allocates nothing. */
	static Throwable outOfMemory(Throwable exception) {
		return find(exception, OutOfMemoryError.class);
	}

	/**
	 * Whether native code that the app brings or asks for is missing or can't run here. A native method of
	 * ATL without its C is ATL's own failure, but under NativeActivity it only served the app's library.
	 */
	static boolean lacksNativeCode(Throwable exception) {
		Throwable error = find(exception, UnsatisfiedLinkError.class);
		if (error == null)
			return false;
		StackTraceElement[] trace = error.getStackTrace();
		if (trace.length == 0 || !trace[0].isNativeMethod())
			return true; // a library that wasn't found or loaded
		if (!isShared(trace[0].getClassName()))
			return true;
		for (StackTraceElement element : trace)
			if (element.getClassName().equals(NativeActivity.class.getName()))
				return true;
		return false;
	}

	private static boolean isShared(String className) {
		try {
			Class.forName(className, false, ATLFailures.class.getClassLoader());
			return true;
		} catch (ClassNotFoundException e) {
			return false;
		}
	}

	// causes may go in a circle, and an app's getCause may make a new one each time
	private static Throwable find(Throwable exception, Class<? extends Throwable> type) {
		Throwable at = exception;
		for (int i = 0; at != null && i < CAUSES_MAX; i++) {
			if (type.isInstance(at))
				return at;
			at = at.getCause();
		}
		return null;
	}

	/** False when each cause is a new one: printStackTrace follows those until the stack or the heap is full. */
	private static boolean canPrintCauses(Throwable exception) {
		Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
		for (Throwable at = exception; at != null && seen.add(at); at = at.getCause())
			if (seen.size() == CAUSES_MAX)
				return false;
		return true;
	}

	/** The exception in one line, and its stack trace with the causes' ones; null without the memory for them. */
	static String[] describe(Throwable exception) {
		reserve = null;
		try {
			if (!canPrintCauses(exception))
				return describeWithoutCauses(exception, "it has too many causes");
			StringWriter trace = new StringWriter();
			exception.printStackTrace(new PrintWriter(trace, true));
			return new String[] {exception.toString(), trace.toString()};
		} catch (OutOfMemoryError e) {
			return null;
		} catch (Throwable e) { // the app's: toString, getMessage, getCause
			return describeWithoutCauses(exception, "its text failed with " + e.getClass().getName());
		} finally {
			takeReserve();
		}
	}

	/** The app's threads with their stacks, its main thread first; runs no code of the app. Null without the memory. */
	static String threads(ATLLoadedApp app) {
		try {
			Thread[] threads = new Thread[64];
			int n;
			while ((n = app.group.enumerate(threads)) == threads.length)
				threads = new Thread[threads.length * 2];
			StringBuilder text = new StringBuilder();
			Thread main = app.getMainThread();
			if (main != null)
				addThread(text, main);
			for (int i = 0; i < n; i++)
				if (threads[i] != main)
					addThread(text, threads[i]);
			return text.toString();
		} catch (OutOfMemoryError e) {
			return null;
		}
	}

	private static void addThread(StringBuilder text, Thread thread) {
		text.append(thread.getName());
		try { // an app's Thread may have a getState of its own
			if (thread.getClass().getMethod("getState").getDeclaringClass() == Thread.class)
				text.append(" (").append(thread.getState()).append(')');
		} catch (NoSuchMethodException e) {
			throw new AssertionError(e);
		}
		text.append('\n');
		StackTraceElement[] trace = VMStack.getThreadStackTrace(thread);
		for (int i = 0; trace != null && i < trace.length; i++)
			text.append("\tat ").append(trace[i]).append('\n');
	}

	private static String[] describeWithoutCauses(Throwable exception, String reason) {
		String name = exception.getClass().getName();
		StringBuilder trace = new StringBuilder(name).append(" (").append(reason).append(")\n");
		try {
			for (StackTraceElement element : exception.getStackTrace())
				trace.append("\tat ").append(element).append('\n');
		} catch (OutOfMemoryError e) {
			return null;
		} catch (Throwable e) {
			trace.append("its stack trace failed with ").append(e.getClass().getName()).append('\n');
		}
		return new String[] {name, trace.toString()};
	}
}

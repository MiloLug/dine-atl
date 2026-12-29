// SPDX-License-Identifier: MIT
package dev.dine.isolationoverflows;

import java.lang.reflect.Field;
import java.util.List;

/** What a stack overflow in the first use of each class of api-impl leaves to the next app. */
class Overflows {
	private static final int INITIALIZED = 14; // ClassStatus

	private static int overflows;

	/** Initializes it in each frame on the way back from a full stack, until that ends well or not by an overflow. */
	private static boolean deep(Class<?> type) {
		boolean done = false;
		try {
			done = deep(type);
		} catch (StackOverflowError e) {
			// here is the end of the stack
		}
		if (done)
			return true;
		try {
			initialize(type);
			return true;
		} catch (StackOverflowError e) {
			overflows++;
			return false;
		} catch (Throwable e) {
			return true; // check() finds it
		}
	}

	private static void initialize(Class<?> type) throws ClassNotFoundException {
		Class.forName(type.getName(), true, type.getClassLoader());
	}

	private static Class<?> get(String name) throws ClassNotFoundException {
		return Class.forName(name, false, Overflows.class.getClassLoader());
	}

	static void run(List<String> names) throws ReflectiveOperationException, InterruptedException {
		Field status = Class.class.getDeclaredField("status");
		status.setAccessible(true);
		int[] first = {0};
		Throwable[] failed = {null};
		Thread thread = new Thread(() -> {
			try {
				for (String name : names) {
					Class<?> type = get(name);
					if (status.getInt(type) >>> 28 == INITIALIZED)
						continue;
					first[0]++;
					deep(type);
				}
			} catch (ReflectiveOperationException e) {
				failed[0] = e;
			}
		});
		thread.start();
		thread.join();
		if (failed[0] != null)
			throw new IllegalStateException(failed[0]);
		System.out.println("initializers: " + first[0] + " first uses at the end of a stack, " + overflows + " overflows");
	}

	static void check(List<String> names) throws ClassNotFoundException {
		for (String name : names) {
			try {
				initialize(get(name));
			} catch (LinkageError e) {
				System.out.println(name + ": " + e);
			}
		}
		System.out.println("initializers: used " + names.size() + " classes");
	}
}

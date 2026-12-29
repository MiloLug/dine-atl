// SPDX-License-Identifier: MIT
package dev.dine.isolationlib;

public class Counter {
	private static int count;

	public static synchronized int next() {
		return ++count;
	}
}

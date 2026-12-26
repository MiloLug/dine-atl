// SPDX-License-Identifier: MIT
package dev.dine.code;

public class Counter {
	private static int count;

	public static synchronized int next() {
		return ++count;
	}
}

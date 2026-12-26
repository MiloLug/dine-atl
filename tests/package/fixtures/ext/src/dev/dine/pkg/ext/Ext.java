// SPDX-License-Identifier: MIT
package dev.dine.pkg.ext;

public class Ext {
	public static volatile String finalizedIn;

	public static String hello() {
		return "ext says hello";
	}

	public static void makeFinalizable() {
		new Object() {
			@Override
			protected void finalize() {
				finalizedIn = Thread.currentThread().getThreadGroup().getName();
			}
		};
	}
}

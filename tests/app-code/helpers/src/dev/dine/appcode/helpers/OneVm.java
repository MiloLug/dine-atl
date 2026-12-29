// SPDX-License-Identifier: MIT
package dev.dine.appcode.helpers;

import java.util.Arrays;

public final class OneVm {
	private OneVm() {}

	/** Whether the harness started that app in this VM too, whatever became of it: DINE_TEST_APPS, which only --one-vm sets. */
	public static boolean started(String packageName) {
		String apps = System.getenv("DINE_TEST_APPS");
		return apps != null && Arrays.asList(apps.split(",")).contains(packageName);
	}
}

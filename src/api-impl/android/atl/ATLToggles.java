// SPDX-License-Identifier: MIT
package android.atl;

/** Switches a user sets in the environment. */
public final class ATLToggles {
	/** Whether ghax.jar replaces Google's classes in apps. */
	public static final boolean ATL_GHAX = enabled("ATL_GHAX", true);

	private ATLToggles() {}

	private static boolean enabled(String name, boolean otherwise) {
		String value = System.getenv(name);
		return value == null || value.isEmpty() ? otherwise : value.equals("1") || value.equals("true");
	}
}

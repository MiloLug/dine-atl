// SPDX-License-Identifier: MIT
package dev.dine.exits;

/* ENDS_AT="crash|exit <step>": the app ends there in its start. */
final class Step {
	private Step() {}

	static void at(String step) {
		String wanted = System.getenv("ENDS_AT");
		if (wanted == null)
			return;
		MainActivity.log("at " + step);
		if (wanted.equals("crash " + step))
			throw new IllegalStateException("in " + step);
		if (wanted.equals("exit " + step))
			System.exit(3);
	}
}

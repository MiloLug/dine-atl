// SPDX-License-Identifier: MIT

package android.view.inputmethod;

/** An input method that the system knows, by its id. */
public final class InputMethodInfo {
	private final String id;

	public InputMethodInfo(String id) {
		this.id = id;
	}

	/** Returns the id, a flattened component name. */
	public String getId() {
		return id;
	}
}

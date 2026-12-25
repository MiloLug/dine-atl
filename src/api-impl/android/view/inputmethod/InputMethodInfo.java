package android.view.inputmethod;

public final class InputMethodInfo {
	private final String id;

	/** @hide */
	public InputMethodInfo(String id) {
		this.id = id;
	}

	public String getId() {
		return id;
	}
}

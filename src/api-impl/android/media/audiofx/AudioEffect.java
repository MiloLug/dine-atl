/* SPDX-License-Identifier: MIT */
package android.media.audiofx;

/** A device without effects. */
public class AudioEffect {
	public static final int SUCCESS = 0;
	public static final int ERROR = -1;
	public static final int ERROR_INVALID_OPERATION = -5;

	public static Descriptor[] queryEffects() {
		return new Descriptor[0];
	}

	public boolean getEnabled() {
		return false;
	}

	public int setEnabled(boolean enabled) {
		return ERROR_INVALID_OPERATION;
	}

	public static class Descriptor {
	}
}

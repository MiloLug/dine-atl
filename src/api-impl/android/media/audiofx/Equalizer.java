/* SPDX-License-Identifier: MIT */
package android.media.audiofx;

/** Makes no sound different, but doesn't throw: apps with an equalizer screen go on. */
public class Equalizer extends AudioEffect {
	public Equalizer(int priority, int audioSession) {
	}

	public void usePreset(short preset) {
	}
}

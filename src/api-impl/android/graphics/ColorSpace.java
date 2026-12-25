/* SPDX-License-Identifier: MIT */
package android.graphics;

/** sRGB alone: the only space the pixels of any backend are in. */
public class ColorSpace {
	private static final ColorSpace SRGB = new ColorSpace();

	public enum Named {
		SRGB
	}

	/** @hide */
	public ColorSpace() {
	}

	public static ColorSpace get(Named name) {
		if (name == null)
			throw new NullPointerException();
		return SRGB;
	}

	public String getName() {
		return "sRGB IEC61966-2.1";
	}

	public boolean isSrgb() {
		return true;
	}

	public boolean isWideGamut() {
		return false;
	}

	@Override
	public String toString() {
		return getName();
	}
}

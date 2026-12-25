/* SPDX-License-Identifier: MIT */
package android.graphics;

/** "No filter" by itself. The gfx slot takes a filter as a blend mode with a color, or as a matrix. */
public class ColorFilter {
	@Deprecated
	public ColorFilter() {
	}

	/** @hide an SkBlendMode number; -1 for no filter and for a matrix */
	public int atlMode() {
		return -1;
	}

	/** @hide the mode's color */
	public int atlColor() {
		return 0;
	}

	/** @hide 20 floats in ColorMatrix's order, or null */
	public float[] atlMatrix() {
		return null;
	}
}

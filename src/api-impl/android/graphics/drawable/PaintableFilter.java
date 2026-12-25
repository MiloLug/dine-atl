/* SPDX-License-Identifier: MIT */
package android.graphics.drawable;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.PorterDuff;

/** The color filter, tint and alpha of a drawable that the toolkit draws by its native handle. */
final class PaintableFilter {
	private static final int ALPHA_ROW = 15;

	ColorFilter colorFilter;
	ColorStateList tint;
	PorterDuff.Mode tintMode = PorterDuff.Mode.SRC_IN;
	/** Only the filter can carry it. A blend mode other than {@code SRC_IN} leaves it out. */
	int alpha = 255;

	/** Puts the fields on drawable's handle as it is now, so a new handle needs a new call. */
	void apply(Drawable drawable) {
		if (drawable.paintable == 0) {
			return;
		}
		int mode = -1;
		int color = 0;
		float[] matrix = null;
		if (colorFilter != null) {
			mode = colorFilter.atlMode();
			color = colorFilter.atlColor();
			matrix = colorFilter.atlMatrix();
		} else if (tint != null && tintMode != null) {
			mode = tintMode.nativeInt;
			color = tint.getColorForState(drawable.getState(), Color.TRANSPARENT);
		}

		if (alpha != 255) {
			if (matrix != null) {
				// Alpha comes before the filter: every row's use of the source's alpha shrinks.
				for (int row = 0; row < 20; row += 5) {
					matrix[row + 3] *= alpha / 255f;
				}
			} else if (mode == PorterDuff.Mode.SRC_IN.nativeInt) {
				color = (color & 0xFFFFFF) | (Color.alpha(color) * alpha / 255) << 24;
			} else if (mode == -1) {
				matrix = new float[20];
				matrix[0] = matrix[6] = matrix[12] = 1;
				matrix[ALPHA_ROW + 3] = alpha / 255f;
			}
		}
		Drawable.native_setColorFilter(drawable.paintable, mode, color, matrix);
	}

	boolean isStateful() {
		return tint != null && tint.isStateful();
	}
}

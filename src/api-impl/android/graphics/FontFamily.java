/* SPDX-License-Identifier: MIT */
package android.graphics;

import android.content.res.AssetManager;
import android.graphics.fonts.FontVariationAxis;
import java.nio.ByteBuffer;

/**
 * AndroidX builds one by reflection and passes it to Typeface.createFromFamiliesWithDefault, which
 * answers the default font for any family: so every call that adds a font succeeds, and none loads it.
 *
 * @hide
 */
@Deprecated
public class FontFamily {
	private boolean frozen;

	public FontFamily() {
	}

	public FontFamily(String[] langs, int variant) {
	}

	private void checkNotFrozen(String message) {
		if (frozen)
			throw new IllegalStateException(message);
	}

	public boolean freeze() {
		checkNotFrozen("This FontFamily is already frozen");
		frozen = true;
		return true;
	}

	public void abortCreation() {
		checkNotFrozen("This FontFamily is already frozen or abandoned");
		frozen = true;
	}

	public boolean addFont(String path, int ttcIndex, FontVariationAxis[] axes, int weight, int italic) {
		checkNotFrozen("Unable to call addFont after freezing.");
		return true;
	}

	public boolean addFontFromBuffer(ByteBuffer font, int ttcIndex, FontVariationAxis[] axes, int weight, int italic) {
		checkNotFrozen("Unable to call addFontWeightStyle after freezing.");
		return true;
	}

	public boolean addFontFromAssetManager(AssetManager mgr, String path, int cookie, boolean isAsset, int ttcIndex, int weight, int isItalic, FontVariationAxis[] axes) {
		checkNotFrozen("Unable to call addFontFromAsset after freezing.");
		return true;
	}

	/** AOSP 5 and 6's form */
	public boolean addFontWeightStyle(String path, int weight, boolean italic) {
		return true;
	}
}

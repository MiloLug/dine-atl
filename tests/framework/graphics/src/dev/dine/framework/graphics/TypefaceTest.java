// SPDX-License-Identifier: MIT
package dev.dine.framework.graphics;

import android.graphics.Typeface;

public class TypefaceTest extends junit.framework.TestCase {
	public void testAWeightAndSlantKeepTheFamily() {
		assertSame(Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC), Typeface.create(Typeface.SERIF, 700, true));
		assertSame(Typeface.MONOSPACE, Typeface.create(Typeface.MONOSPACE, 400, false));
	}

	public void testANullFamilyIsTheDefault() {
		assertSame(Typeface.DEFAULT_BOLD, Typeface.create((Typeface)null, 700, false));
	}

	public void testAWeightOutOfRangeThrows() {
		try {
			Typeface.create(Typeface.DEFAULT, 1001, false);
			fail();
		} catch (IllegalArgumentException e) {
		}
	}

	public void testAFontsXmlAliasIsItsFamily() {
		assertSame(Typeface.SERIF, Typeface.create("times new roman", Typeface.NORMAL));
		assertSame(Typeface.MONOSPACE, Typeface.create("courier", Typeface.NORMAL));
		assertSame(Typeface.DEFAULT, Typeface.create("no such family", Typeface.NORMAL));
	}
}

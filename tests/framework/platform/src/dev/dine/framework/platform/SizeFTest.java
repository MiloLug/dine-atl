// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.util.SizeF;

public class SizeFTest extends junit.framework.TestCase {
	public void testEqualSizesAreEqual() {
		assertEquals(new SizeF(1.5f, 2f), new SizeF(1.5f, 2f));
		assertEquals(new SizeF(1.5f, 2f).hashCode(), new SizeF(1.5f, 2f).hashCode());
		assertFalse(new SizeF(1.5f, 2f).equals(new SizeF(2f, 1.5f)));
	}

	public void testParseAndPrint() {
		SizeF size = SizeF.parseSizeF("1.5x2");
		assertEquals(1.5f, size.getWidth());
		assertEquals(2f, size.getHeight());
		assertEquals("1.5x2.0", size.toString());
		assertEquals(size, SizeF.parseSizeF("1.5*2"));
	}

	public void testANonFiniteSideThrows() {
		try {
			new SizeF(Float.NaN, 1f);
			fail();
		} catch (IllegalArgumentException e) {
			assertEquals("width must not be NaN", e.getMessage());
		}
		try {
			SizeF.parseSizeF("1x");
			fail();
		} catch (NumberFormatException e) {
		}
	}
}

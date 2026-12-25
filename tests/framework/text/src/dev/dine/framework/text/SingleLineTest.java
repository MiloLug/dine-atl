// SPDX-License-Identifier: MIT
package dev.dine.framework.text;

import android.text.method.SingleLineTransformationMethod;

public class SingleLineTest extends junit.framework.TestCase {
	public void testNewlinesBecomeSpaces() {
		SingleLineTransformationMethod method = SingleLineTransformationMethod.getInstance();
		assertSame(method, SingleLineTransformationMethod.getInstance());
		assertEquals("a b\uFEFFc", method.getTransformation("a\nb\rc", null).toString());
	}

	public void testTextWithNoNewlineIsKept() {
		CharSequence text = "abc";
		assertSame(text, SingleLineTransformationMethod.getInstance().getTransformation(text, null));
	}
}

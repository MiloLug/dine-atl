// SPDX-License-Identifier: MIT
package dev.dine.framework.graphics;

import junit.framework.TestCase;

public class GLES20Test extends TestCase {
	// its static initializer calls a native
	public void testClassInitializes() throws Exception {
		Class.forName("android.opengl.GLES20");
	}
}

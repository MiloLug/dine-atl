// SPDX-License-Identifier: MIT
package dev.dine.appcode.graphics;

// BlendModeTest's checks drawn as a view draws them; headless draws no view that can be read
public class BlendModeViewTest extends BlendModeTest {
	@Override
	boolean inAView() {
		return true;
	}
}

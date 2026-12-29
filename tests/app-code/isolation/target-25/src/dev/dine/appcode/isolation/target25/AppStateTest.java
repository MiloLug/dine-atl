// SPDX-License-Identifier: MIT
package dev.dine.appcode.isolation.target25;

import dev.dine.appcode.isolation.SharedAppState;

public class AppStateTest extends SharedAppState {
	public AppStateTest() {
		super("dev.dine.appcode.isolation.target25", R.xml.named_preference);
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.appcode.statics;

import java.util.Locale;

public class StaticsTest extends SharedStatics {
	public StaticsTest() {
		super(1, 25, Locale.JAPAN, Locale.GERMANY, "Asia/Tokyo", "staticsother");
	}
}

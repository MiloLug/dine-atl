// SPDX-License-Identifier: MIT
package dev.dine.appcode.isolation.target25;

import dev.dine.appcode.isolation.SharedStatics;
import java.util.Locale;

public class StaticsTest extends SharedStatics {
	public StaticsTest() {
		super(1, 25, Locale.JAPAN, Locale.GERMANY, "Asia/Tokyo", "target29");
	}
}

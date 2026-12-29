// SPDX-License-Identifier: MIT
package dev.dine.appcode.isolation.target29;

import dev.dine.appcode.isolation.SharedStatics;
import java.util.Locale;

public class StaticsTest extends SharedStatics {
	public StaticsTest() {
		super(2, 29, Locale.ITALY, Locale.KOREA, "America/Lima", "target25");
	}
}

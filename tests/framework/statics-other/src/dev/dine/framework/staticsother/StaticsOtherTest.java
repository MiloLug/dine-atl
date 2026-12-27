// SPDX-License-Identifier: MIT
package dev.dine.framework.staticsother;

import dev.dine.framework.statics.SharedStatics;
import java.util.Locale;

public class StaticsOtherTest extends SharedStatics {
	public StaticsOtherTest() {
		super(2, 29, Locale.ITALY, Locale.KOREA, "America/Lima", "statics");
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.phone;

import android.system.Os;

import dev.dine.appcode.media.host.ExtractorTest;

/* A trip to the background ends iOS's readers: the extractor opens new ones and goes on where it was. */
public class InterruptedExtractorTest extends ExtractorTest {
	@Override
	protected void setUp() throws Exception {
		super.setUp();
		Os.setenv("ATL_TEST_EXTRACTOR_INTERRUPTS", "7", true);
	}

	@Override
	protected void tearDown() throws Exception {
		Os.unsetenv("ATL_TEST_EXTRACTOR_INTERRUPTS");
		super.tearDown();
	}
}

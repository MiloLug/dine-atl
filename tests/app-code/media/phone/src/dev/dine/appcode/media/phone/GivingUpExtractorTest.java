// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.phone;

import android.content.res.AssetFileDescriptor;
import android.media.MediaExtractor;
import android.system.Os;

import dev.dine.appcode.media.shared.Raw;

import java.nio.ByteBuffer;

/* Reads that iOS refuses until the extractor stops trying are no end: the next ones go on from their place. */
public class GivingUpExtractorTest extends android.test.InstrumentationTestCase {
	@Override
	protected void setUp() throws Exception {
		super.setUp();
		Os.setenv("ATL_TEST_EXTRACTOR_INTERRUPTS", "1", true);
		Os.setenv("ATL_TEST_EXTRACTOR_TRIES", "3", true);
	}

	@Override
	protected void tearDown() throws Exception {
		Os.unsetenv("ATL_TEST_EXTRACTOR_INTERRUPTS");
		Os.unsetenv("ATL_TEST_EXTRACTOR_TRIES");
		super.tearDown();
	}

	public void testTheReadsBehindGoOn() throws Exception {
		MediaExtractor extractor = new MediaExtractor();
		try (AssetFileDescriptor file = Raw.fd(getInstrumentation().getTargetContext(), "tone_m4a")) {
			extractor.setDataSource(file);
		}
		extractor.selectTrack(0);
		ByteBuffer buffer = ByteBuffer.allocate(200000);
		assertEquals(-1, extractor.readSampleData(buffer, 0));
		assertEquals(-1, extractor.getSampleTime());
		assertFalse(extractor.advance());
		Os.setenv("ATL_TEST_EXTRACTOR_INTERRUPTS", "0", true);
		assertEquals(0, extractor.getSampleTime());
		int count = 0;
		do {
			if (extractor.readSampleData(buffer, 0) > 0)
				count++;
		} while (extractor.advance());
		assertEquals(45, count);
		assertEquals(-1, extractor.getSampleTime());
		extractor.release();
	}
}

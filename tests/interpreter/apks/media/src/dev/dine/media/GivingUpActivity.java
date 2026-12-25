// SPDX-License-Identifier: MIT
package dev.dine.media;

import android.app.Activity;
import android.content.res.AssetFileDescriptor;
import android.media.MediaExtractor;
import android.os.Bundle;
import android.system.ErrnoException;
import android.system.Os;
import java.io.IOException;
import java.nio.ByteBuffer;

/* For the media:extractor-gives-up-ios row: reads that the host refuses until the extractor stops trying, then
 * lets through again. */
public class GivingUpActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		new Thread(this::run).start();
	}

	private void run() {
		MediaExtractor extractor = new MediaExtractor();
		try {
			try (AssetFileDescriptor file = getResources().openRawResourceFd(R.raw.tone_m4a)) {
				extractor.setDataSource(file);
			}
			extractor.selectTrack(0);
			ByteBuffer buffer = ByteBuffer.allocate(200000);
			String refused = extractor.readSampleData(buffer, 0) + " " + extractor.getSampleTime() + " " + extractor.advance();
			Os.setenv("ATL_TEST_EXTRACTOR_INTERRUPTS", "0", true);
			long first = extractor.getSampleTime();
			int count = 0;
			do {
				if (extractor.readSampleData(buffer, 0) > 0)
					count++;
			} while (extractor.advance());
			MainActivity.log("giving-up read " + refused + " then " + count + " from " + first + " end " + extractor.getSampleTime());
		} catch (IOException | ErrnoException e) {
			throw new RuntimeException(e);
		}
		extractor.release();
		MainActivity.log("giving-up done");
		runOnUiThread(this::finish);
	}
}

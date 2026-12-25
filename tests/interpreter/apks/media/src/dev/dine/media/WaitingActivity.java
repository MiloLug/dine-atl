// SPDX-License-Identifier: MIT
package dev.dine.media;

import android.app.Activity;
import android.content.res.AssetFileDescriptor;
import android.media.MediaExtractor;
import android.os.Bundle;
import android.os.SystemClock;
import java.io.IOException;
import java.nio.ByteBuffer;

/* For the media:extractor-waits-ios row, where no read of the host succeeds, as while Dine is away: a release
 * from another thread ends an extractor's wait, then the app's end another one's. */
public class WaitingActivity extends Activity {
	private static final long SOON_MS = 1000; // the read waits by then

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		new Thread(this::run).start();
	}

	private MediaExtractor reading(String name) throws IOException {
		MediaExtractor extractor = new MediaExtractor();
		try (AssetFileDescriptor file = getResources().openRawResourceFd(R.raw.tone_m4a)) {
			extractor.setDataSource(file);
		}
		extractor.selectTrack(0);
		new Thread(() -> MainActivity.log("waiting " + name + " read " + extractor.readSampleData(ByteBuffer.allocate(200000), 0))).start();
		return extractor;
	}

	private void run() {
		try {
			MediaExtractor released = reading("released");
			SystemClock.sleep(SOON_MS);
			long start = SystemClock.elapsedRealtime();
			released.release();
			MainActivity.log("waiting release took " + (SystemClock.elapsedRealtime() - start) + " ms");
			reading("ended");
			SystemClock.sleep(SOON_MS);
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		MainActivity.log("waiting done");
		runOnUiThread(this::finish);
	}
}

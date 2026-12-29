// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.phone;

import android.atl.ATLTestHooks;
import android.content.res.AssetFileDescriptor;
import android.media.MediaPlayer;
import android.os.SystemClock;
import android.system.Os;

import dev.dine.appcode.media.shared.Raw;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/* iOS stops an AVPlayer by itself, here 300 ms after each start: the player goes on. */
public class PausedPlayerTest extends android.test.InstrumentationTestCase {
	@Override
	protected void setUp() throws Exception {
		super.setUp();
		Os.setenv("ATL_TEST_PLAYER_PAUSES_MS", "300", true);
	}

	@Override
	protected void tearDown() throws Exception {
		Os.unsetenv("ATL_TEST_PLAYER_PAUSES_MS");
		super.tearDown();
	}

	public void testItPlaysToItsEnd() throws Exception {
		ATLTestHooks.takeMachine();
		MediaPlayer[] player = new MediaPlayer[1];
		getInstrumentation().runOnMainSync(() -> player[0] = new MediaPlayer());
		try (AssetFileDescriptor file = Raw.fd(getInstrumentation().getTargetContext(), "tone_m4a")) {
			player[0].setDataSource(file);
			player[0].setVolume(0, 0);
			player[0].prepare();
			CountDownLatch completed = new CountDownLatch(1);
			player[0].setOnCompletionListener(mp -> completed.countDown());
			long start = SystemClock.uptimeMillis();
			player[0].start();
			assertTrue(completed.await(10, TimeUnit.SECONDS));
			long ms = SystemClock.uptimeMillis() - start;
			assertTrue("a second of tone took " + ms + " ms: more with the pauses in it", ms >= 1400 && ms <= 3000);
			assertEquals(player[0].getDuration(), player[0].getCurrentPosition());
		} finally {
			player[0].release();
			ATLTestHooks.releaseMachine();
		}
	}
}

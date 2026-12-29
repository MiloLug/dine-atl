// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.host;

import android.atl.ATLTestHooks;
import android.content.res.AssetFileDescriptor;
import android.media.MediaPlayer;
import android.os.Looper;
import android.os.SystemClock;

import dev.dine.appcode.media.shared.Raw;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/* A MediaPlayer in real time, at volume 0. */
public class PlayerTest extends android.test.InstrumentationTestCase {
	private static final int EVENT_S = 10, LATE_MS = 1000;
	private final LinkedBlockingQueue<String> events = new LinkedBlockingQueue<>();
	private MediaPlayer player;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ATLTestHooks.takeMachine();
		getInstrumentation().runOnMainSync(() -> player = new MediaPlayer());
		player.setVolume(0, 0);
		player.setOnPreparedListener(mp -> event("prepared"));
		player.setOnSeekCompleteListener(mp -> event("seeked"));
		player.setOnCompletionListener(mp -> event("completed"));
		player.setOnErrorListener((mp, what, extra) -> events.add("error " + what + " " + extra));
	}

	@Override
	protected void tearDown() throws Exception {
		player.release();
		ATLTestHooks.releaseMachine();
		super.tearDown();
	}

	private void event(String what) {
		events.add(what + (Looper.myLooper() == Looper.getMainLooper() ? "" : " off main"));
	}

	private void open(String name) throws Exception {
		try (AssetFileDescriptor file = Raw.fd(getInstrumentation().getTargetContext(), name)) {
			player.setDataSource(file);
		}
	}

	// the end comes once the part of the length from `from` on has passed
	private void checkEnd(int from) throws Exception {
		int duration = player.getDuration();
		long start = SystemClock.uptimeMillis();
		player.start();
		assertEquals("completed", events.poll(EVENT_S, TimeUnit.SECONDS));
		long ms = SystemClock.uptimeMillis() - start;
		assertTrue("the end came after " + ms + " ms of " + (duration - from), ms >= duration - from - 2 && ms <= duration - from + LATE_MS);
		assertEquals(duration, player.getCurrentPosition(), 2);
		assertFalse(player.isPlaying());
	}

	public void testToItsEndThenFromTheMiddle() throws Exception {
		open("tone_m4a");
		player.prepare();
		assertEquals("prepared", events.poll(EVENT_S, TimeUnit.SECONDS));
		checkEnd(0);
		int middle = player.getDuration() / 2;
		player.seekTo(middle, MediaPlayer.SEEK_CLOSEST);
		assertEquals("seeked", events.poll(EVENT_S, TimeUnit.SECONDS));
		assertEquals(middle, player.getCurrentPosition(), Math.min(60, player.getDuration() / 10));
		checkEnd(player.getCurrentPosition());
	}

	public void testALoopNeverCompletes() throws Exception {
		open("tone_m4a");
		player.prepare();
		assertEquals("prepared", events.poll(EVENT_S, TimeUnit.SECONDS));
		player.setLooping(true);
		player.start();
		int loops = 0, last = 0;
		for (long end = SystemClock.uptimeMillis() + EVENT_S * 1000; loops < 2 && SystemClock.uptimeMillis() < end;) {
			SystemClock.sleep(player.getDuration() / 8);
			int at = player.getCurrentPosition();
			if (at < last)
				loops++;
			last = at;
		}
		assertEquals("rounds", 2, loops);
		assertTrue(player.isPlaying());
		assertNull(events.poll());
	}

	public void testPreparedAsync() throws Exception {
		open("tone_mp3");
		player.prepareAsync();
		assertEquals("prepared", events.poll(EVENT_S, TimeUnit.SECONDS));
		checkEnd(0);
	}
}

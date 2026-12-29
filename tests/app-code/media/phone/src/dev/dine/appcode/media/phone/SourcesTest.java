// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.phone;

import android.atl.ATLTestHooks;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.SystemClock;

import dev.dine.appcode.media.shared.Raw;

import java.io.File;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/* Every kind of source iOS plays by its own means, at volume 0. */
public class SourcesTest extends android.test.InstrumentationTestCase {
	private static final int EVENT_S = 10, OFF_MS = 60, LATE_MS = 1000;
	private final LinkedBlockingQueue<String> events = new LinkedBlockingQueue<>();
	private Context context;
	private MediaPlayer player;
	private FileServer server;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ATLTestHooks.takeMachine();
		context = getInstrumentation().getTargetContext();
		player = open();
		player.setOnPreparedListener(mp -> events.add("prepared"));
		player.setOnSeekCompleteListener(mp -> events.add("seeked"));
		player.setOnCompletionListener(mp -> events.add("completed"));
		player.setOnErrorListener((mp, what, extra) -> events.add("error " + what + " " + extra));
	}

	@Override
	protected void tearDown() throws Exception {
		player.release();
		if (server != null)
			server.close();
		ATLTestHooks.releaseMachine();
		super.tearDown();
	}

	private MediaPlayer open() {
		MediaPlayer[] opened = new MediaPlayer[1];
		getInstrumentation().runOnMainSync(() -> opened[0] = new MediaPlayer());
		opened[0].setVolume(0, 0);
		return opened[0];
	}

	private void source(String name) throws Exception {
		try (AssetFileDescriptor file = Raw.fd(context, name)) {
			player.setDataSource(file);
		}
	}

	private String event() throws InterruptedException {
		return events.poll(EVENT_S, TimeUnit.SECONDS);
	}

	private int waitFor(int ms) {
		long end = SystemClock.uptimeMillis() + EVENT_S * 1000;
		int at = player.getCurrentPosition();
		while (at < ms && SystemClock.uptimeMillis() < end) {
			SystemClock.sleep(5);
			at = player.getCurrentPosition();
		}
		return at;
	}

	private void waitForRound() {
		long end = SystemClock.uptimeMillis() + EVENT_S * 1000;
		int last = 0;
		for (int at = player.getCurrentPosition(); at >= last && SystemClock.uptimeMillis() < end; at = player.getCurrentPosition()) {
			last = at;
			SystemClock.sleep(5);
		}
	}

	private static void assertTook(String what, long ms, int shortest, int longest) {
		assertTrue(what + " took " + ms + " ms, wanted " + shortest + " to " + longest, ms >= shortest && ms <= longest);
	}

	/* The first third plays, then from two thirds to the end; then it loops, with a seek in the second round, and the
	 * looping ends shortly before a round does. */
	private void check(int length) throws Exception {
		player.prepareAsync();
		assertEquals("prepared", event());
		int duration = player.getDuration();
		assertEquals(length, duration, OFF_MS);
		long start = SystemClock.uptimeMillis();
		player.start();
		int at = waitFor(duration / 3);
		assertTook("the first third", SystemClock.uptimeMillis() - start, at - OFF_MS, at + LATE_MS);
		player.seekTo(duration * 2 / 3, MediaPlayer.SEEK_CLOSEST);
		assertEquals("seeked", event());
		start = SystemClock.uptimeMillis();
		assertEquals(duration * 2 / 3, player.getCurrentPosition(), OFF_MS);
		assertTrue(player.isPlaying());
		assertEquals("completed", event());
		assertTook("the last third", SystemClock.uptimeMillis() - start, duration / 3 - 100, duration / 3 + LATE_MS);
		assertEquals(duration, player.getCurrentPosition());
		assertFalse(player.isPlaying());

		player.setLooping(true);
		start = SystemClock.uptimeMillis();
		player.start();
		waitFor(duration / 2);
		waitForRound();
		player.seekTo(duration / 2, MediaPlayer.SEEK_CLOSEST);
		assertEquals("seeked", event());
		waitForRound();
		waitFor(duration - 60);
		player.setLooping(false);
		assertEquals("completed", event());
		assertTook("two and a half rounds", SystemClock.uptimeMillis() - start, duration * 5 / 2 - 100, duration * 5 / 2 + 2 * LATE_MS);
		SystemClock.sleep(duration + 200);
		assertEquals("after the loop", duration, player.getCurrentPosition());
		assertFalse(player.isPlaying());
		assertNull("another event", events.poll());
	}

	public void testM4a() throws Exception {
		source("tone_m4a");
		check(1000);
	}

	public void testMp3() throws Exception {
		source("tone_mp3");
		check(1000);
	}

	public void testOgg() throws Exception {
		source("blip_ogg");
		check(250);
	}

	public void testHttp() throws Exception {
		server = new FileServer(Raw.bytes(context, "tone_m4a"), "audio/mp4", false);
		player.setDataSource(server.url());
		check(1000);
	}

	public void testALiveStreamsSpeed() throws Exception {
		server = new FileServer(Raw.bytes(context, "tone_mp3"), "audio/mpeg", true);
		player.setDataSource(server.url());
		player.setPlaybackParams(new PlaybackParams().setSpeed(1.5f));
		player.prepareAsync();
		assertEquals("prepared", event());
		assertEquals(1.5f, player.getPlaybackParams().getSpeed());
	}

	public void testALiveStreamHasNoLength() throws Exception {
		server = new FileServer(Raw.bytes(context, "tone_mp3"), "audio/mpeg", true);
		player.setDataSource(server.url());
		player.prepareAsync();
		assertEquals("prepared", event());
		assertEquals(-1, player.getDuration());
		player.start();
		assertEquals("completed", event());
		assertFalse(player.isPlaying());
	}

	public void testAFileItCantOpen() throws Exception {
		File file = Raw.file(context, "junk", "no media in here".getBytes());
		player.setDataSource(file.getPath());
		player.prepareAsync();
		String error = event(); // MEDIA_ERROR_UNKNOWN; the second number has only typical values
		assertTrue(error, error.startsWith("error 1 "));
	}

	/* Released at every stage of a start: a state change on its way to a closed player would crash. */
	public void testReleasedWhileTheyStart() throws Exception {
		server = new FileServer(Raw.bytes(context, "tone_m4a"), "audio/mp4", false);
		for (int i = 0; i < 120; i++) {
			player.release();
			player = open();
			if (i % 2 == 0)
				player.setDataSource(server.url());
			else
				source("tone_m4a");
			player.setOnPreparedListener(MediaPlayer::start);
			player.prepareAsync();
			SystemClock.sleep(i);
		}
	}
}

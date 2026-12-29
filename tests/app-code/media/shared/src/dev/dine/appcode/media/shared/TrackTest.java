// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.shared;

import android.atl.ATLTestHooks;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.os.Debug;
import android.os.Looper;
import android.os.SystemClock;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/* An AudioTrack on an output that plays in real time, at volume 0. */
public class TrackTest extends android.test.InstrumentationTestCase {
	private static final int RATE = 48000;
	private AudioTrack track;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ATLTestHooks.takeMachine();
	}

	@Override
	protected void tearDown() throws Exception {
		if (track != null)
			track.release();
		ATLTestHooks.releaseMachine();
		super.tearDown();
	}

	private AudioTrack stream() {
		int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
		AudioTrack opened = new AudioTrack.Builder()
		                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
		                        .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
		                                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
		                        .setBufferSizeInBytes(min)
		                        .build();
		assertEquals(AudioTrack.STATE_INITIALIZED, opened.getState());
		assertEquals(AudioTrack.SUCCESS, opened.setVolume(0));
		return opened;
	}

	/* A second and N frames through an N-frame track: the write ends after a second played. One that spins instead of
	 * waiting burns the second. */
	public void testAWriteWaitsForThePlayback() {
		track = stream();
		int frames = track.getBufferSizeInFrames();
		track.play();
		short[] second = new short[(RATE + frames) * 2];
		long start = SystemClock.uptimeMillis(), cpu = Debug.threadCpuTimeNanos();
		assertEquals(second.length, track.write(second, 0, second.length));
		long ms = SystemClock.uptimeMillis() - start, cpuMs = (Debug.threadCpuTimeNanos() - cpu) / 1000000;
		assertTrue("the write took " + ms + " ms", ms >= 900 && ms <= 1500);
		assertTrue("the write took " + cpuMs + " ms of CPU time", cpuMs < 100);
		int head = track.getPlaybackHeadPosition();
		assertTrue("head " + head, head >= RATE && head <= RATE + frames);

		AudioTimestamp stamp = new AudioTimestamp();
		assertTrue(track.getTimestamp(stamp));
		assertEquals("a time stamp near now", System.nanoTime(), stamp.nanoTime, 1e9);
		assertTrue("a time stamp behind the head", stamp.framePosition <= track.getPlaybackHeadPosition());

		track.pause();
		head = track.getPlaybackHeadPosition();
		SystemClock.sleep(100);
		assertEquals(AudioTrack.PLAYSTATE_PAUSED, track.getPlayState());
		assertEquals("a paused head", head, track.getPlaybackHeadPosition());
		track.stop();
		assertEquals(AudioTrack.PLAYSTATE_STOPPED, track.getPlayState());
		assertEquals("a stopped head", 0, track.getPlaybackHeadPosition());
		track.flush();
		track.play();
		assertEquals("a replayed head", 0, track.getPlaybackHeadPosition());
		assertEquals("a write into the room there is", frames * 2,
		             track.write(new short[frames * 4], 0, frames * 4, AudioTrack.WRITE_NON_BLOCKING));
	}

	// at a rate the phone's device doesn't run at: its mixer converts
	public void testAStaticTracksMarkerComesOnTheMainThread() throws Exception {
		track = new AudioTrack(AudioManager.STREAM_MUSIC, 44100, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, 4800 * 2,
		                       AudioTrack.MODE_STATIC);
		assertEquals(AudioTrack.STATE_NO_STATIC_DATA, track.getState());
		assertEquals(4800 * 2, track.write(new byte[4800 * 2], 0, 4800 * 2));
		assertEquals(AudioTrack.STATE_INITIALIZED, track.getState());
		int[] head = {0};
		boolean[] main = {false};
		CountDownLatch reached = new CountDownLatch(1);
		track.setPlaybackPositionUpdateListener(new AudioTrack.OnPlaybackPositionUpdateListener() {
			@Override
			public void onMarkerReached(AudioTrack t) {
				head[0] = t.getPlaybackHeadPosition();
				main[0] = Looper.myLooper() == Looper.getMainLooper();
				reached.countDown();
			}

			@Override
			public void onPeriodicNotification(AudioTrack t) {}
		}, new android.os.Handler(Looper.getMainLooper()));
		track.setNotificationMarkerPosition(4800);
		track.play();
		assertTrue(reached.await(5, TimeUnit.SECONDS));
		assertTrue("head " + head[0], head[0] >= 4800);
		assertTrue("on the main thread", main[0]);
	}
}

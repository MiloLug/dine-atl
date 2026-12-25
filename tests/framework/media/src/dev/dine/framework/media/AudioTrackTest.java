// SPDX-License-Identifier: MIT
package dev.dine.framework.media;

import android.atl.ATLTestHooks;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.os.Debug;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.List;

// On the stepped test sink, whose streams play only stepped frames at 48000 Hz and 256 frames per
// buffer: a stream track's least buffer is 516 frames (AudioSystem::calculateMinFrameCount).
public class AudioTrackTest extends android.test.InstrumentationTestCase {
	private static final int RATE = 48000;
	private static final int MIN_FRAMES = 516;
	private final List<AudioTrack> tracks = new ArrayList<>();
	private HandlerThread thread;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ATLTestHooks.takeMediaSink();
	}

	@Override
	protected void tearDown() throws Exception {
		try {
			for (AudioTrack track : tracks)
				track.release();
			if (thread != null)
				thread.quitSafely();
		} finally {
			ATLTestHooks.releaseMediaSink();
		}
		super.tearDown();
	}

	private AudioTrack stream(int encoding, int mask, int bytes) {
		AudioTrack.Builder builder = new AudioTrack.Builder()
		    .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setEncoding(encoding).setChannelMask(mask).build());
		if (bytes > 0)
			builder.setBufferSizeInBytes(bytes);
		AudioTrack track = builder.build();
		tracks.add(track);
		return track;
	}

	private AudioTrack stereo(int frames) {
		return stream(AudioFormat.ENCODING_PCM_16BIT, AudioFormat.CHANNEL_OUT_STEREO, frames * 4);
	}

	private AudioTrack staticMono(int frames) {
		AudioTrack track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
		                                  frames * 2, AudioTrack.MODE_STATIC);
		tracks.add(track);
		return track;
	}

	// steps the sink until the head reads at least frames; a static track's feeder fills its
	// stream meanwhile
	private int stepTo(AudioTrack track, int frames) {
		long until = SystemClock.uptimeMillis() + 5000;
		while (track.getPlaybackHeadPosition() < frames && SystemClock.uptimeMillis() < until) {
			ATLTestHooks.stepMediaClock(Math.min(256, frames - track.getPlaybackHeadPosition()));
			SystemClock.sleep(1);
		}
		return track.getPlaybackHeadPosition();
	}

	public void testMinBufferSize() {
		assertEquals(RATE, AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC));
		assertEquals(MIN_FRAMES * 4, AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT));
		// resampled: 2 * (256 * 44100 / 48000 + 2 + 2) frames
		assertEquals(478 * 2, AudioTrack.getMinBufferSize(44100, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT));
		assertEquals(MIN_FRAMES * 8, AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT));
		assertEquals(AudioTrack.ERROR_BAD_VALUE, AudioTrack.getMinBufferSize(3999, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT));
		assertEquals(AudioTrack.ERROR_BAD_VALUE, AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_BACK_LEFT, AudioFormat.ENCODING_PCM_16BIT));
		assertEquals(AudioTrack.ERROR_BAD_VALUE, AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_INVALID));
	}

	public void testLatency() {
		// two of the device's bursts, 256 frames each, and the track's buffer
		assertEquals(10 + 100, stereo(RATE / 10).getLatency());
	}

	public void testStates() {
		AudioTrack track = stream(AudioFormat.ENCODING_DEFAULT, AudioFormat.CHANNEL_OUT_STEREO, 0);
		assertEquals(AudioTrack.STATE_INITIALIZED, track.getState());
		assertEquals(AudioTrack.PLAYSTATE_STOPPED, track.getPlayState());
		assertEquals(AudioFormat.ENCODING_PCM_16BIT, track.getAudioFormat());
		assertEquals(MIN_FRAMES, track.getBufferSizeInFrames());
		track.play();
		assertEquals(AudioTrack.PLAYSTATE_PLAYING, track.getPlayState());
		track.pause();
		assertEquals(AudioTrack.PLAYSTATE_PAUSED, track.getPlayState());
		track.flush();
		assertEquals(AudioTrack.PLAYSTATE_PAUSED, track.getPlayState());
		track.stop();
		assertEquals(AudioTrack.PLAYSTATE_STOPPED, track.getPlayState());
		track.release();
		assertEquals(AudioTrack.STATE_UNINITIALIZED, track.getState());
		try {
			track.play();
			fail("play after release");
		} catch (IllegalStateException e) {
		}
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, track.write(new short[4], 0, 4));
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, track.setVolume(1));

		AudioTrack loaded = staticMono(480);
		assertEquals(AudioTrack.STATE_NO_STATIC_DATA, loaded.getState());
		try {
			loaded.play();
			fail("play with no static data");
		} catch (IllegalStateException e) {
		}
		assertEquals(480, loaded.write(new short[480], 0, 480));
		assertEquals(AudioTrack.STATE_INITIALIZED, loaded.getState());
	}

	public void testBuilder() {
		try {
			new AudioTrack.Builder().setBufferSizeInBytes(0);
			fail("buffer of 0 bytes");
		} catch (IllegalArgumentException e) {
		}
		try {
			new AudioTrack.Builder().setOffloadedPlayback(true).build();
			fail("offloaded");
		} catch (UnsupportedOperationException e) {
		}
		try {
			stream(AudioFormat.ENCODING_PCM_16BIT, AudioFormat.CHANNEL_OUT_STEREO, 3);
			fail("a buffer of no whole frame");
		} catch (UnsupportedOperationException e) {
		}
		try {
			new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, 960, AudioTrack.MODE_STREAM, -1);
			fail("session -1");
		} catch (IllegalArgumentException e) {
		}
		AudioTrack alarm = new AudioTrack(AudioManager.STREAM_ALARM, 22050, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_8BIT, 2205,
		                                  AudioTrack.MODE_STREAM);
		tracks.add(alarm);
		assertEquals(AudioManager.STREAM_ALARM, alarm.getStreamType());
		assertEquals(AudioAttributes.USAGE_ALARM, alarm.getAudioAttributes().getUsage());
		assertEquals(22050, alarm.getSampleRate());
		assertEquals(1, alarm.getChannelCount());
		assertTrue(alarm.getAudioSessionId() > 0);
		// 8-bit frames: the answer counts bytes
		assertEquals(100, alarm.write(new byte[100], 0, 100, AudioTrack.WRITE_NON_BLOCKING));

		AudioTrack game = new AudioTrack.Builder()
		    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
		    .setSessionId(77)
		    .build();
		tracks.add(game);
		assertEquals(AudioManager.STREAM_MUSIC, game.getStreamType());
		assertEquals(77, game.getAudioSessionId());
		AudioFormat format = game.getFormat();
		assertEquals(AudioFormat.CHANNEL_OUT_STEREO, format.getChannelMask());
		assertEquals(AudioFormat.ENCODING_PCM_16BIT, format.getEncoding());
		assertEquals(RATE, game.getSampleRate());
	}

	public void testWriteCodes() {
		AudioTrack track = stereo(MIN_FRAMES);
		short[] data = new short[8];
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.write(data, 0, 8, 2));
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.write((short[])null, 0, 8));
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.write(data, -1, 4));
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.write(data, 4, 5));
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, track.write(new float[8], 0, 8, AudioTrack.WRITE_NON_BLOCKING));
		// whole frames only
		assertEquals(8, track.write(new byte[10], 0, 10, AudioTrack.WRITE_NON_BLOCKING));
		assertEquals(0, track.write(data, 0, 0));

		AudioTrack floats = stream(AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.CHANNEL_OUT_MONO, MIN_FRAMES * 4);
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, floats.write(new byte[8], 0, 8));
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, floats.write(new short[8], 0, 8));
		assertEquals(10, floats.write(new float[10], 0, 10, AudioTrack.WRITE_NON_BLOCKING));
	}

	public void testNonBlockingWrite() {
		AudioTrack track = stereo(MIN_FRAMES);
		short[] data = new short[2000];
		assertEquals(MIN_FRAMES * 2, track.write(data, 0, data.length, AudioTrack.WRITE_NON_BLOCKING));
		assertEquals(0, track.write(data, 0, data.length, AudioTrack.WRITE_NON_BLOCKING));
		track.play();
		ATLTestHooks.stepMediaClock(256);
		assertEquals(256, track.getPlaybackHeadPosition());
		assertEquals(512, track.write(data, 0, data.length, AudioTrack.WRITE_NON_BLOCKING));
	}

	public void testBlockingWriteWaits() throws InterruptedException {
		AudioTrack track = stereo(MIN_FRAMES);
		track.play();
		final int frames = MIN_FRAMES + 4800;
		final int[] wrote = new int[1];
		final long[] cpu = new long[1];
		Thread writer = new Thread(() -> {
			long start = Debug.threadCpuTimeNanos();
			wrote[0] = track.write(new short[frames * 2], 0, frames * 2);
			cpu[0] = Debug.threadCpuTimeNanos() - start;
		});
		writer.start();
		writer.join(200);
		assertTrue("the write returned with nothing played", writer.isAlive());
		long until = SystemClock.uptimeMillis() + 5000;
		while (writer.isAlive() && SystemClock.uptimeMillis() < until) {
			ATLTestHooks.stepMediaClock(256);
			SystemClock.sleep(1);
		}
		writer.join(1000);
		assertEquals(frames * 2, wrote[0]);
		assertTrue(track.getPlaybackHeadPosition() >= 4800);
		// a wait that returns at once spins through the 200 ms
		assertTrue("the write took " + cpu[0] / 1000000 + " ms of CPU time", cpu[0] < 100 * 1000000L);
	}

	public void testHeadPosition() {
		AudioTrack track = stereo(4800);
		assertEquals(4800, track.getBufferSizeInFrames());
		assertEquals(4800 * 2, track.write(new short[4800 * 2], 0, 4800 * 2));
		assertEquals(0, track.getPlaybackHeadPosition());
		track.play();
		ATLTestHooks.stepMediaClock(1000);
		assertEquals(1000, track.getPlaybackHeadPosition());
		track.pause();
		ATLTestHooks.stepMediaClock(1000);
		assertEquals(1000, track.getPlaybackHeadPosition());
		track.play();
		ATLTestHooks.stepMediaClock(500);
		assertEquals(1500, track.getPlaybackHeadPosition());
		track.stop();
		assertEquals(0, track.getPlaybackHeadPosition());
		track.flush();
		assertEquals(0, track.getPlaybackHeadPosition());
		// played again from a stop: the head starts at 0
		track.play();
		assertEquals(0, track.getPlaybackHeadPosition());
		track.write(new short[300 * 2], 0, 300 * 2);
		ATLTestHooks.stepMediaClock(300);
		assertEquals(300, track.getPlaybackHeadPosition());
		// a flush of a paused track: the head reads 0 and starts again at the play
		track.pause();
		track.flush();
		assertEquals(0, track.getPlaybackHeadPosition());
		assertEquals(AudioTrack.PLAYSTATE_PAUSED, track.getPlayState());
		track.play();
		track.write(new short[200 * 2], 0, 200 * 2);
		ATLTestHooks.stepMediaClock(200);
		assertEquals(200, track.getPlaybackHeadPosition());
	}

	// the sink holds 500 frames as a device's queue: a timestamp trails the head by them
	public void testTimestamp() {
		AudioTrack track = stereo(4800);
		AudioTimestamp stamp = new AudioTimestamp();
		assertFalse(track.getTimestamp(stamp));
		ATLTestHooks.setMediaSinkLatency(500);
		track.write(new short[4800 * 2], 0, 4800 * 2);
		track.play();
		ATLTestHooks.stepMediaClock(300);
		assertFalse("nothing heard yet", track.getTimestamp(stamp));
		ATLTestHooks.stepMediaClock(700);
		long before = System.nanoTime();
		assertTrue(track.getTimestamp(stamp));
		assertEquals(500, stamp.framePosition);
		assertTrue(stamp.nanoTime >= before && stamp.nanoTime <= System.nanoTime());
		assertEquals(1000, track.getPlaybackHeadPosition());
		track.pause();
		ATLTestHooks.stepMediaClock(500);
		assertTrue(track.getTimestamp(stamp));
		assertEquals("paused: it holds", 500, stamp.framePosition);
		track.play();
		ATLTestHooks.stepMediaClock(200);
		assertTrue(track.getTimestamp(stamp));
		assertEquals(700, stamp.framePosition);
		long time = stamp.nanoTime;
		ATLTestHooks.setMediaSinkLatency(800);
		assertTrue(track.getTimestamp(stamp));
		assertEquals("a longer queue doesn't take the position back", 700, stamp.framePosition);
		assertTrue(stamp.nanoTime >= time);
		// played again from a stop: the head starts at 0, and so do the timestamps
		track.stop();
		track.play();
		ATLTestHooks.stepMediaClock(1000);
		assertTrue(track.getTimestamp(stamp));
		assertEquals(200, stamp.framePosition);
		assertEquals(1000, track.getPlaybackHeadPosition());
		track.stop();
		assertFalse(track.getTimestamp(stamp));
		track.play();
		ATLTestHooks.stepMediaClock(300);
		assertFalse("the queue still holds frames from before the stop", track.getTimestamp(stamp));
		ATLTestHooks.stepMediaClock(1000);
		assertTrue(track.getTimestamp(stamp));
		assertEquals(500, stamp.framePosition);
		assertEquals(1300, track.getPlaybackHeadPosition());
	}

	private final class Heard implements AudioTrack.OnPlaybackPositionUpdateListener {
		final StringBuilder events = new StringBuilder();
		Looper looper;

		@Override
		public synchronized void onMarkerReached(AudioTrack track) {
			looper = Looper.myLooper();
			events.append("marker ");
			notifyAll();
		}

		@Override
		public synchronized void onPeriodicNotification(AudioTrack track) {
			looper = Looper.myLooper();
			events.append("period ");
			notifyAll();
		}

		synchronized String await(String want) throws InterruptedException {
			long until = SystemClock.uptimeMillis() + 2000;
			while (!events.toString().equals(want) && SystemClock.uptimeMillis() < until)
				wait(until - SystemClock.uptimeMillis());
			return events.toString();
		}
	}

	public void testMarkerAndPeriods() throws InterruptedException {
		thread = new HandlerThread("listener");
		thread.start();
		AudioTrack track = stereo(4800);
		Heard heard = new Heard();
		track.setPlaybackPositionUpdateListener(heard, new Handler(thread.getLooper()));
		assertEquals(AudioTrack.SUCCESS, track.setNotificationMarkerPosition(1000));
		assertEquals(AudioTrack.SUCCESS, track.setPositionNotificationPeriod(500));
		assertEquals(1000, track.getNotificationMarkerPosition());
		assertEquals(500, track.getPositionNotificationPeriod());
		track.write(new short[4800 * 2], 0, 4800 * 2);
		track.play();
		ATLTestHooks.stepMediaClock(1200);
		// the marker first, then a period for each one passed: 500 and 1000
		assertEquals("marker period period ", heard.await("marker period period "));
		assertEquals(thread.getLooper(), heard.looper);
		ATLTestHooks.stepMediaClock(300);
		assertEquals("marker period period period ", heard.await("marker period period period "));
		// stop keeps the marker and the period; a replay from the stop counts from 0, on what the
		// stop left to play, and the marker comes again
		track.stop();
		track.play();
		ATLTestHooks.stepMediaClock(1000);
		assertEquals("marker period period period marker period period ", heard.await("marker period period period marker period period "));
		// a flush clears them
		track.pause();
		track.flush();
		assertEquals(0, track.getNotificationMarkerPosition());
		assertEquals(0, track.getPositionNotificationPeriod());
	}

	public void testStaticLoop() {
		AudioTrack track = staticMono(480);
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, stereo(MIN_FRAMES).setLoopPoints(0, 100, 1));
		track.write(new short[480], 0, 480);
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.setLoopPoints(0, 481, 1));
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.setLoopPoints(100, 100, 1));
		// shorter than AudioTrack.cpp's MIN_LOOP, 16 frames
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.setLoopPoints(0, 10, 1));
		assertEquals(AudioTrack.SUCCESS, track.setLoopPoints(0, 480, 2));
		track.play();
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, track.setLoopPoints(0, 480, 1));
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, track.setPlaybackHeadPosition(0));
		assertEquals(AudioTrack.ERROR_INVALID_OPERATION, track.reloadStaticData());
		// the data and two loops more: 3 * 480 frames, then it holds
		assertEquals(1440, stepTo(track, 1440));
		ATLTestHooks.stepMediaClock(480);
		SystemClock.sleep(50);
		ATLTestHooks.stepMediaClock(480);
		assertEquals(1440, track.getPlaybackHeadPosition());
		track.stop();
		assertEquals(AudioTrack.SUCCESS, track.setPlaybackHeadPosition(240));
		assertEquals(AudioTrack.ERROR_BAD_VALUE, track.setPlaybackHeadPosition(481));
		// from 240 to the end once
		track.play();
		assertEquals(240, stepTo(track, 240));
		ATLTestHooks.stepMediaClock(240);
		SystemClock.sleep(50);
		assertEquals(240, track.getPlaybackHeadPosition());
		track.stop();
		assertEquals(AudioTrack.SUCCESS, track.reloadStaticData());
		track.play();
		assertEquals(240, stepTo(track, 240));
		AudioTimestamp stamp = new AudioTimestamp();
		assertTrue(track.getTimestamp(stamp));
		assertEquals(240, stamp.framePosition);
		// a reload while paused starts the head over; the play after it keeps the base
		track.pause();
		assertEquals(240, track.getPlaybackHeadPosition());
		assertEquals(AudioTrack.SUCCESS, track.reloadStaticData());
		assertEquals(0, track.getPlaybackHeadPosition());
		track.play();
		assertEquals(100, stepTo(track, 100));
		assertTrue(track.getTimestamp(stamp));
		assertEquals("and the timestamps", 100, stamp.framePosition);
		assertEquals(480, stepTo(track, 480));
	}

	public void testMusicActive() {
		AudioManager audio = (AudioManager)getInstrumentation().getTargetContext().getSystemService(android.content.Context.AUDIO_SERVICE);
		AudioTrack track = stereo(MIN_FRAMES);
		assertFalse(audio.isMusicActive());
		track.play();
		assertTrue(audio.isMusicActive());
		track.pause();
		assertFalse(audio.isMusicActive());
		track.play();
		track.release();
		assertFalse(audio.isMusicActive());
	}

	// made and played on a thread that ends, so no stack holds it
	private void playAndDrop(java.util.function.Supplier<AudioTrack> make) throws InterruptedException {
		Thread maker = new Thread(() -> make.get().play());
		maker.start();
		maker.join();
	}

	private static void collectUntilStreams(int open) throws InterruptedException {
		for (int i = 0; i < 100 && ATLTestHooks.openMediaStreams() > open; i++) {
			Runtime.getRuntime().gc();
			System.runFinalization();
			Thread.sleep(20);
		}
		assertEquals(open, ATLTestHooks.openMediaStreams());
	}

	public void testADroppedPlayingTrackEnds() throws InterruptedException {
		AudioManager audio = (AudioManager)getInstrumentation().getTargetContext().getSystemService(android.content.Context.AUDIO_SERVICE);
		int open = ATLTestHooks.openMediaStreams();
		playAndDrop(() -> {
			AudioTrack track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, 960,
			                                  AudioTrack.MODE_STATIC);
			track.write(new short[480], 0, 480);
			track.setLoopPoints(0, 480, -1);
			return track;
		});
		assertEquals(open + 1, ATLTestHooks.openMediaStreams());
		collectUntilStreams(open);
		assertFalse(audio.isMusicActive());
	}

	public void testADroppedTrackWithAMarkerDueEnds() throws InterruptedException {
		thread = new HandlerThread("listener");
		thread.start();
		int open = ATLTestHooks.openMediaStreams();
		playAndDrop(() -> {
			AudioTrack track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, 9600,
			                                  AudioTrack.MODE_STREAM);
			track.setPlaybackPositionUpdateListener(new Heard(), new Handler(thread.getLooper()));
			track.setNotificationMarkerPosition(1000);
			return track;
		});
		collectUntilStreams(open);
	}

	public void testAReferencedTrackPlaysOnThroughACollection() throws InterruptedException {
		thread = new HandlerThread("listener");
		thread.start();
		Heard heard = new Heard();
		AudioTrack track = stereo(4800);
		track.setPlaybackPositionUpdateListener(heard, new Handler(thread.getLooper()));
		track.setNotificationMarkerPosition(1000);
		track.write(new short[4800 * 2], 0, 4800 * 2);
		track.play();
		for (int i = 0; i < 5; i++) {
			Runtime.getRuntime().gc();
			System.runFinalization();
		}
		ATLTestHooks.stepMediaClock(1200);
		assertEquals("marker ", heard.await("marker "));
		assertEquals(1200, track.getPlaybackHeadPosition());
	}
}

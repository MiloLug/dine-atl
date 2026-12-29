// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.phone;

import android.atl.ATLTestHooks;
import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.SoundPool;
import android.os.SystemClock;
import android.util.Log;

import dev.dine.appcode.media.shared.Raw;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/* The phone's own output, at volume 0. */
public class OutputTest extends android.test.InstrumentationTestCase {
	private static final int RATE = 48000;
	private static final int RENDER_MS = 2000; // an engine's start: about 100 ms on the speaker, longer on other routes

	private AudioManager audio;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ATLTestHooks.takeMachine();
		audio = (AudioManager)getInstrumentation().getTargetContext().getSystemService(Context.AUDIO_SERVICE);
	}

	@Override
	protected void tearDown() throws Exception {
		ATLTestHooks.releaseMachine();
		super.tearDown();
	}

	private static void assertRenders(long before) {
		for (long end = SystemClock.uptimeMillis() + RENDER_MS; ATLTestHooks.renderedFrames() <= before; SystemClock.sleep(50))
			assertTrue("the device rendered nothing", SystemClock.uptimeMillis() < end);
	}

	private static AudioTrack track() {
		int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
		AudioTrack track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT, min,
		                                  AudioTrack.MODE_STREAM);
		track.setVolume(0);
		return track;
	}

	public void testItsProperties() {
		String rate = audio.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE);
		assertTrue(rate, rate.equals("44100") || rate.equals("48000"));
		assertTrue(Integer.parseInt(audio.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)) > 0);
		int music = audio.getStreamVolume(AudioManager.STREAM_MUSIC), ring = audio.getStreamVolume(AudioManager.STREAM_RING);
		assertTrue("music " + music + ", ring " + ring, music >= 0 && music <= 15 && ring >= 0 && ring <= 7);
	}

	public void testItRendersATrack() {
		long before = ATLTestHooks.renderedFrames();
		AudioTrack track = track();
		track.play();
		track.write(new short[RATE], 0, RATE);
		assertRenders(before);
		track.release();
	}

	public void testItRendersASound() throws Exception {
		SoundPool pool = new SoundPool.Builder().build();
		CountDownLatch loaded = new CountDownLatch(1);
		getInstrumentation().runOnMainSync(() -> pool.setOnLoadCompleteListener((p, id, status) -> loaded.countDown()));
		int sound = pool.load(Raw.fd(getInstrumentation().getTargetContext(), "blip_wav"), 1);
		assertTrue(loaded.await(10, TimeUnit.SECONDS));
		long before = ATLTestHooks.renderedFrames();
		pool.play(sound, 0, 0, 1, -1, 1);
		assertRenders(before);
		pool.release();
	}

	/* A device that takes more at once than a track was opened for: its room grows to hold two passes, so a write keeps the
	 * pace, less what the room holds; one that grew no room takes about two seconds. A route may keep its pass, Bluetooth at
	 * 44100 Hz does: then there is nothing to check. */
	public void testATrackGrowsWithTheDevicesPass() {
		int before = Integer.parseInt(audio.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER));
		AudioTrack track = track();
		int pass = ATLTestHooks.setMediaDevicePass(4096);
		try {
			assertTrue("the backend has no say in the pass", pass > 0);
			if (pass <= before) {
				Log.i("media", "the device kept its pass of " + pass + " frames: not checked");
				return;
			}
			track.play();
			long start = SystemClock.uptimeMillis();
			track.write(new short[RATE * 2], 0, RATE * 2);
			long ms = SystemClock.uptimeMillis() - start;
			assertTrue("the write took " + ms + " ms", ms >= 500 && ms <= 1400);
			assertTrue(track.getBufferSizeInFrames() + " frames for passes of " + pass, track.getBufferSizeInFrames() >= 2 * pass);
		} finally {
			ATLTestHooks.setMediaDevicePass(0);
			track.release();
		}
	}
}

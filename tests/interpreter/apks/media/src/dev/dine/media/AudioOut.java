// SPDX-License-Identifier: MIT
package dev.dine.media;

import android.atl.ATLTestHooks;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.os.Debug;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/* The AudioTrack section: a stream track's states and a blocking write a second long on a worker
 * thread (its time and its CPU time: a write that spins instead of waiting burns the second), a
 * static track's marker on the main thread, then a second's write while the device takes more at
 * once than the track was opened with. */
class AudioOut {
	private static final int RATE = 48000;
	private final AudioManager audio;
	private final Handler handler;
	private final Runnable next;
	private static AudioTrack marked; // until its marker: a playing track is held by nothing else

	AudioOut(AudioManager audio, Handler handler, Runnable next) {
		this.audio = audio;
		this.handler = handler;
		this.next = next;
	}

	void run() {
		new Thread(() -> {
			stream();
			floats();
			handler.post(this::marker);
		}).start();
	}

	private static AudioTrack track(int encoding, int mask, int bytes) {
		return new AudioTrack.Builder()
		    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
		    .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setEncoding(encoding).setChannelMask(mask).build())
		    .setBufferSizeInBytes(bytes)
		    .build();
	}

	private void stream() {
		long rendered = ATLTestHooks.renderedFrames();
		int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
		MainActivity.log("out min-buffer " + min);
		AudioTrack track = track(AudioFormat.ENCODING_PCM_16BIT, AudioFormat.CHANNEL_OUT_STEREO, min);
		int frames = track.getBufferSizeInFrames();
		MainActivity.log("out open state " + track.getState() + " play-state " + track.getPlayState() + " frames " + frames
		                 + " stream " + track.getStreamType() + " session-odd " + (track.getAudioSessionId() % 2 == 1));
		MainActivity.log("out volume " + track.setVolume(0));
		track.play();
		short[] second = new short[(RATE + frames) * 2];
		long start = SystemClock.uptimeMillis();
		long cpu = Debug.threadCpuTimeNanos();
		int wrote = track.write(second, 0, second.length);
		MainActivity.log("out write " + wrote + " in " + (SystemClock.uptimeMillis() - start) + " ms cpu "
		                 + (Debug.threadCpuTimeNanos() - cpu) / 1000000 + " ms");
		int head = track.getPlaybackHeadPosition();
		MainActivity.log("out head-after-write " + (head >= RATE && head <= RATE + frames));
		// frames a device's render passes took, apart from a clock's
		MainActivity.log("out rendered " + (ATLTestHooks.renderedFrames() > rendered));
		// a device's timestamp is near the call, on System.nanoTime's clock
		AudioTimestamp stamp = new AudioTimestamp();
		boolean got = track.getTimestamp(stamp);
		long now = System.nanoTime();
		MainActivity.log("out timestamp " + got + " near-now " + (Math.abs(stamp.nanoTime - now) < 1000000000L) + " behind-head "
		                 + (stamp.framePosition <= track.getPlaybackHeadPosition()));
		track.pause();
		head = track.getPlaybackHeadPosition();
		SystemClock.sleep(100);
		MainActivity.log("out paused play-state " + track.getPlayState() + " head-holds " + (track.getPlaybackHeadPosition() == head));
		track.stop();
		MainActivity.log("out stopped play-state " + track.getPlayState() + " head " + track.getPlaybackHeadPosition());
		track.flush();
		track.play();
		MainActivity.log("out replayed head " + track.getPlaybackHeadPosition());
		MainActivity.log("out non-blocking " + track.write(new short[frames * 4], 0, frames * 4, AudioTrack.WRITE_NON_BLOCKING) + " of " + frames * 2);
		track.release();
		MainActivity.log("out released state " + track.getState() + " write " + track.write(new short[4], 0, 4));
		try {
			track.play();
			MainActivity.log("out play-after-release returned");
		} catch (IllegalStateException e) {
			MainActivity.log("out play-after-release IllegalStateException");
		}
	}

	private void floats() {
		AudioTrack track = track(AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.CHANNEL_OUT_MONO, 4800 * 4);
		MainActivity.log("out float write " + track.write(new float[480], 0, 480, AudioTrack.WRITE_NON_BLOCKING)
		                 + " bytes " + track.write(new byte[8], 0, 8));
		track.release();
	}

	// a backend that can make its device take 4096 frames a pass: a track opened for smaller ones
	// grows to hold two, so its blocking write keeps the real-time pace; a route may keep its pass
	// (iOS on Bluetooth at 44100 Hz)
	private void bigPasses() {
		int before = Integer.parseInt(audio.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER));
		int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
		AudioTrack track = track(AudioFormat.ENCODING_PCM_16BIT, AudioFormat.CHANNEL_OUT_STEREO, min);
		int pass = ATLTestHooks.setMediaDevicePass(4096);
		try {
			if (pass == 0) {
				MainActivity.log("out big-pass 0");
				return;
			}
			if (pass <= before) {
				MainActivity.log("out big-pass refused " + pass + " from " + before);
				return;
			}
			track.setVolume(0);
			track.play();
			long start = SystemClock.uptimeMillis();
			track.write(new short[RATE * 2], 0, RATE * 2);
			MainActivity.log("out big-pass " + pass + " from " + before + " write " + (SystemClock.uptimeMillis() - start) + " ms holds-two "
			                 + (track.getBufferSizeInFrames() >= 2 * pass));
		} finally {
			ATLTestHooks.setMediaDevicePass(0);
			track.release();
		}
	}

	private void marker() {
		// a rate the phone's device doesn't run at: its mixer converts
		AudioTrack track = new AudioTrack(AudioManager.STREAM_MUSIC, 44100, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
		                                  4800 * 2, AudioTrack.MODE_STATIC);
		MainActivity.log("out static state " + track.getState());
		MainActivity.log("out static write " + track.write(new byte[4800 * 2], 0, 4800 * 2) + " state " + track.getState());
		long start = SystemClock.uptimeMillis();
		track.setNotificationMarkerPosition(4800);
		track.setPlaybackPositionUpdateListener(new AudioTrack.OnPlaybackPositionUpdateListener() {
			@Override
			public void onMarkerReached(AudioTrack t) {
				MainActivity.log("out marker head-reached " + (t.getPlaybackHeadPosition() >= 4800) + " after "
				                 + (SystemClock.uptimeMillis() - start) + " ms on-main " + (Looper.myLooper() == Looper.getMainLooper()));
				t.release();
				marked = null;
				// last: it changes the device's passes, which the marker's time shouldn't see
				new Thread(() -> {
					bigPasses();
					handler.post(next);
				}).start();
			}

			@Override
			public void onPeriodicNotification(AudioTrack t) {}
		});
		marked = track;
		track.play();
	}
}

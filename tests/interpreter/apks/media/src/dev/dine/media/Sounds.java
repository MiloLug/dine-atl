// SPDX-License-Identifier: MIT
package dev.dine.media;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.Handler;
import android.os.SystemClock;

/* The SoundPool section, first, so its voices start an output nobody started: our own wav (mono,
 * 22050 Hz) and ogg (stereo, 44100 Hz) from res/raw, their load statuses on the main Looper, two
 * voices at volume 0 and whether a device rendered for them. */
class Sounds {
	private static final int LOAD_MS = 10000;
	// an engine's start: about 100 ms on the speaker, longer on other routes and after a launch
	private static final int RENDER_MS = 2000;
	private final Activity activity;
	private final Handler handler;
	private final Runnable next;
	private SoundPool pool;
	private int wav, ogg;
	private Integer wavStatus, oggStatus;
	private final Runnable timeout = () -> {
		MainActivity.log("sound loads timed out");
		end();
	};

	Sounds(Activity activity, Handler handler, Runnable next) {
		this.activity = activity;
		this.handler = handler;
		this.next = next;
	}

	void run() {
		pool = new SoundPool.Builder()
		           .setMaxStreams(2)
		           .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
		           .build();
		pool.setOnLoadCompleteListener((p, sampleId, status) -> {
			if (sampleId == wav)
				wavStatus = status;
			else if (sampleId == ogg)
				oggStatus = status;
			if (wavStatus != null && oggStatus != null) {
				handler.removeCallbacks(timeout);
				MainActivity.log("sound loaded wav " + wavStatus + " ogg " + oggStatus);
				play();
			}
		});
		wav = pool.load(activity, R.raw.blip_wav, 1);
		ogg = pool.load(activity, R.raw.blip_ogg, 1);
		MainActivity.log("sound load " + wav + " " + ogg);
		handler.postDelayed(timeout, LOAD_MS);
	}

	private void play() {
		long rendered = ATLTestHooks.renderedFrames();
		int first = pool.play(wav, 0, 0, 1, -1, 1);
		int second = pool.play(ogg, 0, 0, 1, -1, 1);
		MainActivity.log("sound play " + first + " " + second);
		awaitRendered(rendered, SystemClock.uptimeMillis(), first, second);
	}

	private void awaitRendered(long rendered, long since, int first, int second) {
		boolean did = ATLTestHooks.renderedFrames() > rendered;
		if (!did && SystemClock.uptimeMillis() - since < RENDER_MS) {
			handler.postDelayed(() -> awaitRendered(rendered, since, first, second), 50);
			return;
		}
		MainActivity.log("sound rendered " + did);
		pool.stop(first);
		pool.stop(second);
		MainActivity.log("sound unload " + pool.unload(wav) + " " + pool.unload(ogg) + " " + pool.unload(wav));
		end();
	}

	private void end() {
		pool.release();
		next.run();
	}
}

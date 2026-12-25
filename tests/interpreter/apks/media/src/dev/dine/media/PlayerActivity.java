// SPDX-License-Identifier: MIT
package dev.dine.media;

import android.app.Activity;
import android.content.res.AssetFileDescriptor;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.IOException;

/* For the media:player rows, at volume 0. Lines start "media: player ". */
public class PlayerActivity extends Activity {
	private static final int LOOPS_MS = 10000;
	private final Handler handler = new Handler();
	private MediaPlayer player;
	private int duration;
	private long started;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		player = open(R.raw.tone_m4a);
		try {
			player.prepare();
		} catch (IOException e) {
			MainActivity.log("player prepare IOException");
			player.release();
			async();
			return;
		}
		duration = player.getDuration();
		MainActivity.log("player prepare duration " + duration);
		player.setOnCompletionListener(mp -> {
			ended("completed");
			middle();
		});
		start();
	}

	private MediaPlayer open(int resource) {
		MediaPlayer opened = new MediaPlayer();
		try (AssetFileDescriptor afd = getResources().openRawResourceFd(resource)) {
			opened.setDataSource(afd);
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		opened.setVolume(0, 0);
		return opened;
	}

	private void start() {
		started = SystemClock.uptimeMillis();
		player.start();
		MainActivity.log("player started at " + player.getCurrentPosition() + " playing " + player.isPlaying());
	}

	private void ended(String what) {
		MainActivity.log("player " + what + " after " + (SystemClock.uptimeMillis() - started) + " ms at " + player.getCurrentPosition()
		                 + " playing " + player.isPlaying() + " on-main " + (Looper.myLooper() == Looper.getMainLooper()));
	}

	private void middle() {
		player.setOnSeekCompleteListener(mp -> {
			MainActivity.log("player seeked to " + player.getCurrentPosition());
			player.setOnCompletionListener(again -> {
				ended("completed-from-middle");
				loop();
			});
			start();
		});
		player.seekTo(duration / 2, MediaPlayer.SEEK_CLOSEST);
	}

	private void loop() {
		player.setOnCompletionListener(mp -> MainActivity.log("player a loop completed"));
		player.setLooping(true);
		start();
		watchLoops(0, 0);
	}

	// until the position went back to the start twice
	private void watchLoops(int last, int loops) {
		int at = player.getCurrentPosition();
		int seen = at < last ? loops + 1 : loops;
		if (seen < 2 && SystemClock.uptimeMillis() - started < LOOPS_MS) {
			handler.postDelayed(() -> watchLoops(at, seen), duration / 8);
			return;
		}
		MainActivity.log("player looped " + seen + " playing " + player.isPlaying());
		player.release();
		async();
	}

	private void async() {
		player = open(R.raw.tone_mp3);
		player.setOnPreparedListener(mp -> {
			duration = player.getDuration();
			MainActivity.log("player async duration " + duration);
			start();
		});
		player.setOnCompletionListener(mp -> {
			ended("async-completed");
			end();
		});
		player.setOnErrorListener((mp, what, extra) -> {
			MainActivity.log("player async error " + what + " " + extra);
			end();
			return true;
		});
		player.prepareAsync();
		MainActivity.log("player async preparing");
	}

	private void end() {
		player.release();
		MainActivity.log("player done");
		finish();
	}
}

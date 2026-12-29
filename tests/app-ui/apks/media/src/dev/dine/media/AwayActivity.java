// SPDX-License-Identifier: MIT
package dev.dine.media;

import android.app.Activity;
import android.content.res.AssetFileDescriptor;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.SystemClock;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;

/* For the media:away-ios row, which sends Dine away and back: an AVPlayer's file and an Ogg one loop at volume 0,
 * and a third player waits for a server that answers after the return only. The process sleeps while Dine
 * is away, so a long pause between two looks is the trip. Lines start "media: away ". */
public class AwayActivity extends Activity {
	private static final int LOOK_MS = 20, ASLEEP_MS = 3000, LEAVES_MS = 60000, PLAYS_ON_MS = 1500, ANSWERS_AFTER_MS = 1000, RETURNS_MS = 15000;

	private static final class Playing {
		final String name;
		final MediaPlayer player = new MediaPlayer();
		int at, played;
		long moved; // when it last did

		Playing(String name) {
			this.name = name;
		}

		void look(long now) {
			int position = player.getCurrentPosition();
			if (position == at)
				return;
			played += (position - at + player.getDuration()) % player.getDuration();
			at = position;
			moved = now;
		}
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		new Thread(this::run).start();
	}

	private Playing loop(String name, int resource) throws IOException {
		Playing playing = new Playing(name);
		try (AssetFileDescriptor afd = getResources().openRawResourceFd(resource)) {
			playing.player.setDataSource(afd);
		}
		playing.player.setVolume(0, 0);
		playing.player.setLooping(true);
		playing.player.prepare();
		playing.player.start();
		return playing;
	}

	private static void log(String line) {
		MainActivity.log("away " + line);
	}

	private void run() {
		try {
			CountDownLatch answers = new CountDownLatch(1);
			FileServer server = new FileServer(MainActivity.bytes(this, R.raw.tone_m4a), "audio/mp4", false, answers);
			MediaPlayer waiting = new MediaPlayer();
			waiting.setOnPreparedListener(mp -> log("http prepared"));
			waiting.setOnErrorListener((mp, what, extra) -> {
				log("http error " + what + " " + extra);
				return true;
			});
			waiting.setDataSource(server.url());
			waiting.prepareAsync();
			Playing[] all = {loop("m4a", R.raw.tone_m4a), loop("ogg", R.raw.blip_ogg)};
			sleepThrough(all);
			SystemClock.sleep(ANSWERS_AFTER_MS);
			answers.countDown();
			long end = SystemClock.uptimeMillis() + RETURNS_MS;
			for (Playing playing : all) {
				playing.look(SystemClock.uptimeMillis());
				playing.played = 0;
			}
			while (SystemClock.uptimeMillis() < end && !(all[0].played > PLAYS_ON_MS && all[1].played > PLAYS_ON_MS)) {
				SystemClock.sleep(LOOK_MS);
				for (Playing playing : all)
					playing.look(SystemClock.uptimeMillis());
			}
			for (Playing playing : all) {
				log(playing.name + " played on " + (playing.played > PLAYS_ON_MS));
				playing.player.release();
			}
			SystemClock.sleep(ANSWERS_AFTER_MS);
			waiting.release();
			server.close();
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		log("done");
		runOnUiThread(this::finish);
	}

	private void sleepThrough(Playing[] all) {
		boolean told = false;
		long before = SystemClock.uptimeMillis(), start = before;
		for (long now = before; now - before < ASLEEP_MS; now = SystemClock.uptimeMillis()) {
			if (now - start > LEAVES_MS) {
				log("never asleep");
				return;
			}
			before = now;
			for (Playing playing : all)
				playing.look(now);
			if (!told && all[0].played > PLAYS_ON_MS && all[1].played > PLAYS_ON_MS) {
				log("playing");
				told = true;
			}
			SystemClock.sleep(LOOK_MS);
		}
		// where the hold fails, a player runs on until the process sleeps
		for (Playing playing : all)
			log(playing.name + " stood for " + (before - playing.moved) + " ms");
	}
}

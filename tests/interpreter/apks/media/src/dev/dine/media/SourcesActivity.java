// SPDX-License-Identifier: MIT
package dev.dine.media;

import android.app.Activity;
import android.content.res.AssetFileDescriptor;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.Bundle;
import android.os.SystemClock;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/* For the media:player-ios row, at volume 0, one source after the other: the first third plays, then
 * from two thirds to the end; then it loops, with a seek in the second round, and the looping ends
 * shortly before a round does. A live stream only plays to its end. Lines start "media: source <name> ". */
public class SourcesActivity extends Activity {
	private static final byte[] WEBM = {0x1a, 0x45, (byte)0xdf, (byte)0xa3, (byte)0x87, 0x42, (byte)0x82, (byte)0x84, 'w', 'e', 'b', 'm'};
	private static final int EVENT_S = 10;
	private final LinkedBlockingQueue<String> events = new LinkedBlockingQueue<>();
	private MediaPlayer player;
	private String name;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		new Thread(this::playAll).start();
	}

	private void playAll() {
		try {
			resource("m4a", R.raw.tone_m4a);
			resource("mp3", R.raw.tone_mp3);
			resource("ogg", R.raw.blip_ogg);
			FileServer server = new FileServer(MainActivity.bytes(this, R.raw.tone_m4a), "audio/mp4", false);
			open("http");
			player.setDataSource(server.url());
			play();
			server.close();
			server = new FileServer(MainActivity.bytes(this, R.raw.tone_mp3), "audio/mpeg", true);
			open("live");
			player.setDataSource(server.url());
			player.setPlaybackParams(new PlaybackParams().setSpeed(1.5f));
			player.prepareAsync();
			String prepared = event();
			int duration = player.getDuration();
			log("speed " + player.getPlaybackParams().getSpeed());
			player.start();
			log(prepared + " duration " + duration + " then " + event() + " playing " + player.isPlaying());
			player.release();
			events.clear();
			server.close();
			File file = new File(getCacheDir(), "header.webm");
			try (FileOutputStream out = new FileOutputStream(file)) {
				out.write(WEBM);
			}
			open("webm");
			player.setDataSource(file.getPath());
			play();
			releaseMany();
		} catch (IOException | InterruptedException e) {
			throw new RuntimeException(e);
		}
		MainActivity.log("sources done");
		runOnUiThread(this::finish);
	}

	/* Released at every stage of a start, for a crash that a state change on its way to a closed player would be. */
	private void releaseMany() throws IOException {
		FileServer server = new FileServer(MainActivity.bytes(this, R.raw.tone_m4a), "audio/mp4", false);
		for (int i = 0; i < 120; i++) {
			open("many");
			if (i % 2 == 0) {
				player.setDataSource(server.url());
			} else {
				try (AssetFileDescriptor afd = getResources().openRawResourceFd(R.raw.tone_m4a)) {
					player.setDataSource(afd);
				}
			}
			player.setOnPreparedListener(MediaPlayer::start);
			player.prepareAsync();
			SystemClock.sleep(i);
			player.release();
		}
		server.close();
		log("released");
	}

	private void open(String source) {
		name = source;
		player = new MediaPlayer();
		player.setVolume(0, 0);
		player.setOnPreparedListener(mp -> events.add("prepared"));
		player.setOnSeekCompleteListener(mp -> events.add("seeked"));
		player.setOnCompletionListener(mp -> events.add("completed"));
		player.setOnErrorListener((mp, what, extra) -> events.add("error " + what + " " + extra));
	}

	private void resource(String source, int resource) throws IOException, InterruptedException {
		open(source);
		try (AssetFileDescriptor afd = getResources().openRawResourceFd(resource)) {
			player.setDataSource(afd);
		}
		play();
	}

	private void log(String line) {
		MainActivity.log("source " + name + " " + line);
	}

	private String event() throws InterruptedException {
		return events.poll(EVENT_S, TimeUnit.SECONDS);
	}

	private void play() throws InterruptedException {
		player.prepareAsync();
		String event = event();
		if ("prepared".equals(event))
			play(player.getDuration());
		else
			log(event);
		player.release();
		events.clear();
	}

	private void play(int duration) throws InterruptedException {
		log("duration " + duration);
		long start = SystemClock.uptimeMillis();
		player.start();
		int at = waitFor(duration / 3);
		log("advanced to " + at + " after " + (SystemClock.uptimeMillis() - start) + " ms");
		player.seekTo(duration * 2 / 3, MediaPlayer.SEEK_CLOSEST);
		String event = event();
		start = SystemClock.uptimeMillis();
		log(event + " to " + player.getCurrentPosition() + " playing " + player.isPlaying());
		event = event();
		log(event + " after " + (SystemClock.uptimeMillis() - start) + " ms at " + player.getCurrentPosition() + " playing " + player.isPlaying());

		player.setLooping(true);
		start = SystemClock.uptimeMillis();
		player.start();
		waitFor(duration / 2);
		waitForRound();
		player.seekTo(duration / 2, MediaPlayer.SEEK_CLOSEST);
		event = event();
		waitForRound();
		waitFor(duration - 60);
		player.setLooping(false);
		log("loop " + event + " then " + event() + " after " + (SystemClock.uptimeMillis() - start) + " ms at " + player.getCurrentPosition()
		    + " playing " + player.isPlaying());
		SystemClock.sleep(duration + 200);
		log("loop over at " + player.getCurrentPosition() + " more events " + events.size());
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
}

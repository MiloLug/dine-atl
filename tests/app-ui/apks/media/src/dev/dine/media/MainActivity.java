// SPDX-License-Identifier: MIT
package dev.dine.media;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.media.SoundPool;
import android.os.Bundle;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/* Asks for the microphone, then uses each part of the media slot once, for the lines of the none backend and gtk's host, which
 * refuses the microphone. */
public class MainActivity extends Activity {
	private static final int RATE = 48000;

	static byte[] bytes(Context context, int resource) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (InputStream in = context.getResources().openRawResource(resource)) {
			byte[] part = new byte[8192];
			for (int n; (n = in.read(part)) > 0;)
				out.write(part, 0, n);
		}
		return out.toByteArray();
	}

	static void log(String line) {
		Log.i("media", "media: " + line);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 1);
	}

	@Override
	public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
		log("microphone result " + results[0]);
		int bytes = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
		new AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bytes).release();
		playTrack();
		AudioManager audio = (AudioManager)getSystemService(AUDIO_SERVICE);
		audio.getStreamVolume(AudioManager.STREAM_MUSIC);
		audio.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER);
		openFiles();
		SoundPool pool = new SoundPool.Builder().build();
		pool.setOnLoadCompleteListener((p, id, status) -> {
			pool.stop(pool.play(id, 0, 0, 1, 0, 1));
			pool.unload(id);
			pool.release();
			finish();
		});
		pool.load(this, R.raw.blip_wav, 1);
	}

	private void playTrack() {
		int bytes = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
		AudioTrack track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT, bytes,
		                                  AudioTrack.MODE_STREAM);
		track.setVolume(0);
		track.play();
		track.write(new byte[2 * bytes], 0, 2 * bytes); // the second half waits for the first
		track.getBufferSizeInFrames();
		track.getTimestamp(new AudioTimestamp());
		track.pause();
		track.flush();
		track.play();
		track.stop();
		track.release();
	}

	private interface Source {
		void set(AssetFileDescriptor file) throws IOException;
	}

	private void open(Source source) {
		try (AssetFileDescriptor file = getResources().openRawResourceFd(R.raw.tone_m4a)) {
			source.set(file);
		} catch (IOException | RuntimeException e) { // the none backend's
			Log.i("media", "open", e);
		}
	}

	private void openFiles() {
		MediaPlayer player = new MediaPlayer();
		open(file -> {
			player.setDataSource(file);
			player.prepare();
		});
		player.release();
		MediaExtractor extractor = new MediaExtractor();
		open(extractor::setDataSource);
		extractor.release();
		MediaMetadataRetriever retriever = new MediaMetadataRetriever();
		open(file -> retriever.setDataSource(file.getFileDescriptor(), file.getStartOffset(), file.getLength()));
		retriever.release();
		open(file -> MediaCodec.createDecoderByType("audio/mp4a-latm").release());
	}
}

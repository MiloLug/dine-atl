package dev.dine.media;

import android.app.Activity;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;

/* For the checks a person makes by ear or by hand (no row starts it): "Start tone" plays a 440 Hz
 * sine through a stream AudioTrack until "Stop tone", so the route can change or an interruption
 * come meanwhile; "Read volume" logs the music volume, to follow the volume buttons. Lines start
 * "media: by-hand ". */
public class ByHandActivity extends Activity {
	private static final int RATE = 48000;
	// the tone's thread; a stop clears it, so a quick restart can't keep the old one playing
	private volatile Thread player;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		LinearLayout layout = new LinearLayout(this);
		layout.setOrientation(LinearLayout.VERTICAL);
		Button start = new Button(this);
		start.setText("Start tone");
		start.setOnClickListener(v -> {
			if (player == null) {
				player = new Thread(this::tone);
				player.start();
			}
		});
		layout.addView(start);
		Button stop = new Button(this);
		stop.setText("Stop tone");
		stop.setOnClickListener(v -> player = null);
		layout.addView(stop);
		Button volume = new Button(this);
		volume.setText("Read volume");
		AudioManager audio = (AudioManager)getSystemService(AUDIO_SERVICE);
		volume.setOnClickListener(v -> MainActivity.log("by-hand volume " + audio.getStreamVolume(AudioManager.STREAM_MUSIC)));
		layout.addView(volume);
		setContentView(layout);
	}

	@Override
	protected void onDestroy() {
		player = null;
		super.onDestroy();
	}

	private void tone() {
		short[] samples = new short[RATE / 10];
		AudioTrack track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
		                                  AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT),
		                                  AudioTrack.MODE_STREAM);
		track.play();
		long wrote = 0;
		for (long at = 0; player == Thread.currentThread(); at += samples.length) {
			for (int i = 0; i < samples.length; i++)
				samples[i] = (short)(8000 * Math.sin(2 * Math.PI * 440 * (at + i) / RATE));
			int n = track.write(samples, 0, samples.length);
			if (n < 0)
				break;
			wrote += n;
		}
		MainActivity.log("by-hand tone wrote " + wrote);
		track.stop();
		track.release();
	}
}

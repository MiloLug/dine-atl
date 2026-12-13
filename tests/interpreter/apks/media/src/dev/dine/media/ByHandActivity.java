package dev.dine.media;

import android.app.Activity;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;

/* For the checks a person makes by ear (no row starts it): the tone button plays a 440 Hz sine
 * for a second through a stream AudioTrack. Lines start "media: by-hand ". */
public class ByHandActivity extends Activity {
	private static final int RATE = 48000;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		LinearLayout layout = new LinearLayout(this);
		layout.setOrientation(LinearLayout.VERTICAL);
		Button tone = new Button(this);
		tone.setText("Tone");
		tone.setOnClickListener(v -> new Thread(ByHandActivity::tone).start());
		layout.addView(tone);
		setContentView(layout);
	}

	private static void tone() {
		short[] samples = new short[RATE];
		for (int i = 0; i < samples.length; i++)
			samples[i] = (short)(8000 * Math.sin(2 * Math.PI * 440 * i / RATE));
		AudioTrack track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
		                                  AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT),
		                                  AudioTrack.MODE_STREAM);
		track.play();
		MainActivity.log("by-hand tone wrote " + track.write(samples, 0, samples.length));
		track.stop();
		track.release();
	}
}

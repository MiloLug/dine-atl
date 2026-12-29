// SPDX-License-Identifier: MIT
package dev.dine.media;

import android.app.Activity;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Looper;

/* For the media:focus rows: a GAIN of listener a, a MAY_DUCK of b in the same app (a hears
 * LOSS_TRANSIENT_CAN_DUCK), b's abandon (a hears GAIN), then the end of the app, which drops a's
 * entry. Lines start "media: focus ". */
public class FocusActivity extends Activity {
	private AudioManager audio;
	private AudioFocusRequest duck;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		audio = (AudioManager)getSystemService(AUDIO_SERVICE);
		MainActivity.log("focus request a " + audio.requestAudioFocus(this::heard, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN));
		duck = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
		           .setOnAudioFocusChangeListener(change -> MainActivity.log("focus b heard " + change))
		           .build();
		MainActivity.log("focus request b " + audio.requestAudioFocus(duck));
	}

	private void heard(int change) {
		MainActivity.log("focus a heard " + change + " on-main " + (Looper.myLooper() == Looper.getMainLooper()));
		if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
			MainActivity.log("focus abandon b " + audio.abandonAudioFocusRequest(duck));
		} else {
			MainActivity.log("focus done");
			finish();
		}
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.media;

import android.app.Activity;
import android.os.Bundle;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.util.Locale;

/* For the media:speech* rows, all at volume 0: utterances in order, a blank one among them, a
 * silence, then one stopped from its onStart with a minute of silence behind it; each event is logged, then "media: speech over", and
 * the activity finishes. */
public class SpeechActivity extends Activity {
	private TextToSpeech speech;
	private Bundle quiet;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		quiet = new Bundle();
		quiet.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 0);
		speech = new TextToSpeech(this, this::inited);
	}

	private static void log(String line) {
		MainActivity.log("speech " + line + (Looper.myLooper() == Looper.getMainLooper() ? "" : " off main"));
	}

	private void inited(int status) {
		log("init " + status);
		if (status != TextToSpeech.SUCCESS) {
			finish();
			return;
		}
		log("language " + speech.setLanguage(Locale.US) + " voice " + (speech.getVoice() != null) + " voices " + !speech.getVoices().isEmpty());
		speech.setOnUtteranceProgressListener(new UtteranceProgressListener() {
			@Override
			public void onStart(String id) {
				log("start " + id);
				if (id.equals("cut"))
					log("stop call " + speech.stop());
			}
			@Override
			public void onDone(String id) {
				log("done " + id);
				if (id.equals("last"))
					over();
			}
			@Override
			public void onError(String id) {
				log("error " + id);
				over();
			}
			@Override
			public void onStop(String id, boolean interrupted) {
				log("stopped " + id + " " + interrupted);
				if (id.equals("minute"))
					speech.speak("After the stop.", TextToSpeech.QUEUE_ADD, quiet, "last");
			}
		});
		speech.speak("One.", TextToSpeech.QUEUE_ADD, quiet, "one");
		speech.speak(" ", TextToSpeech.QUEUE_ADD, quiet, "blank");
		speech.speak("...", TextToSpeech.QUEUE_ADD, quiet, "dots");
		speech.playSilentUtterance(100, TextToSpeech.QUEUE_ADD, "silence");
		speech.speak("This sentence is long enough to be cut off before its end comes.", TextToSpeech.QUEUE_ADD, quiet, "cut");
		speech.playSilentUtterance(60000, TextToSpeech.QUEUE_ADD, "minute");
	}

	private void over() {
		log("over");
		finish();
	}

	@Override
	protected void onDestroy() {
		speech.shutdown();
		super.onDestroy();
	}
}

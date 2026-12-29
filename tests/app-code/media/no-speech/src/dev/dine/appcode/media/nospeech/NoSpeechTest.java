// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.nospeech;

import android.speech.tts.TextToSpeech;

import java.util.Locale;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/* headless has no speech, and the harness points gtk's libspeechd at a dead address. */
public class NoSpeechTest extends android.test.InstrumentationTestCase {
	public void testAHostWithoutSpeechAnswersError() throws Exception {
		LinkedBlockingQueue<Integer> inits = new LinkedBlockingQueue<>();
		TextToSpeech speech = new TextToSpeech(getInstrumentation().getTargetContext(), inits::add);
		assertEquals(Integer.valueOf(TextToSpeech.ERROR), inits.poll(5, TimeUnit.SECONDS));
		assertEquals(TextToSpeech.ERROR, speech.speak("text", TextToSpeech.QUEUE_ADD, null, "1"));
		assertEquals(TextToSpeech.ERROR, speech.speak("text", TextToSpeech.QUEUE_FLUSH, null));
		assertEquals(TextToSpeech.ERROR, speech.playSilentUtterance(1, TextToSpeech.QUEUE_ADD, "2"));
		assertEquals(TextToSpeech.ERROR, speech.stop());
		assertFalse(speech.isSpeaking());
		assertEquals(TextToSpeech.LANG_NOT_SUPPORTED, speech.setLanguage(Locale.US));
		assertNull(speech.getVoices());
		assertNull(speech.getVoice());
		assertNull(speech.getDefaultVoice());
		assertNull(speech.getDefaultEngine());
		assertTrue(speech.getEngines().isEmpty());
		speech.shutdown();
		speech.shutdown();
		assertEquals(TextToSpeech.ERROR, speech.stop());
	}
}

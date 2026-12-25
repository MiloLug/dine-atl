// SPDX-License-Identifier: MIT
package dev.dine.framework.media;

import android.atl.ATLTestHooks;
import android.content.Context;
import android.os.Bundle;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

// The host's own speech never answers here: headless has none, and the harness points gtk's libspeechd
// at a dead address. The rest runs on the stepped test sink's, with the voices en-US, en-GB and de-DE.
public class TextToSpeechTest extends android.test.InstrumentationTestCase {
	private final List<TextToSpeech> opened = new ArrayList<>();
	private final LinkedBlockingQueue<Integer> inits = new LinkedBlockingQueue<>();
	private final LinkedBlockingQueue<String> events = new LinkedBlockingQueue<>();
	private Context context;
	private Locale locale;
	private boolean sink;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		locale = Locale.getDefault();
	}

	@Override
	protected void tearDown() throws Exception {
		for (TextToSpeech speech : opened)
			speech.shutdown();
		if (sink)
			ATLTestHooks.releaseMediaSink();
		Locale.setDefault(locale);
		super.tearDown();
	}

	private static String where() {
		return Looper.myLooper() == Looper.getMainLooper() ? "" : " off main";
	}

	private TextToSpeech open() throws Exception {
		TextToSpeech speech = new TextToSpeech(context, inits::add);
		opened.add(speech);
		speech.setOnUtteranceProgressListener(new UtteranceProgressListener() {
			@Override
			public void onStart(String id) {
				events.add("start " + id + where());
			}
			@Override
			public void onDone(String id) {
				events.add("done " + id + where());
			}
			@Override
			public void onError(String id) {
				events.add("error " + id + where());
			}
			@Override
			public void onError(String id, int code) {
				events.add("error " + id + " " + code + where());
			}
			@Override
			public void onStop(String id, boolean interrupted) {
				events.add("stop " + id + " " + interrupted + where());
			}
		});
		return speech;
	}

	private TextToSpeech ready() throws Exception {
		if (!sink) {
			ATLTestHooks.takeMediaSink();
			sink = true;
		}
		TextToSpeech speech = open();
		assertEquals(Integer.valueOf(TextToSpeech.SUCCESS), inits.poll(10, TimeUnit.SECONDS));
		return speech;
	}

	private void heard(String... wanted) throws Exception {
		for (String event : wanted)
			assertEquals(event, events.poll(10, TimeUnit.SECONDS));
	}

	public void testAHostWithoutSpeechAnswersError() throws Exception {
		TextToSpeech speech = open();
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
		assertTrue(events.isEmpty());
	}

	public void testUtterancesInOrder() throws Exception {
		TextToSpeech speech = ready();
		assertEquals(TextToSpeech.SUCCESS, speech.speak("one", TextToSpeech.QUEUE_ADD, null, "1"));
		assertEquals(TextToSpeech.SUCCESS, speech.speak("two", TextToSpeech.QUEUE_ADD, null, "2"));
		heard("start 1");
		assertTrue(speech.isSpeaking());
		assertTrue(ATLTestHooks.endSpeech(true));
		heard("done 1", "start 2");
		ATLTestHooks.endSpeech(false);
		heard("error 2 " + TextToSpeech.ERROR_SYNTHESIS);
		assertFalse(speech.isSpeaking());
		speech.playSilentUtterance(10, TextToSpeech.QUEUE_ADD, "3");
		heard("start 3", "done 3");
	}

	public void testAFlushDropsOnlyItsOwn() throws Exception {
		TextToSpeech speech = ready(), other = ready();
		speech.speak("a", TextToSpeech.QUEUE_ADD, null, "a");
		other.speak("b", TextToSpeech.QUEUE_ADD, null, "b");
		speech.speak("c", TextToSpeech.QUEUE_ADD, null, "c");
		heard("start a");
		speech.speak("d", TextToSpeech.QUEUE_FLUSH, null, "d");
		heard("stop a true", "stop c false", "start b");
		ATLTestHooks.endSpeech(true);
		heard("done b", "start d");
		assertEquals(TextToSpeech.SUCCESS, speech.stop());
		heard("stop d true");
	}

	public void testParameters() throws Exception {
		TextToSpeech speech = ready();
		assertEquals(TextToSpeech.SUCCESS, speech.setSpeechRate(1.5f));
		assertEquals(TextToSpeech.SUCCESS, speech.setPitch(0.5f));
		assertEquals(TextToSpeech.ERROR, speech.setSpeechRate(0));
		assertEquals(TextToSpeech.ERROR, speech.setPitch(-1));
		assertEquals(TextToSpeech.LANG_COUNTRY_AVAILABLE, speech.setLanguage(Locale.GERMANY));
		Bundle params = new Bundle();
		params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 0.25f);
		speech.speak("Gr\u00fc\u00dfe \ud83d\ude00 \ud83d", TextToSpeech.QUEUE_ADD, params, "1");
		heard("start 1");
		assertEquals("test-de-DE 150 50 0.25 Gr\u00fc\u00dfe \ud83d\ude00 \ufffd", ATLTestHooks.lastSpeech());
		ATLTestHooks.endSpeech(true);
		HashMap<String, String> map = new HashMap<>();
		map.put(TextToSpeech.Engine.KEY_PARAM_VOLUME, "0.5");
		map.put(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "2");
		speech.speak("old", TextToSpeech.QUEUE_ADD, map);
		heard("done 1", "start 2");
		assertEquals("test-de-DE 150 50 0.50 old", ATLTestHooks.lastSpeech());
		ATLTestHooks.endSpeech(true);
		params.putString("voiceName", null);
		speech.speak("no voice", TextToSpeech.QUEUE_ADD, params, "3");
		heard("done 2", "start 3");
		assertEquals("test-de-DE 150 50 0.25 no voice", ATLTestHooks.lastSpeech());
	}

	public void testTextLimits() throws Exception {
		TextToSpeech speech = ready();
		char[] text = new char[TextToSpeech.getMaxSpeechInputLength() + 1];
		java.util.Arrays.fill(text, 'a');
		assertEquals(TextToSpeech.ERROR, speech.speak(new String(text), TextToSpeech.QUEUE_ADD, null, "long"));
		heard("error long " + TextToSpeech.ERROR_INVALID_REQUEST);
		assertEquals(TextToSpeech.ERROR, speech.speak((CharSequence)null, TextToSpeech.QUEUE_ADD, null, "null"));
		assertEquals(TextToSpeech.SUCCESS, speech.speak("", TextToSpeech.QUEUE_ADD, null, "empty"));
		heard("start empty", "done empty");
	}

	public void testLanguagesAndVoices() throws Exception {
		Locale.setDefault(Locale.UK);
		TextToSpeech speech = ready();
		assertEquals("test-en-GB", speech.getDefaultVoice().getName());
		assertEquals("test-en-GB", speech.getVoice().getName());
		assertEquals("eng-GBR", speech.getLanguage().getLanguage() + "-" + speech.getLanguage().getCountry());
		assertEquals(TextToSpeech.LANG_COUNTRY_AVAILABLE, speech.isLanguageAvailable(Locale.US));
		assertEquals(TextToSpeech.LANG_AVAILABLE, speech.isLanguageAvailable(Locale.ENGLISH));
		assertEquals(TextToSpeech.LANG_AVAILABLE, speech.isLanguageAvailable(Locale.CANADA));
		assertEquals(TextToSpeech.LANG_NOT_SUPPORTED, speech.isLanguageAvailable(Locale.JAPAN));
		assertEquals(TextToSpeech.LANG_NOT_SUPPORTED, speech.setLanguage(Locale.JAPAN));
		assertEquals("test-en-GB", speech.getVoice().getName());
		assertEquals(TextToSpeech.LANG_COUNTRY_AVAILABLE, speech.setLanguage(Locale.US));
		assertEquals("test-en-US", speech.getVoice().getName());
		assertEquals(TextToSpeech.LANG_AVAILABLE, speech.setLanguage(Locale.ENGLISH));
		assertEquals("the device's country for a language alone", "test-en-GB", speech.getVoice().getName());
		assertEquals(3, speech.getVoices().size());
		assertTrue(speech.getAvailableLanguages().contains(Locale.GERMANY));
		for (Voice voice : speech.getVoices()) {
			assertEquals(Voice.QUALITY_NORMAL, voice.getQuality());
			assertFalse(voice.isNetworkConnectionRequired());
			assertEquals(TextToSpeech.SUCCESS, speech.setVoice(voice));
			assertEquals(voice, speech.getVoice());
		}
		assertEquals(1, speech.getEngines().size());
		assertEquals(speech.getDefaultEngine(), speech.getEngines().get(0).name);
	}

	public void testAShutdownSilencesItsListeners() throws Exception {
		TextToSpeech speech = ready();
		speech.speak("a", TextToSpeech.QUEUE_ADD, null, "a");
		heard("start a");
		speech.shutdown();
		assertEquals(TextToSpeech.ERROR, speech.speak("b", TextToSpeech.QUEUE_ADD, null, "b"));
		TextToSpeech early = open();
		early.shutdown();
		ready(); // its answer comes after any of early's
		assertTrue(events.isEmpty());
		assertTrue(inits.isEmpty());
	}

	public void testAListenerOfTheOldKind() throws Exception {
		TextToSpeech speech = ready();
		speech.setOnUtteranceCompletedListener(id -> events.add("completed " + id + where()));
		speech.speak("a", TextToSpeech.QUEUE_ADD, null, "a");
		speech.playSilentUtterance(0, TextToSpeech.QUEUE_ADD, "b");
		long until = System.nanoTime() + 10_000_000_000L;
		while (!ATLTestHooks.endSpeech(true) && System.nanoTime() < until)
			Thread.sleep(1);
		heard("completed a", "completed b");
	}
}

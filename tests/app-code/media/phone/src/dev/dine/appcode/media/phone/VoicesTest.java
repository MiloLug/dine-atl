// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.phone;

import android.atl.ATLTestHooks;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/* The phone's own voices, at volume 0. */
public class VoicesTest extends android.test.InstrumentationTestCase {
	private static final int WAIT_S = 20;
	private final LinkedBlockingQueue<String> events = new LinkedBlockingQueue<>();
	private TextToSpeech speech;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ATLTestHooks.takeMachine();
	}

	@Override
	protected void tearDown() throws Exception {
		if (speech != null)
			speech.shutdown();
		ATLTestHooks.releaseMachine();
		super.tearDown();
	}

	private void event(String what) {
		events.add(what);
	}

	/* A blank one among them and a silence; one is stopped from its onStart, with a minute of silence behind it. */
	public void testUtterancesInOrder() throws Exception {
		speech = new TextToSpeech(getInstrumentation().getTargetContext(), status -> event("init " + status));
		assertEquals("init 0", events.poll(WAIT_S, TimeUnit.SECONDS));
		assertEquals(TextToSpeech.LANG_COUNTRY_AVAILABLE, speech.setLanguage(Locale.US));
		assertNotNull(speech.getVoice());
		assertFalse(speech.getVoices().isEmpty());
		Bundle quiet = new Bundle();
		quiet.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 0);
		speech.setOnUtteranceProgressListener(new UtteranceProgressListener() {
			@Override
			public void onStart(String id) {
				event("start " + id);
				if (id.equals("cut"))
					event("stop call " + speech.stop());
			}

			@Override
			public void onDone(String id) {
				event("done " + id);
			}

			@Override
			public void onError(String id) {
				event("error " + id);
			}

			@Override
			public void onStop(String id, boolean interrupted) {
				event("stopped " + id + " " + interrupted);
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
		List<String> wanted = new ArrayList<>(), got = new ArrayList<>();
		for (String id : new String[] {"one", "blank", "dots", "silence"})
			wanted.addAll(Arrays.asList("start " + id, "done " + id));
		wanted.addAll(Arrays.asList("start cut", "stop call 0", "stopped cut true", "stopped minute false", "start last", "done last"));
		for (String event = ""; event != null && !event.equals("done last");) {
			event = events.poll(WAIT_S, TimeUnit.SECONDS);
			if (event != null)
				got.add(event);
		}
		assertEquals(wanted, got);
	}
}

package dev.dine.framework.media;

import android.atl.ATLTestHooks;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.SoundPool;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

// AOSP 10's focus stack, one for the VM. The host's interruptions come from the test hook, as the
// media slot's upcall: a host entry holding GAIN_TRANSIENT, or MAY_DUCK, which stands for another
// app's request (the framework ducks only another app's losers).
public class FocusTest extends android.test.InstrumentationTestCase {
	private static final int MIX = 0, TAKE = 1, DUCK = 2; // media.h's enum media_session_policy
	private AudioManager audio;
	private HandlerThread thread;
	private Handler handler;
	private final List<Listener> listeners = new ArrayList<>();
	private final List<AudioTrack> tracks = new ArrayList<>();
	private SoundPool pool;

	private final class Listener implements AudioManager.OnAudioFocusChangeListener {
		final LinkedBlockingQueue<Integer> heard = new LinkedBlockingQueue<>();
		Thread on;

		Listener() {
			listeners.add(this);
		}

		@Override
		public void onAudioFocusChange(int change) {
			on = Thread.currentThread();
			heard.add(change);
		}

		void hears(int change) throws InterruptedException {
			Integer next = heard.poll(5, TimeUnit.SECONDS);
			assertNotNull("heard nothing, wanted " + change, next);
			assertEquals(change, (int)next);
		}

		// what was dispatched before now has run on the handler
		void hearsNothing() throws InterruptedException {
			sync(handler);
			assertNull(heard.poll());
		}
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ATLTestHooks.takeMediaSink();
		audio = (AudioManager)getInstrumentation().getTargetContext().getSystemService(Context.AUDIO_SERVICE);
		thread = new HandlerThread("focus");
		thread.start();
		handler = new Handler(thread.getLooper());
	}

	@Override
	protected void tearDown() throws Exception {
		try {
			for (Listener listener : listeners)
				audio.abandonAudioFocus(listener);
			ATLTestHooks.mediaHostEvent(false, false, 0);
			for (AudioTrack track : tracks)
				track.release();
			if (pool != null)
				pool.release();
			thread.quitSafely();
		} finally {
			ATLTestHooks.releaseMediaSink();
		}
		super.tearDown();
	}

	private static void sync(Handler on) throws InterruptedException {
		CountDownLatch ran = new CountDownLatch(1);
		on.post(ran::countDown);
		assertTrue(ran.await(5, TimeUnit.SECONDS));
	}

	private AudioFocusRequest.Builder builder(int gain, Listener listener) {
		return new AudioFocusRequest.Builder(gain).setOnAudioFocusChangeListener(listener, handler);
	}

	private int request(int gain, Listener listener) {
		return audio.requestAudioFocus(builder(gain, listener).build());
	}

	// the host's events reach ATLAudioFocus on the app's main thread
	private static void waitFor(String what, java.util.function.BooleanSupplier done) throws InterruptedException {
		for (int i = 0; i < 500 && !done.getAsBoolean(); i++)
			Thread.sleep(10);
		assertTrue(what, done.getAsBoolean());
	}

	public void testGainTakesFromAnother() throws Exception {
		Listener a = new Listener(), b = new Listener();
		assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, request(AudioManager.AUDIOFOCUS_GAIN, a));
		assertEquals(TAKE, ATLTestHooks.mediaSession());
		assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, request(AudioManager.AUDIOFOCUS_GAIN, b));
		a.hears(AudioManager.AUDIOFOCUS_LOSS);
		assertSame("on the request's handler", thread, a.on);
		assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, audio.abandonAudioFocus(b));
		a.hearsNothing();
		b.hearsNothing();
		assertEquals(MIX, ATLTestHooks.mediaSession());
	}

	public void testTransientLoss() throws Exception {
		Listener a = new Listener(), b = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, a);
		request(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, b);
		a.hears(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
		audio.abandonAudioFocus(b);
		a.hears(AudioManager.AUDIOFOCUS_GAIN);
		assertEquals(TAKE, ATLTestHooks.mediaSession());
	}

	public void testDuckWithinTheApp() throws Exception {
		Listener a = new Listener(), b = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, a);
		request(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK, b);
		a.hears(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK);
		assertEquals("an app ducks its own sound", 1f, ATLTestHooks.mediaDuck());
		assertEquals(DUCK, ATLTestHooks.mediaSession());
		audio.abandonAudioFocus(b);
		a.hears(AudioManager.AUDIOFOCUS_GAIN);
		assertEquals(TAKE, ATLTestHooks.mediaSession());
	}

	public void testFrameworkDucks() throws Exception {
		Listener a = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, a);
		ATLTestHooks.mediaHostEvent(true, false, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
		waitFor("ducked", () -> ATLTestHooks.mediaDuck() == 0.2f);
		a.hearsNothing();
		assertEquals("the host's entry changes no session", TAKE, ATLTestHooks.mediaSession());
		ATLTestHooks.mediaHostEvent(false, true, 0);
		waitFor("unducked", () -> ATLTestHooks.mediaDuck() == 1f);
		a.hearsNothing();
	}

	// AOSP's refusals: the listener ducks itself
	private void hearsDuckableLoss(Listener a) throws Exception {
		ATLTestHooks.mediaHostEvent(true, false, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
		a.hears(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK);
		assertEquals(1f, ATLTestHooks.mediaDuck());
		ATLTestHooks.mediaHostEvent(false, true, 0);
		a.hears(AudioManager.AUDIOFOCUS_GAIN);
	}

	public void testNoDuckWhenPausing() throws Exception {
		Listener a = new Listener();
		audio.requestAudioFocus(builder(AudioManager.AUDIOFOCUS_GAIN, a).setWillPauseWhenDucked(true).build());
		hearsDuckableLoss(a);
	}

	public void testNoDuckWhileSpeaking() throws Exception {
		Listener a = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, a);
		AudioTrack track = new AudioTrack.Builder()
		                       .setAudioAttributes(new AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
		                       .setAudioFormat(new AudioFormat.Builder()
		                                           .setSampleRate(48000)
		                                           .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
		                                           .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
		                                           .build())
		                       .setBufferSizeInBytes(4096)
		                       .build();
		tracks.add(track);
		track.play();
		hearsDuckableLoss(a);
	}

	public void testNoDuckWithSoundPool() throws Exception {
		Listener a = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, a);
		pool = new SoundPool.Builder().build();
		pool.play(1, 1, 1, 1, 0, 1); // no such sample: a play starts the pool all the same
		hearsDuckableLoss(a);
	}

	public void testInterruption() throws Exception {
		Listener a = new Listener(), b = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, a);
		ATLTestHooks.mediaHostEvent(true, false, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
		ATLTestHooks.mediaHostEvent(true, false, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
		a.hears(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
		assertEquals(AudioManager.AUDIOFOCUS_REQUEST_FAILED, request(AudioManager.AUDIOFOCUS_GAIN, b));
		ATLTestHooks.mediaHostEvent(false, true, 0);
		a.hears(AudioManager.AUDIOFOCUS_GAIN);
		a.hearsNothing();
		ATLTestHooks.mediaHostEvent(true, false, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
		a.hears(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
		ATLTestHooks.mediaHostEvent(false, false, 0);
		a.hears(AudioManager.AUDIOFOCUS_LOSS);
		waitFor("no holder, no session", () -> ATLTestHooks.mediaSession() == MIX);
		assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, request(AudioManager.AUDIOFOCUS_GAIN, b));
		a.hearsNothing();
	}

	public void testDelayedDuringInterruption() throws Exception {
		Listener a = new Listener(), b = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK, a);
		ATLTestHooks.mediaHostEvent(true, false, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
		a.hears(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
		assertEquals(AudioManager.AUDIOFOCUS_REQUEST_DELAYED,
		             audio.requestAudioFocus(builder(AudioManager.AUDIOFOCUS_GAIN, b).setAcceptsDelayedFocusGain(true).build()));
		assertEquals("a delayed request's session goes to the backend at once", TAKE, ATLTestHooks.mediaSession());
		ATLTestHooks.mediaHostEvent(false, true, 0);
		b.hears(AudioManager.AUDIOFOCUS_GAIN);
		a.hearsNothing();
		audio.abandonAudioFocus(b);
		a.hears(AudioManager.AUDIOFOCUS_GAIN);
	}

	// the main thread, where the host's events come, waits meanwhile
	public void testRequestReadsTheInterruption() throws Exception {
		Listener a = new Listener();
		CountDownLatch waiting = new CountDownLatch(1), release = new CountDownLatch(1);
		new Handler(Looper.getMainLooper()).post(() -> {
			waiting.countDown();
			try {
				release.await();
			} catch (InterruptedException e) {
			}
		});
		try {
			assertTrue(waiting.await(5, TimeUnit.SECONDS));
			ATLTestHooks.mediaHostEvent(true, false, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
			assertEquals(AudioManager.AUDIOFOCUS_REQUEST_FAILED, request(AudioManager.AUDIOFOCUS_GAIN, a));
			ATLTestHooks.mediaHostEvent(false, false, 0);
			assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, request(AudioManager.AUDIOFOCUS_GAIN, a));
		} finally {
			release.countDown();
		}
	}

	public void testAbandonDropsWaitingCallbacks() throws Exception {
		Listener a = new Listener(), b = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, a);
		CountDownLatch release = new CountDownLatch(1);
		handler.post(() -> {
			try {
				release.await();
			} catch (InterruptedException e) {
			}
		});
		request(AudioManager.AUDIOFOCUS_GAIN, b);
		audio.abandonAudioFocus(a);
		release.countDown();
		a.hearsNothing();
	}

	public void testLegacyRequest() throws Exception {
		Listener a = new Listener(), b = new Listener();
		AudioManager[] made = new AudioManager[1];
		// made on a thread with no Looper, it dispatches on the main one: the instrumentation's
		// thread has a Looper that doesn't loop while a test runs
		Thread make = new Thread(() -> made[0] = (AudioManager)getInstrumentation().getTargetContext().getSystemService(Context.AUDIO_SERVICE));
		make.start();
		make.join();
		assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, made[0].requestAudioFocus(a, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN));
		assertEquals("an invalid hint", AudioManager.AUDIOFOCUS_REQUEST_FAILED, made[0].requestAudioFocus(b, AudioManager.STREAM_MUSIC, 0));
		request(AudioManager.AUDIOFOCUS_GAIN, b);
		a.hears(AudioManager.AUDIOFOCUS_LOSS);
		assertSame(Looper.getMainLooper().getThread(), a.on);
		assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, made[0].abandonAudioFocus(a));
	}

	public void testRequestAgain() throws Exception {
		Listener a = new Listener(), b = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, b);
		request(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, a);
		b.hears(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
		assertEquals("the same request again changes nothing", AudioManager.AUDIOFOCUS_REQUEST_GRANTED, request(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, a));
		b.hearsNothing();
		request(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK, a);
		assertEquals(DUCK, ATLTestHooks.mediaSession());
		b.hearsNothing();
		audio.abandonAudioFocus(a);
		b.hears(AudioManager.AUDIOFOCUS_GAIN);
	}
}

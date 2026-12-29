// SPDX-License-Identifier: MIT
package dev.dine.framework.media;

import android.atl.ATLAudioFocus;
import android.atl.ATLLoadedApp;
import android.atl.ATLTestHooks;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.media.SoundPool;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Message;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

// AOSP's focus stack, one for the VM. The host's interruptions come from the test hook, as the
// media slot's upcall: a host entry holding GAIN_TRANSIENT, or MAY_DUCK, which stands for another
// app's request (the framework ducks only another app's losers).
public class FocusTest extends android.test.InstrumentationTestCase {
	private static final int MIX = 0, TAKE = 1, DUCK = 2; // media.h's enum media_session_policy
	private AudioManager audio;
	private HandlerThread thread;
	private Handler handler;
	private final List<Listener> listeners = new ArrayList<>();
	private final List<AudioTrack> tracks = new ArrayList<>();
	private final List<MediaPlayer> players = new ArrayList<>();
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
			ATLTestHooks.setMediaActivation(-1);
			for (Listener listener : listeners)
				audio.abandonAudioFocus(listener);
			ATLTestHooks.mediaHostEvent(false, false, 0);
			for (AudioTrack track : tracks)
				track.release();
			for (MediaPlayer player : players)
				player.release();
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

	// its Handler's overrides run on no other app's thread, where they could hold that one up
	public void testTheHandlersOverridesStayOut() throws Exception {
		AtomicInteger sent = new AtomicInteger();
		Handler own = new Handler(thread.getLooper()) {
			@Override
			public boolean sendMessageAtTime(Message message, long when) {
				sent.incrementAndGet();
				return super.sendMessageAtTime(message, when);
			}
		};
		Listener a = new Listener(), b = new Listener();
		audio.requestAudioFocus(new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setOnAudioFocusChangeListener(a, own).build());
		request(AudioManager.AUDIOFOCUS_GAIN, b);
		a.hears(AudioManager.AUDIOFOCUS_LOSS);
		assertSame("on its looper", thread, a.on);
		assertEquals(0, sent.get());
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

	// a package context's manager is this app's: an app ducks its own sound
	public void testAPackageContextRequestsForTheRunningApp() throws Exception {
		Context other = getInstrumentation().getTargetContext().createPackageContext("android", 0);
		Listener a = new Listener(), b = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, a);
		AudioManager theirs = (AudioManager)other.getSystemService(Context.AUDIO_SERVICE);
		theirs.requestAudioFocus(b, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
		a.hears(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK);
		theirs.abandonAudioFocus(b);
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

	private MediaPlayer player(int contentType) throws Exception {
		File file = File.createTempFile("focus", null, getInstrumentation().getTargetContext().getCacheDir());
		// an app's override must not run under focus's lock
		MediaPlayer player = new MediaPlayer() {
			@Override
			public boolean isPlaying() {
				throw new UnsupportedOperationException("the app's");
			}
		};
		players.add(player);
		try {
			Files.write(file.toPath(), new byte[48000 * 4]); // a second on the test sink
			player.setAudioAttributes(new AudioAttributes.Builder().setContentType(contentType).build());
			player.setDataSource(file.getPath());
			player.prepare();
		} finally {
			file.delete();
		}
		return player;
	}

	private static boolean gainIs(float left, float right) {
		float[] gain = ATLTestHooks.mediaPlayerGain();
		return Math.abs(gain[0] - left) < 0.001f && Math.abs(gain[1] - right) < 0.001f;
	}

	public void testFrameworkDucksAPlayer() throws Exception {
		Listener a = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, a);
		MediaPlayer player = player(AudioAttributes.CONTENT_TYPE_MUSIC);
		player.setVolume(0.5f, 1);
		player.start();
		assertTrue(gainIs(0.5f, 1));
		ATLTestHooks.mediaHostEvent(true, false, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
		waitFor("ducked", () -> gainIs(0.1f, 0.2f));
		assertEquals("it plays on", 1, ATLTestHooks.playingMediaPlayers());
		player.setVolume(1, 0.5f);
		assertTrue("a volume set meanwhile is ducked", gainIs(0.2f, 0.1f));
		player(AudioAttributes.CONTENT_TYPE_MUSIC);
		assertTrue("so is a player made meanwhile", gainIs(0.2f, 0.2f));
		players.remove(1).release();
		ATLTestHooks.mediaHostEvent(false, true, 0);
		waitFor("unducked", () -> gainIs(1, 0.5f));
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

	public void testNoDuckWhileAPlayerSpeaks() throws Exception {
		Listener a = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, a);
		MediaPlayer player = player(AudioAttributes.CONTENT_TYPE_SPEECH);
		player.start();
		hearsDuckableLoss(a);
		assertTrue(gainIs(1, 1));
		player.pause();
		ATLTestHooks.mediaHostEvent(true, false, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
		waitFor("a paused one is ducked", () -> gainIs(0.2f, 0.2f));
		a.hearsNothing();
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

	// iOS: the request's activation interrupts the host's app, as its play would
	public void testRequestTakesOver() throws Exception {
		Listener a = new Listener(), b = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK, a);
		ATLTestHooks.mediaHostEvent(true, false, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
		a.hears(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
		ATLTestHooks.setMediaActivation(1);
		assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, request(AudioManager.AUDIOFOCUS_GAIN, b));
		a.hears(AudioManager.AUDIOFOCUS_LOSS);
		assertEquals(TAKE, ATLTestHooks.mediaSession());
		ATLTestHooks.mediaHostEvent(true, false, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
		b.hears(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
	}

	public void testHolderTakesOver() throws Exception {
		Listener a = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, a);
		ATLTestHooks.mediaHostEvent(true, false, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
		waitFor("ducked", () -> ATLTestHooks.mediaDuck() == 0.2f);
		ATLTestHooks.setMediaActivation(1);
		assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, request(AudioManager.AUDIOFOCUS_GAIN, a));
		assertEquals("a fresh entry, unducked", 1f, ATLTestHooks.mediaDuck());
		a.hearsNothing();
		assertEquals(TAKE, ATLTestHooks.mediaSession());
	}

	public void testDelayedRequestTakesOver() throws Exception {
		Listener a = new Listener(), b = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, a);
		ATLTestHooks.mediaHostEvent(true, false, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
		a.hears(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
		ATLTestHooks.setMediaActivation(1);
		assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED,
		             audio.requestAudioFocus(builder(AudioManager.AUDIOFOCUS_GAIN, b).setAcceptsDelayedFocusGain(true).build()));
		a.hears(AudioManager.AUDIOFOCUS_LOSS);
	}

	// the entry waiting under the host loses to the request like the rest
	public void testTakeOverPassesTheWaiting() throws Exception {
		Listener a = new Listener(), b = new Listener(), c = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, a);
		ATLTestHooks.mediaHostEvent(true, false, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
		a.hears(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
		ATLTestHooks.setMediaActivation(0);
		assertEquals(AudioManager.AUDIOFOCUS_REQUEST_DELAYED,
		             audio.requestAudioFocus(builder(AudioManager.AUDIOFOCUS_GAIN, b).setAcceptsDelayedFocusGain(true).build()));
		ATLTestHooks.setMediaActivation(1);
		assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, request(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, c));
		b.hears(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
		a.hearsNothing();
		audio.abandonAudioFocus(c);
		b.hears(AudioManager.AUDIOFOCUS_GAIN);
	}

	// the interruption ended between the request's look and the media slot's: that end comes first
	public void testRequestFindsTheEnd() throws Exception {
		Listener a = new Listener(), b = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, a);
		ATLTestHooks.mediaHostEvent(true, false, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
		a.hears(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
		ATLTestHooks.setMediaActivation(2);
		assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, request(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, b));
		a.hears(AudioManager.AUDIOFOCUS_GAIN);
		a.hears(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
	}

	public void testHostKeepsIt() throws Exception {
		Listener a = new Listener(), b = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, a);
		ATLTestHooks.mediaHostEvent(true, false, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
		a.hears(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
		ATLTestHooks.setMediaActivation(0);
		assertEquals(AudioManager.AUDIOFOCUS_REQUEST_FAILED, request(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK, b));
		ATLTestHooks.mediaHostEvent(false, true, 0);
		a.hears(AudioManager.AUDIOFOCUS_GAIN);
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

	// a request takes an end without shouldResume before the main thread does: the requester's entry
	// goes silently, and its unchanged session is given again (iOS holds its engine until a set)
	public void testRequestTakesTheEnd() throws Exception {
		Listener a = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, a);
		ATLTestHooks.mediaHostEvent(true, false, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
		a.hears(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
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
			ATLTestHooks.mediaHostEvent(false, false, 0);
			int sets = ATLTestHooks.mediaSessionSets();
			assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, request(AudioManager.AUDIOFOCUS_GAIN, a));
			assertEquals(sets + 1, ATLTestHooks.mediaSessionSets());
			assertEquals(TAKE, ATLTestHooks.mediaSession());
		} finally {
			release.countDown();
		}
		a.hearsNothing();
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

	// a thread an ended app left behind asks: its entry would have no end to drop it
	public void testAnEndedAppGetsNoFocus() throws Exception {
		Listener a = new Listener(), late = new Listener();
		request(AudioManager.AUDIOFOCUS_GAIN, a);
		ATLLoadedApp gone = ATLLoadedApp.load(ATLLoadedApp.ofCurrentThreadOrThrow().pkg);
		java.lang.reflect.Method ended = ATLAudioFocus.class.getDeclaredMethod("appEnded", ATLLoadedApp.class);
		ended.setAccessible(true);
		ended.invoke(null, gone);
		try {
			assertEquals(AudioManager.AUDIOFOCUS_REQUEST_FAILED,
			             ATLAudioFocus.request(gone, builder(AudioManager.AUDIOFOCUS_GAIN, late).build(), handler, 29));
			a.hearsNothing();
		} finally {
			ATLAudioFocus.abandon(gone, late);
		}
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

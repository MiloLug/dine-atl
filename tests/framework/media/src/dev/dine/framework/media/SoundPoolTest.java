// SPDX-License-Identifier: MIT
package dev.dine.framework.media;

import android.atl.ATLTestHooks;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

// On the stepped test sink: a sound is its file's bytes as 4-byte frames, loaded at the next step;
// its voices play only stepped frames.
public class SoundPoolTest extends android.test.InstrumentationTestCase {
	private final List<SoundPool> pools = new ArrayList<>();
	private final List<File> files = new ArrayList<>();
	private HandlerThread thread;

	// a load's end: the listener's thread, the sample id and status
	private static final class Loaded {
		final Thread thread;
		final int sampleId, status;

		Loaded(int sampleId, int status) {
			this.thread = Thread.currentThread();
			this.sampleId = sampleId;
			this.status = status;
		}
	}
	private final LinkedBlockingQueue<Loaded> loaded = new LinkedBlockingQueue<>();

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ATLTestHooks.takeMediaSink();
	}

	@Override
	protected void tearDown() throws Exception {
		try {
			for (SoundPool pool : pools)
				pool.release();
			for (File file : files)
				file.delete();
			if (thread != null)
				thread.quitSafely();
		} finally {
			ATLTestHooks.releaseMediaSink();
		}
		super.tearDown();
	}

	private Context context() {
		return getInstrumentation().getContext();
	}

	private SoundPool pool(int maxStreams, int usage) {
		SoundPool pool = new SoundPool.Builder()
		                     .setMaxStreams(maxStreams)
		                     .setAudioAttributes(new AudioAttributes.Builder().setUsage(usage).build())
		                     .build();
		pools.add(pool);
		// set on a thread with no Looper, so it runs on the main one: the instrumentation's thread
		// has a Looper that doesn't loop while a test runs
		Thread listen = new Thread(() -> listen(pool));
		listen.start();
		try {
			listen.join();
		} catch (InterruptedException e) {
			throw new RuntimeException(e);
		}
		return pool;
	}

	private void listen(SoundPool pool) {
		pool.setOnLoadCompleteListener((p, sampleId, status) -> loaded.add(new Loaded(sampleId, status)));
	}

	private SoundPool pool(int maxStreams) {
		return pool(maxStreams, AudioAttributes.USAGE_GAME);
	}

	private File file(int bytes) throws IOException {
		File file = File.createTempFile("sound", null, context().getCacheDir());
		files.add(file);
		try (FileOutputStream out = new FileOutputStream(file)) {
			out.write(new byte[bytes]);
		}
		return file;
	}

	// a loaded sample of frames sink frames
	private int sample(SoundPool pool, int frames) throws Exception {
		int id = pool.load(file(frames * 4).getPath(), 1);
		ATLTestHooks.stepMediaClock(0);
		Loaded load = loaded.poll(5, TimeUnit.SECONDS);
		assertNotNull("the load's end", load);
		assertEquals(id, load.sampleId);
		assertEquals(0, load.status);
		return id;
	}

	private static int playing() {
		return ATLTestHooks.playingMediaVoices();
	}

	public void testBuilder() {
		SoundPool pool = new SoundPool.Builder()
		                     .setMaxStreams(2)
		                     .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
		                     .build();
		assertNotNull(pool);
		pool.release();
		try {
			new SoundPool.Builder().setMaxStreams(0);
			fail("setMaxStreams(0)");
		} catch (IllegalArgumentException e) {
		}
		try {
			new SoundPool.Builder().setAudioAttributes(null);
			fail("setAudioAttributes(null)");
		} catch (IllegalArgumentException e) {
		}
	}

	public void testLoads() throws Exception {
		SoundPool pool = pool(2);
		int first = pool.load(file(400).getPath(), 1);
		int second = pool.load(file(400).getPath(), 1);
		assertEquals("sample ids count from 1", 1, first);
		assertEquals(2, second);
		assertEquals("a sample still loading doesn't play", 0, pool.play(first, 1, 1, 0, 0, 1));
		assertEquals("an unreadable path loads nothing", 0, pool.load("/nonexistent/sound.wav", 1));
		ATLTestHooks.stepMediaClock(0);
		Loaded a = loaded.poll(5, TimeUnit.SECONDS);
		Loaded b = loaded.poll(5, TimeUnit.SECONDS);
		assertNotNull("both loads end", b);
		assertEquals(0, a.status);
		assertEquals(0, b.status);
		assertEquals("without a Looper here, on the main one", Looper.getMainLooper().getThread(), a.thread);
		int empty = pool.load(file(0).getPath(), 1);
		Loaded failed = loaded.poll(5, TimeUnit.SECONDS);
		assertNotNull(failed);
		assertEquals(empty, failed.sampleId);
		assertTrue("an undecodable file loads with an error status", failed.status != 0);
		assertEquals("nor plays", 0, pool.play(empty, 1, 1, 0, 0, 1));
		assertTrue("a loaded sample plays", pool.play(first, 1, 1, 0, 0, 1) != 0);
	}

	public void testPlaysBeforeTheMainThreadHearsOfTheLoad() throws Exception {
		SoundPool pool = pool(2);
		int kept = pool.load(file(400).getPath(), 1), unloaded = pool.load(file(400).getPath(), 1);
		CountDownLatch blocked = new CountDownLatch(1), busy = new CountDownLatch(1);
		new Handler(Looper.getMainLooper()).post(() -> {
			blocked.countDown();
			try {
				busy.await(10, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
			}
		});
		assertTrue(blocked.await(5, TimeUnit.SECONDS));
		try {
			ATLTestHooks.stepMediaClock(0);
			assertTrue("decoded is ready", pool.play(kept, 1, 1, 0, 0, 1) != 0);
			assertEquals(1, playing());
			assertTrue(pool.unload(unloaded));
			assertNull(loaded.poll());
		} finally {
			busy.countDown();
		}
		int[] ids = {unloaded, kept}; // the unload told its own at once
		for (int id : ids) {
			Loaded load = loaded.poll(5, TimeUnit.SECONDS);
			assertNotNull(load);
			assertEquals(id, load.sampleId);
			assertEquals("its decode had ended", 0, load.status);
		}
		assertNull("each is told once", loaded.poll(200, TimeUnit.MILLISECONDS));
	}


	public void testListenerLooper() throws Exception {
		thread = new HandlerThread("listener");
		thread.start();
		LinkedBlockingQueue<SoundPool> made = new LinkedBlockingQueue<>();
		new Handler(thread.getLooper()).post(() -> {
			SoundPool made_here = new SoundPool.Builder().build();
			pools.add(made_here);
			listen(made_here);
			made.add(made_here);
		});
		SoundPool pool = made.poll(5, TimeUnit.SECONDS);
		pool.load(file(40).getPath(), 1);
		ATLTestHooks.stepMediaClock(0);
		Loaded load = loaded.poll(5, TimeUnit.SECONDS);
		assertNotNull(load);
		assertEquals("on the Looper of the thread that set the listener", thread, load.thread);
	}

	public void testSectionOfAFile() throws Exception {
		SoundPool pool = pool(1);
		File file = file(2000);
		int id;
		try (FileInputStream in = new FileInputStream(file)) {
			id = pool.load(in.getFD(), 600, 400, 1);
		}
		ATLTestHooks.stepMediaClock(0);
		assertEquals(0, loaded.poll(5, TimeUnit.SECONDS).status);
		pool.play(id, 1, 1, 0, 0, 1);
		ATLTestHooks.stepMediaClock(99);
		assertEquals("400 bytes: 100 frames, played 99", 1, playing());
		ATLTestHooks.stepMediaClock(1);
		assertEquals(0, playing());
	}

	public void testStreamIdsAndEnd() throws Exception {
		SoundPool pool = pool(2);
		int sample = sample(pool, 100);
		int first = pool.play(sample, 1, 1, 0, 0, 1);
		int second = pool.play(sample, 0.5f, 0.5f, 0, 0, 1);
		assertTrue(first > 0);
		assertEquals("stream ids count up", first + 1, second);
		assertEquals(2, playing());
		ATLTestHooks.stepMediaClock(100);
		assertEquals("both played their 100 frames", 0, playing());
		int third = pool.play(sample, 1, 1, 0, 0, 1);
		assertEquals("an ended voice's channel takes the next", second + 1, third);
		assertEquals(1, playing());
	}

	public void testPriorityStealing() throws Exception {
		SoundPool pool = pool(2);
		int sample = sample(pool, 100);
		int high = pool.play(sample, 1, 1, 5, -1, 1);
		int low = pool.play(sample, 1, 1, 1, -1, 1);
		assertEquals("a lower priority than every channel's steals none", 0, pool.play(sample, 1, 1, 0, -1, 1));
		assertEquals(2, playing());
		int middle = pool.play(sample, 1, 1, 2, -1, 1);
		assertTrue(middle > 0);
		assertEquals("it stole a channel", 2, playing());
		pool.stop(low);
		assertEquals("from the lowest priority", 2, playing());
		pool.stop(middle);
		pool.stop(high);
		assertEquals(0, playing());
	}

	public void testLoops() throws Exception {
		SoundPool pool = pool(1);
		int sample = sample(pool, 100);
		int stream = pool.play(sample, 1, 1, 0, 1, 1);
		ATLTestHooks.stepMediaClock(150);
		assertEquals("once again", 1, playing());
		ATLTestHooks.stepMediaClock(60);
		assertEquals(0, playing());
		stream = pool.play(sample, 1, 1, 0, 0, 1);
		ATLTestHooks.stepMediaClock(50);
		pool.setLoop(stream, -1);
		ATLTestHooks.stepMediaClock(1000);
		assertEquals("a loop set while it plays", 1, playing());
		pool.setLoop(stream, 0);
		ATLTestHooks.stepMediaClock(50);
		assertEquals("and ended", 0, playing());
	}

	public void testRate() throws Exception {
		SoundPool pool = pool(1);
		int sample = sample(pool, 100);
		int stream = pool.play(sample, 1, 1, 0, 0, 2);
		ATLTestHooks.stepMediaClock(49);
		assertEquals(1, playing());
		ATLTestHooks.stepMediaClock(1);
		assertEquals("twice as fast", 0, playing());
		stream = pool.play(sample, 1, 1, 0, 0, 8);
		ATLTestHooks.stepMediaClock(49);
		assertEquals("clamped to 2", 1, playing());
		pool.setRate(stream, 0.1f);
		ATLTestHooks.stepMediaClock(3);
		assertEquals("then to 0.5: its last 2 frames take 4 steps", 1, playing());
		ATLTestHooks.stepMediaClock(1);
		assertEquals(0, playing());
	}

	public void testPauseAndAutoPause() throws Exception {
		SoundPool pool = pool(2);
		int sample = sample(pool, 100);
		int one = pool.play(sample, 1, 1, 0, -1, 1);
		int two = pool.play(sample, 1, 1, 0, -1, 1);
		pool.pause(one);
		assertEquals(1, playing());
		pool.autoPause();
		assertEquals(0, playing());
		pool.autoResume();
		assertEquals("autoResume resumes only what autoPause paused", 1, playing());
		pool.resume(one);
		assertEquals(2, playing());
		pool.setVolume(two, 0.5f, 0.25f);
		pool.setPriority(two, 3);
		pool.stop(one);
		pool.stop(two);
		assertEquals(0, playing());
		pool.resume(one);
		assertEquals("a stopped stream resumes no more", 0, playing());
	}

	public void testUnloadAndRelease() throws Exception {
		SoundPool pool = pool(2);
		int sample = sample(pool, 100);
		pool.play(sample, 1, 1, 0, -1, 1);
		assertTrue(pool.unload(sample));
		assertFalse("once", pool.unload(sample));
		assertEquals("its voice plays on", 1, playing());
		assertEquals("an unloaded sample plays no more", 0, pool.play(sample, 1, 1, 0, 0, 1));
		int other = sample(pool, 100);
		pool.play(other, 1, 1, 0, -1, 1);
		assertEquals(2, playing());
		pool.release();
		assertEquals("a release stops every voice", 0, playing());
		assertEquals(0, pool.play(other, 1, 1, 0, 0, 1));
		assertEquals(0, pool.load(file(40).getPath(), 1));
		assertFalse(pool.unload(other));
	}

	public void testUnloadWhileLoading() throws Exception {
		SoundPool pool = pool(1);
		int sample = pool.load(file(400).getPath(), 1);
		assertTrue(pool.unload(sample));
		Loaded load = loaded.poll(5, TimeUnit.SECONDS);
		assertNotNull("AOSP reports it", load);
		assertEquals(sample, load.sampleId);
		assertEquals(-1, load.status);
		ATLTestHooks.stepMediaClock(0);
		assertNull("and its decode's end no more", loaded.poll(200, TimeUnit.MILLISECONDS));
	}

	public void testMusicActive() throws Exception {
		AudioManager audio = (AudioManager)context().getSystemService(Context.AUDIO_SERVICE);
		SoundPool game = pool(1, AudioAttributes.USAGE_GAME);
		SoundPool media = pool(1, AudioAttributes.USAGE_MEDIA);
		int stream = media.play(sample(media, 100), 1, 1, 0, -1, 1);
		assertTrue("a STREAM_MUSIC pool's voice plays", audio.isMusicActive());
		media.stop(stream);
		assertFalse(audio.isMusicActive());
		game.play(sample(game, 100), 1, 1, 0, -1, 1);
		assertTrue("USAGE_GAME is STREAM_MUSIC too", audio.isMusicActive());
		game.release();
		assertFalse(audio.isMusicActive());
	}
}

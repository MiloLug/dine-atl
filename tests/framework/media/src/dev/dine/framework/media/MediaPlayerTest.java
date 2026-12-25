// SPDX-License-Identifier: MIT
package dev.dine.framework.media;

import android.atl.ATLLoadedApp;
import android.atl.ATLMediaSource;
import android.atl.ATLTestHooks;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaDataSource;
import android.media.MediaPlayer;
import android.media.MediaTimestamp;
import android.media.PlaybackParams;
import android.media.SyncParams;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.CookieHandler;
import java.net.HttpCookie;
import java.net.URI;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

// On the stepped test sink: a file is its bytes as 4-byte frames at 48000 Hz, so 192 bytes play for
// 1 ms and 48 frames of the clock; an empty one can't be prepared.
public class MediaPlayerTest extends android.test.InstrumentationTestCase {
	private static final int MS = 192;
	private static final int INVALID_OPERATION = -38;

	private final List<MediaPlayer> players = new ArrayList<>();
	private final List<File> files = new ArrayList<>();
	private HandlerThread thread; // the players' Looper
	private Handler handler;
	private Events events;

	// what the listeners heard, in order
	private final class Events implements MediaPlayer.OnPreparedListener, MediaPlayer.OnCompletionListener, MediaPlayer.OnSeekCompleteListener,
	                                      MediaPlayer.OnErrorListener, MediaPlayer.OnInfoListener {
		final LinkedBlockingQueue<String> heard = new LinkedBlockingQueue<>();
		boolean handles_errors = true;
		volatile Thread on;

		void add(String event) {
			on = Thread.currentThread();
			heard.add(event);
		}

		@Override
		public void onPrepared(MediaPlayer mp) {
			add("prepared");
		}

		@Override
		public void onCompletion(MediaPlayer mp) {
			add("completed");
		}

		@Override
		public void onSeekComplete(MediaPlayer mp) {
			add("seeked");
		}

		@Override
		public boolean onError(MediaPlayer mp, int what, int extra) {
			add("error " + what + " " + extra);
			return handles_errors;
		}

		@Override
		public boolean onInfo(MediaPlayer mp, int what, int extra) {
			add("info " + what);
			return true;
		}

		void next(String event) throws InterruptedException {
			assertEquals(event, heard.poll(5, TimeUnit.SECONDS));
		}

		// for what a call or a step before this caused, or didn't
		void none() throws InterruptedException {
			assertNull(heard.poll(200, TimeUnit.MILLISECONDS));
		}

		MediaPlayer listen(MediaPlayer player) {
			player.setOnPreparedListener(this);
			player.setOnCompletionListener(this);
			player.setOnSeekCompleteListener(this);
			player.setOnErrorListener(this);
			player.setOnInfoListener(this);
			return player;
		}
	}

	private interface Call {
		void run() throws Exception;
	}

	private static void assertThrows(Class<? extends Exception> wanted, Call call) {
		try {
			call.run();
		} catch (Exception e) {
			assertEquals(wanted, e.getClass());
			return;
		}
		fail("no " + wanted.getSimpleName());
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ATLTestHooks.takeMediaSink();
		thread = new HandlerThread("players");
		thread.start();
		handler = new Handler(thread.getLooper());
		events = new Events();
	}

	@Override
	protected void tearDown() throws Exception {
		try {
			for (MediaPlayer player : players)
				player.release();
			for (File file : files)
				file.delete();
			thread.quitSafely();
		} finally {
			ATLTestHooks.releaseMediaSink();
		}
		super.tearDown();
	}

	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	private <T> T onLooper(Callable<T> call) throws Exception {
		FutureTask<T> task = new FutureTask<>(call);
		handler.post(task);
		return task.get(5, TimeUnit.SECONDS);
	}

	// the players' Looper does nothing until the latch opens
	private CountDownLatch blockLooper() {
		CountDownLatch busy = new CountDownLatch(1);
		handler.post(() -> {
			try {
				busy.await(5, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
			}
		});
		return busy;
	}

	private MediaPlayer player(Events events) throws Exception {
		MediaPlayer player = onLooper(MediaPlayer::new);
		players.add(player);
		return events.listen(player);
	}

	private MediaPlayer player() throws Exception {
		return player(events);
	}

	private File file(int bytes) throws IOException {
		File file = File.createTempFile("player", null, context().getCacheDir());
		files.add(file);
		try (FileOutputStream out = new FileOutputStream(file)) {
			out.write(new byte[bytes]);
		}
		return file;
	}

	private MediaPlayer prepared(int ms) throws Exception {
		MediaPlayer player = player();
		player.setDataSource(file(ms * MS).getPath());
		player.prepare();
		events.next("prepared");
		return player;
	}

	private static void step(int ms) {
		ATLTestHooks.stepMediaClock(ms * 48);
	}

	private File copies() {
		return new File(context().getCacheDir(), "atl-media");
	}

	private int copied() {
		String[] names = copies().list();
		return names == null ? 0 : names.length;
	}

	private void waitForNoCopies() throws InterruptedException {
		for (int i = 0; i < 500 && copied() != 0; i++)
			Thread.sleep(10);
		assertEquals(0, copied());
	}

	public void testPlaysToItsEnd() throws Exception {
		MediaPlayer player = prepared(100);
		assertSame("on its Looper", thread, events.on);
		assertEquals(100, player.getDuration());
		assertEquals(0, player.getCurrentPosition());
		assertFalse(player.isPlaying());
		player.start();
		assertTrue(player.isPlaying());
		step(40);
		assertEquals(40, player.getCurrentPosition());
		player.pause();
		assertFalse(player.isPlaying());
		step(100);
		assertEquals("paused", 40, player.getCurrentPosition());
		player.start();
		step(59);
		events.none();
		step(1);
		events.next("completed");
		assertFalse(player.isPlaying());
		player.start();
		step(10);
		assertEquals("a start after the end plays from the start", 10, player.getCurrentPosition());
		player.stop();
		player.prepare();
		events.next("prepared");
		assertEquals(0, player.getCurrentPosition());
		events.none();
	}

	public void testPrepareAsync() throws Exception {
		MediaPlayer player = player();
		player.setDataSource(file(10 * MS).getPath());
		player.prepareAsync();
		events.next("prepared");
		assertEquals(10, player.getDuration());
		events.none();
	}

	public void testCallsInWrongStates() throws Exception {
		MediaPlayer player = player();
		assertThrows(IllegalStateException.class, player::prepare);
		assertThrows(IllegalStateException.class, player::prepareAsync);
		assertThrows(IllegalStateException.class, player::getPlaybackParams);
		assertThrows(IllegalStateException.class, player::getSyncParams);
		assertThrows(RuntimeException.class, player::getTrackInfo);
		assertNull("no exception, no timestamp's either", events.heard.poll());
		player.start();
		events.next("error " + INVALID_OPERATION + " 0");
		player.setDataSource(file(10 * MS).getPath()); // from the error state, as AOSP
		assertThrows(IllegalStateException.class, () -> player.setDataSource(file(MS).getPath()));
		assertEquals(0, player.getTrackInfo().length);
		player.prepare();
		events.next("prepared");
		assertThrows(IllegalStateException.class, player::prepare);
		events.handles_errors = false;
		player.setAudioSessionId(12);
		events.next("error " + INVALID_OPERATION + " 0");
		events.next("completed"); // an error its listener doesn't handle
		player.reset();
		player.seekTo(1);
		events.next("error " + INVALID_OPERATION + " 0");
	}

	public void testReleased() throws Exception {
		MediaPlayer player = prepared(10);
		player.start();
		player.release();
		player.release();
		assertThrows(IllegalStateException.class, player::start);
		assertThrows(IllegalStateException.class, player::pause);
		assertThrows(IllegalStateException.class, player::stop);
		assertThrows(IllegalStateException.class, player::reset);
		assertThrows(IllegalStateException.class, player::isPlaying);
		assertThrows(IllegalStateException.class, player::getDuration);
		assertThrows(IllegalStateException.class, player::getCurrentPosition);
		assertThrows(IllegalStateException.class, player::getVideoWidth);
		assertThrows(IllegalStateException.class, () -> player.seekTo(0));
		assertThrows(IllegalStateException.class, () -> player.setLooping(true));
		assertThrows(IllegalStateException.class, () -> player.setVolume(1, 1));
		assertThrows(IllegalStateException.class, () -> player.setSurface(null));
		assertThrows(IllegalStateException.class, () -> player.setDataSource(file(MS).getPath()));
		assertNull(player.getTimestamp());
		step(20);
		events.none();
	}

	public void testFailedPrepares() throws Exception {
		MediaPlayer player = player();
		assertThrows(FileNotFoundException.class, () -> player.setDataSource("/nonexistent/sound.wav"));
		assertThrows(IOException.class, () -> player.setDataSource(file(0).getPath()));
		assertThrows(IllegalArgumentException.class, () -> player.setDataSource((FileDescriptor)null));
		assertThrows(IllegalArgumentException.class, () -> player.setDataSource((MediaDataSource)null));
		player.setDataSource(new Data(0));
		assertThrows(IOException.class, player::prepare);
		events.none(); // a failed prepare() sends no onError
		player.reset();
		player.setDataSource(new Data(0));
		player.prepareAsync();
		events.next("error 1 " + MediaPlayer.MEDIA_ERROR_IO);
		player.reset();
		player.setDataSource(new Data(10 * MS) {
			@Override
			public int readAt(long position, byte[] buffer, int offset, int size) {
				throw new UnsupportedOperationException("the app's");
			}
		});
		assertThrows(IOException.class, player::prepare);
		player.reset();
		player.setDataSource("rtsp://localhost/stream");
		assertThrows(IOException.class, player::prepare);
		player.reset();
		events.none();
		assertEquals(0, copied());
		assertNull(MediaPlayer.create(context(), Uri.parse("content://dev.dine.framework.media.sounds/none")));
		assertNull(MediaPlayer.create(context(), Uri.parse("content://settings/system/ringtone")));
	}

	public void testLooping() throws Exception {
		MediaPlayer player = prepared(100);
		assertFalse(player.isLooping());
		player.setLooping(true);
		assertTrue(player.isLooping());
		player.start();
		step(250);
		assertEquals(50, player.getCurrentPosition());
		assertTrue(player.isPlaying());
		events.none();
		player.setLooping(false);
		step(50);
		events.next("completed");
	}

	public void testSeeks() throws Exception {
		MediaPlayer player = prepared(100);
		int[] modes = {MediaPlayer.SEEK_PREVIOUS_SYNC, MediaPlayer.SEEK_NEXT_SYNC, MediaPlayer.SEEK_CLOSEST_SYNC, MediaPlayer.SEEK_CLOSEST};
		for (int mode : modes) {
			player.seekTo(20 + mode, mode);
			events.next("seeked");
			assertEquals(20 + mode, player.getCurrentPosition());
		}
		events.none();
		assertThrows(IllegalArgumentException.class, () -> player.seekTo(0, 4));
		assertThrows(IllegalArgumentException.class, () -> player.seekTo(0, -1));
		player.seekTo(Long.MAX_VALUE, MediaPlayer.SEEK_CLOSEST);
		events.next("seeked");
		assertEquals("no further than the end", 100, player.getCurrentPosition());
		player.seekTo(90);
		events.next("seeked");
		player.start();
		step(10);
		events.next("completed");
	}

	public void testMainThreadBlocked() throws Exception {
		CountDownLatch blocked = new CountDownLatch(1), free = new CountDownLatch(1);
		new Handler(Looper.getMainLooper()).post(() -> {
			blocked.countDown();
			try {
				free.await(20, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
			}
		});
		assertTrue(blocked.await(5, TimeUnit.SECONDS));
		try {
			MediaPlayer player = player();
			player.setDataSource(file(10 * MS).getPath());
			player.prepareAsync();
			events.next("prepared");
			player.seekTo(5);
			events.next("seeked");
			player.start();
			step(5);
			events.next("completed");
			assertSame(thread, events.on);
		} finally {
			free.countDown();
		}
	}

	public void testMainLooperWithoutOne() throws Exception {
		FutureTask<MediaPlayer> made = new FutureTask<>(MediaPlayer::new);
		new Thread(made).start();
		MediaPlayer player = events.listen(made.get(5, TimeUnit.SECONDS));
		players.add(player);
		player.setDataSource(file(MS).getPath());
		player.prepareAsync();
		events.next("prepared");
		assertSame(Looper.getMainLooper().getThread(), events.on);
	}

	public void testResetDropsPostedEvents() throws Exception {
		MediaPlayer player = player();
		player.setDataSource(file(10 * MS).getPath());
		CountDownLatch blocked = new CountDownLatch(1), free = new CountDownLatch(1);
		handler.post(() -> {
			blocked.countDown();
			try {
				free.await(20, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
			}
		});
		assertTrue(blocked.await(5, TimeUnit.SECONDS));
		player.prepare();
		Thread.sleep(100); // its event is posted
		player.reset();
		free.countDown();
		events.none();
	}

	public void testEventsThatComeTogether() throws Exception {
		MediaPlayer player = player();
		Field field = MediaPlayer.class.getDeclaredField("mEventLock");
		field.setAccessible(true);
		synchronized (field.get(player)) { // holds up the thread that takes them
			for (int i = 0; i < 4; i++)
				player.start();
		}
		for (int i = 0; i < 4; i++)
			events.next("error " + INVALID_OPERATION + " 0");
		events.none();
	}

	public void testNextPlayer() throws Exception {
		Events next_events = new Events();
		MediaPlayer first = prepared(10), next = player(next_events);
		assertThrows(IllegalArgumentException.class, () -> first.setNextMediaPlayer(first));
		assertThrows(IllegalStateException.class, () -> first.setNextMediaPlayer(next));
		next.setDataSource(file(20 * MS).getPath());
		next.prepare();
		next_events.next("prepared");
		first.setNextMediaPlayer(next);
		first.start();
		step(10);
		events.next("completed");
		next_events.next("info " + MediaPlayer.MEDIA_INFO_STARTED_AS_NEXT);
		assertTrue(next.isPlaying());
		step(20);
		next_events.next("completed");
		next.release();
		assertThrows(IllegalStateException.class, () -> first.setNextMediaPlayer(next));
		first.setNextMediaPlayer(null);
	}

	public void testNextPlayerPausedBeforeItsStartIsHeard() throws Exception {
		Field field = MediaPlayer.class.getDeclaredField("mWakeLock");
		field.setAccessible(true);
		for (boolean pauses : new boolean[] {false, true}) {
			Events next_events = new Events();
			MediaPlayer first = prepared(10), next = player(next_events);
			next.setWakeMode(context(), PowerManager.PARTIAL_WAKE_LOCK);
			next.setDataSource(file(20 * MS).getPath());
			next.prepare();
			next_events.next("prepared");
			first.setNextMediaPlayer(next);
			first.start();
			CountDownLatch busy = blockLooper();
			step(10);
			for (int i = 0; i < 500 && !next.isPlaying(); i++)
				Thread.sleep(10);
			if (pauses)
				next.pause();
			busy.countDown();
			events.next("completed");
			next_events.next("info " + MediaPlayer.MEDIA_INFO_STARTED_AS_NEXT);
			assertEquals("awake while it plays", !pauses, ((PowerManager.WakeLock)field.get(next)).isHeld());
		}
	}

	public void testPlaybackParams() throws Exception {
		MediaPlayer player = prepared(100);
		assertEquals("prepared, not paused", 1f, player.getPlaybackParams().getSpeed());
		player.setPlaybackParams(new PlaybackParams().setSpeed(2).setAudioFallbackMode(PlaybackParams.AUDIO_FALLBACK_MODE_FAIL));
		assertTrue("a speed starts it", player.isPlaying());
		PlaybackParams params = player.getPlaybackParams();
		assertEquals(2f, params.getSpeed());
		assertEquals(1f, params.getPitch());
		assertEquals(PlaybackParams.AUDIO_FALLBACK_MODE_FAIL, params.getAudioFallbackMode());
		step(10);
		assertEquals(20, player.getCurrentPosition());
		MediaTimestamp timestamp = player.getTimestamp();
		assertEquals(20000, timestamp.getAnchorMediaTimeUs());
		assertEquals(2f, timestamp.getMediaClockRate());
		player.setPlaybackParams(new PlaybackParams().setSpeed(0));
		assertFalse("speed 0 pauses it", player.isPlaying());
		assertEquals(0f, player.getTimestamp().getMediaClockRate());
		assertThrows(IllegalArgumentException.class, () -> player.setPlaybackParams(new PlaybackParams().setSpeed(2.5f)));
		assertThrows(IllegalArgumentException.class, () -> player.setPlaybackParams(new PlaybackParams().setSpeed(1).setPitch(1.5f)));
		player.setPlaybackParams(new PlaybackParams());
		assertFalse("no params, no change", player.isPlaying());
		events.none();
	}

	public void testSyncParams() throws Exception {
		MediaPlayer player = prepared(10);
		assertEquals(SyncParams.SYNC_SOURCE_DEFAULT, player.getSyncParams().getSyncSource());
		assertEquals("AVSyncSettings' default", 0.044f, player.getSyncParams().getTolerance());
		player.setSyncParams(new SyncParams().setTolerance(0.5f));
		assertEquals(0.5f, player.getSyncParams().getTolerance());
		assertThrows(IllegalArgumentException.class, () -> player.setSyncParams(new SyncParams().setSyncSource(SyncParams.SYNC_SOURCE_AUDIO)));
		player.start();
		assertThrows(IllegalStateException.class, () -> player.setSyncParams(new SyncParams().setTolerance(0.1f)));
	}

	public void testTimeDiscontinuities() throws Exception {
		MediaPlayer player = prepared(100);
		LinkedBlockingQueue<MediaTimestamp> heard = new LinkedBlockingQueue<>();
		player.setOnMediaTimeDiscontinuityListener((mp, timestamp) -> heard.add(timestamp));
		player.start();
		assertEquals(1f, heard.poll(5, TimeUnit.SECONDS).getMediaClockRate());
		step(10);
		player.pause();
		MediaTimestamp paused = heard.poll(5, TimeUnit.SECONDS);
		assertEquals(0f, paused.getMediaClockRate());
		assertEquals(10000, paused.getAnchorMediaTimeUs());
		player.seekTo(50);
		assertEquals(50000, heard.poll(5, TimeUnit.SECONDS).getAnchorMediaTimeUs());
		player.stop();
		assertEquals(MediaTimestamp.TIMESTAMP_UNKNOWN, heard.poll(5, TimeUnit.SECONDS));
		player.clearOnMediaTimeDiscontinuityListener();
		player.prepare();
		player.start();
		assertNull(heard.poll(200, TimeUnit.MILLISECONDS));
	}

	public void testTimeDiscontinuityOfAnErrorAndARelease() throws Exception {
		MediaPlayer player = player();
		LinkedBlockingQueue<MediaTimestamp> heard = new LinkedBlockingQueue<>();
		player.setOnMediaTimeDiscontinuityListener((mp, timestamp) -> heard.add(timestamp));
		player.setDataSource(new Data(0));
		player.prepareAsync();
		events.next("error 1 " + MediaPlayer.MEDIA_ERROR_IO);
		assertEquals(MediaTimestamp.TIMESTAMP_UNKNOWN, heard.poll(5, TimeUnit.SECONDS));
		events.none();
		MediaPlayer playing = prepared(10);
		playing.start();
		playing.setOnMediaTimeDiscontinuityListener((mp, timestamp) -> heard.add(timestamp));
		playing.setAudioSessionId(1);
		events.next("error " + INVALID_OPERATION + " 0");
		assertNull("a wrong call's error stops no sound", heard.poll(200, TimeUnit.MILLISECONDS));
		MediaPlayer released = prepared(10);
		// a Handler that the release doesn't clear
		released.setOnMediaTimeDiscontinuityListener((mp, timestamp) -> heard.add(timestamp), new Handler(thread.getLooper()));
		CountDownLatch busy = blockLooper();
		released.start();
		released.release();
		busy.countDown();
		assertNull("nothing after a release", heard.poll(200, TimeUnit.MILLISECONDS));
	}

	/* Its overrides and its reset take a lock of the app's. */
	private static final class LockingPlayer extends MediaPlayer {
		final Object lock = new Object();

		private void take() {
			synchronized (lock) {
			}
		}

		@Override
		public MediaTimestamp getTimestamp() {
			take();
			return super.getTimestamp();
		}

		@Override
		public int getCurrentPosition() {
			take();
			return super.getCurrentPosition();
		}

		@Override
		public boolean isPlaying() {
			take();
			return super.isPlaying();
		}

		@Override
		public PlaybackParams getPlaybackParams() {
			take();
			return super.getPlaybackParams();
		}

		@Override
		public void reset() {
			synchronized (lock) {
				super.reset();
			}
		}
	}

	public void testATimeDiscontinuityRunsNoOverride() throws Exception {
		LockingPlayer player = onLooper(LockingPlayer::new);
		players.add(player);
		events.listen(player);
		player.setDataSource(file(10 * MS).getPath());
		player.prepare();
		events.next("prepared");
		player.start();
		player.setOnMediaTimeDiscontinuityListener((mp, timestamp) -> events.add("discontinuity"));
		synchronized (player.lock) {
			step(10);
			events.next("completed"); // an override would hold up the players' thread
			events.next("discontinuity");
			player.reset();
		}
	}

	public void testDescriptors() throws Exception {
		MediaPlayer player = player();
		File file = file(100 * MS);
		byte[] bytes = new byte[100 * MS];
		new Random(1).nextBytes(bytes);
		Files.write(file.toPath(), bytes);
		try (FileInputStream in = new FileInputStream(file)) {
			player.setDataSource(in.getFD());
		}
		player.prepare(); // the app's descriptor is closed
		events.next("prepared");
		assertEquals(100, player.getDuration());
		assertEquals("a whole file is played where it is", 0, copied());
		player.reset();
		try (FileInputStream in = new FileInputStream(file)) {
			in.skip(7); // the descriptor's own place doesn't count
			player.setDataSource(in.getFD(), 10 * MS, 30 * MS);
			assertEquals(7, in.getChannel().position());
		}
		player.prepare();
		events.next("prepared");
		assertEquals(30, player.getDuration());
		assertEquals("a part of one is copied", 1, copied());
		byte[] copy = Files.readAllBytes(copies().listFiles()[0].toPath());
		assertTrue("that part", Arrays.equals(Arrays.copyOfRange(bytes, 10 * MS, 40 * MS), copy));
		player.start();
		step(30);
		events.next("completed");
		assertEquals("until the reset", 1, copied());
		player.reset();
		assertEquals(0, copied());
		try (FileInputStream in = new FileInputStream(file)) {
			player.setDataSource(in.getFD(), 90 * MS, 1000 * MS);
			assertThrows(IllegalStateException.class, () -> player.setDataSource(in.getFD(), 0, MS));
		}
		player.prepareAsync();
		events.next("prepared");
		assertEquals(1, copied());
		player.release();
		assertEquals("or the release", 0, copied());
	}

	public void testFileDeletedBeforeThePrepare() throws Exception {
		MediaPlayer player = player();
		File file = file(20 * MS);
		player.setDataSource(file.getPath());
		assertTrue(file.delete());
		player.prepare();
		assertEquals(20, player.getDuration());
	}

	public void testUris() throws Exception {
		File file = file(20 * MS);
		int silence = context().getResources().getIdentifier("silence", "raw", context().getPackageName());
		assertTrue(silence != 0);
		Uri[] uris = {
		    Uri.fromFile(file),
		    Uri.parse("content://dev.dine.framework.media.sounds/" + file.getName()),
		    Uri.parse("android.resource://" + context().getPackageName() + "/" + silence),
		};
		int[] durations = {20, 20, 10};
		for (int i = 0; i < uris.length; i++) {
			MediaPlayer player = MediaPlayer.create(context(), uris[i]);
			assertNotNull(uris[i].toString(), player);
			players.add(player);
			assertEquals(uris[i].toString(), durations[i], player.getDuration());
		}
		MediaPlayer player = player();
		player.setDataSource(uris[1].toString());
		player.prepare();
		assertEquals("a content: string", 20, player.getDuration());
		// a resource lies in the APK at an offset
		player = MediaPlayer.create(context(), silence, new AudioAttributes.Builder().build(), 77);
		players.add(player);
		assertEquals(10, player.getDuration());
		assertEquals(77, player.getAudioSessionId());
		player = player();
		try (AssetFileDescriptor afd = context().getResources().openRawResourceFd(silence)) {
			player.setDataSource(afd);
		}
		player.prepare();
		assertEquals(10, player.getDuration());
	}

	// size bytes, given in reads of at most 1000
	private static class Data extends MediaDataSource {
		final long size;
		final CountDownLatch read = new CountDownLatch(1), closed = new CountDownLatch(1);

		Data(long size) {
			this.size = size;
		}

		@Override
		public int readAt(long position, byte[] buffer, int offset, int count) {
			read.countDown();
			return position >= size ? -1 : (int)Math.min(Math.min(count, 1000), size - position);
		}

		@Override
		public long getSize() {
			return -1;
		}

		@Override
		public void close() {
			closed.countDown();
		}
	}

	public void testMediaDataSource() throws Exception {
		MediaPlayer player = player();
		Data data = new Data(20 * MS);
		player.setDataSource(data);
		assertEquals("read at the prepare", 1, data.read.getCount());
		player.prepare();
		events.next("prepared");
		assertEquals(20, player.getDuration());
		player.start();
		step(20);
		events.next("completed");
		assertEquals(1, data.closed.getCount());
		player.release();
		assertEquals(0, data.closed.getCount());
		assertEquals(0, copied());
	}

	public void testAPrepareOpensOnlyItsOwnSource() throws Exception {
		MediaPlayer player = player();
		for (int i = 0; i < 100; i++) {
			player.setDataSource(new Data(10 * MS));
			player.setOnPreparedListener(null); // the first may end before the reset
			player.prepareAsync();
			player.reset();
			player.setOnPreparedListener(events);
			AtomicInteger begins = new AtomicInteger();
			Data second = new Data(20 * MS) {
				@Override
				public int readAt(long position, byte[] buffer, int offset, int count) {
					if (position == 0)
						begins.incrementAndGet();
					return super.readAt(position, buffer, offset, count);
				}
			};
			player.setDataSource(second);
			player.prepareAsync();
			events.next("prepared");
			assertEquals(20, player.getDuration());
			assertEquals("read once", 1, begins.get());
			assertEquals("still open", 1, second.closed.getCount());
			player.reset();
			assertTrue(second.closed.await(5, TimeUnit.SECONDS));
		}
		waitForNoCopies();
		events.none();
	}

	public void testCookiesNeedACookieManager() throws Exception {
		CookieHandler before = CookieHandler.getDefault();
		CookieHandler.setDefault(new CookieHandler() {
			@Override
			public Map<String, List<String>> get(URI uri, Map<String, List<String>> headers) {
				return Collections.emptyMap();
			}

			@Override
			public void put(URI uri, Map<String, List<String>> headers) {
			}
		});
		try {
			MediaPlayer player = player();
			Uri uri = Uri.fromFile(file(MS));
			assertThrows(IllegalArgumentException.class, () -> player.setDataSource(context(), uri, null, Collections.emptyList()));
			player.setDataSource(context(), uri, null, null);
		} finally {
			CookieHandler.setDefault(before);
		}
	}

	public void testReleaseWhileASourceIsRead() throws Exception {
		MediaPlayer player = player();
		Data endless = new Data(Long.MAX_VALUE) {
			@Override
			public int readAt(long position, byte[] buffer, int offset, int count) {
				read.countDown();
				return 1; // one byte at a time keeps the copy small
			}
		};
		player.setDataSource(endless);
		player.prepareAsync();
		assertTrue(endless.read.await(5, TimeUnit.SECONDS));
		player.release();
		assertTrue("the reading ends", endless.closed.await(5, TimeUnit.SECONDS));
		waitForNoCopies();
		events.none();
	}

	public void testTheAppsEndStopsAReading() throws Exception {
		MediaPlayer copied = player(), reading = player();
		Data data = new Data(MS);
		copied.setDataSource(data);
		copied.prepare();
		events.next("prepared");
		CountDownLatch passed = new CountDownLatch(3);
		Data endless = new Data(Long.MAX_VALUE) {
			@Override
			public int readAt(long position, byte[] buffer, int offset, int count) {
				read.countDown();
				passed.countDown();
				return 1;
			}
		};
		reading.setDataSource(endless);
		reading.prepareAsync();
		assertTrue(passed.await(5, TimeUnit.SECONDS));
		assertEquals(2, copied());
		ATLMediaSource.appEnded(ATLLoadedApp.ofCurrentThread());
		waitForNoCopies();
		events.next("error 1 " + MediaPlayer.MEDIA_ERROR_IO); // the players themselves live on here
		assertEquals("the app isn't called any more", 1, data.closed.getCount());
		assertEquals(1, endless.closed.getCount());
	}

	public void testMusicActive() throws Exception {
		AudioManager audio = (AudioManager)context().getSystemService(Context.AUDIO_SERVICE);
		MediaPlayer player = prepared(10);
		assertFalse("prepared", audio.isMusicActive());
		player.start();
		assertTrue(audio.isMusicActive());
		player.pause();
		assertFalse("paused", audio.isMusicActive());
		player.start();
		step(10);
		events.next("completed");
		assertFalse("at its end", audio.isMusicActive());
		player.start();
		assertTrue(audio.isMusicActive());
		player.release();
		assertFalse("released", audio.isMusicActive());
		MediaPlayer alarm = player();
		alarm.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
		alarm.setDataSource(file(10 * MS).getPath());
		alarm.prepare();
		alarm.start();
		assertFalse("STREAM_ALARM's", audio.isMusicActive());
	}

	public void testOneOfTwoAppsEnds() throws Exception {
		MediaPlayer ours = prepared(100);
		ours.start();
		ATLLoadedApp other = ATLTestHooks.newApp(ATLLoadedApp.ofCurrentThread().pkg);
		Data data = new Data(100 * MS);
		File file = file(100 * MS);
		FutureTask<MediaPlayer> made = new FutureTask<>(() -> {
			MediaPlayer theirs = new MediaPlayer();
			theirs.setAudioAttributes(new AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
			theirs.setDataSource(data);
			theirs.prepare();
			theirs.start();
			return theirs;
		});
		new Thread(other.group, made).start();
		MediaPlayer theirs = made.get(5, TimeUnit.SECONDS);
		players.add(theirs);
		assertTrue(theirs.isPlaying());
		assertEquals(2, ATLTestHooks.playingMediaPlayers());
		assertEquals(1, copied());
		assertTrue(MediaPlayer.atlPlaysSpeech(other));
		assertFalse("only the other app's speaks", MediaPlayer.atlPlaysSpeech(ATLLoadedApp.ofCurrentThread()));
		step(10);
		ATLTestHooks.endApp(other);
		assertEquals("theirs ended with its app", 1, ATLTestHooks.playingMediaPlayers());
		assertFalse(theirs.isPlaying());
		assertFalse(MediaPlayer.atlPlaysSpeech(other));
		assertEquals("and its copy is gone", 0, copied());
		assertTrue(ours.isPlaying());
		step(10);
		assertEquals("ours plays on", 20, ours.getCurrentPosition());
		AudioManager audio = (AudioManager)context().getSystemService(Context.AUDIO_SERVICE);
		assertTrue(audio.isMusicActive());
		ours.pause();
		assertFalse(audio.isMusicActive());
		theirs.start();
		assertFalse("its start does nothing", theirs.isPlaying());
		// a thread the app left behind
		FutureTask<Void> late = new FutureTask<>(() -> {
			MediaPlayer player = new MediaPlayer();
			player.setDataSource(file.getPath());
			assertThrows(IOException.class, player::prepare);
			player.release();
			return null;
		});
		new Thread(other.group, late).start();
		late.get(5, TimeUnit.SECONDS);
	}

	public void testLeftoversAreSwept() throws Exception {
		File leftover = new File(copies(), "source-of-a-killed-process");
		copies().mkdirs();
		new FileOutputStream(leftover).close();
		files.add(leftover);
		MediaPlayer player = player();
		player.setDataSource(new Data(MS)); // whether this is the app's first use or not
		player.prepare();
		// as in a new process
		Field field = ATLMediaSource.class.getDeclaredField("swept");
		field.setAccessible(true);
		player.release();
		new FileOutputStream(leftover).close();
		Set<?> swept = (Set<?>)field.get(null);
		synchronized (swept) {
			assertTrue(swept.remove(ATLLoadedApp.ofCurrentThread()));
		}
		player = player();
		player.setDataSource(file(MS).getPath());
		assertFalse(leftover.exists());
		new FileOutputStream(leftover).close();
		player.reset();
		player.setDataSource(file(MS).getPath());
		assertTrue("once", leftover.exists());
	}

	public void testHttpHeadersAndCookies() throws Exception {
		Map<String, String> headers = new HashMap<>();
		headers.put("user-agent", "dine/1");
		headers.put("Cookie", "a=1; b=2");
		headers.put("X-Other", "ignored");
		HttpCookie cookie = new HttpCookie("c", "3");
		cookie.setDomain("example.com");
		cookie.setPath("/media");
		cookie.setSecure(true);
		HttpCookie expired = new HttpCookie("d", "4");
		expired.setMaxAge(0);
		ATLMediaSource source = ATLMediaSource.ofUrl("https://example.com/a.mp3", headers, Arrays.asList(cookie, expired));
		assertEquals("dine/1", source.user_agent);
		assertEquals(Arrays.asList("a=1; Path=/", "b=2; Path=/", "c=3; Path=/media; Domain=example.com; Secure"), Arrays.asList(source.cookies));
		assertEquals("https://example.com/a.mp3", source.open());
		source = ATLMediaSource.ofUrl("http://example.com/a.mp3", Collections.emptyMap(), null);
		assertNull(source.user_agent);
		assertNull(source.cookies);
	}

	public void testAttributesAndTracks() throws Exception {
		MediaPlayer player = prepared(10);
		player.setAudioStreamType(AudioManager.STREAM_MUSIC);
		player.setAudioAttributes(new AudioAttributes.Builder().build());
		events.none(); // the stream it has, and attributes too late, change nothing
		assertThrows(IllegalArgumentException.class, () -> player.setAudioStreamType(AudioManager.STREAM_ACCESSIBILITY));
		assertThrows(IllegalArgumentException.class, () -> player.setAudioAttributes(null));
		assertEquals(1, player.getTrackInfo().length);
		assertEquals(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO, player.getTrackInfo()[0].getTrackType());
		assertEquals(0, player.getSelectedTrack(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO));
		assertEquals(-1, player.getSelectedTrack(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_VIDEO));
		player.selectTrack(0);
		assertThrows(RuntimeException.class, () -> player.deselectTrack(0));
		assertThrows(IllegalArgumentException.class, () -> player.addTimedTextSource("/a.srt", MediaPlayer.MEDIA_MIMETYPE_TEXT_SUBRIP));
		assertThrows(IllegalStateException.class, () -> player.prepareDrm(new UUID(0, 0)));
		assertThrows(IllegalArgumentException.class, () -> player.setVideoScalingMode(3));
		player.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT);
		player.setDisplay(null);
		player.setSurface(null);
		assertEquals(0, player.getVideoWidth());
		assertEquals(0, player.getVideoHeight());
		player.setAudioStreamType(AudioManager.STREAM_ALARM);
		events.next("error " + INVALID_OPERATION + " 0");
	}
}

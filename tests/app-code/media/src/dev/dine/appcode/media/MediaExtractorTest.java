// SPDX-License-Identifier: MIT
package dev.dine.appcode.media;

import android.atl.ATLLoadedApp;
import android.atl.ATLTestHooks;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.MediaCodec;
import android.media.MediaCodecList;
import android.media.MediaDataSource;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

// On clip_mp4.mp4: ten pictures with sync ones at 0, 0.4 and 0.8 s, beside a 1 s, 440 Hz tone. A build
// that takes no file apart (headless) refuses each source: there a test checks that and ends.
public class MediaExtractorTest extends android.test.InstrumentationTestCase {
	private static final int PREVIOUS = MediaExtractor.SEEK_TO_PREVIOUS_SYNC, NEXT = MediaExtractor.SEEK_TO_NEXT_SYNC;
	private static final int CLOSEST = MediaExtractor.SEEK_TO_CLOSEST_SYNC;
	private static final int VIDEO = 0, AUDIO = 1;
	private static final int EOS = MediaCodec.BUFFER_FLAG_END_OF_STREAM;

	private final List<MediaExtractor> extractors = new ArrayList<>();
	private final List<File> files = new ArrayList<>();

	private interface Call {
		void run() throws Exception;
	}

	private static void assertThrows(Class<? extends Exception> wanted, Call call) {
		try {
			call.run();
		} catch (Exception e) {
			assertTrue(wanted.getSimpleName() + ", not " + e, wanted.isInstance(e));
			return;
		}
		fail("no " + wanted.getSimpleName());
	}

	@Override
	protected void tearDown() throws Exception {
		for (MediaExtractor extractor : extractors)
			extractor.release();
		for (File file : files)
			file.delete();
		super.tearDown();
	}

	private Context context() {
		return getInstrumentation().getContext();
	}

	private MediaExtractor extractor() {
		MediaExtractor extractor = new MediaExtractor();
		extractors.add(extractor);
		return extractor;
	}

	private AssetFileDescriptor asset(int res) {
		return context().getResources().openRawResourceFd(res);
	}

	private boolean extracts() {
		if (MediaCodecList.getCodecCount() > 0)
			return true;
		MediaExtractor extractor = extractor();
		assertThrows(IOException.class, () -> extractor.setDataSource(asset(R.raw.clip_mp4)));
		assertEquals(0, extractor.getTrackCount());
		return false;
	}

	private MediaExtractor open(int res, int... tracks) throws IOException {
		MediaExtractor extractor = extractor();
		try (AssetFileDescriptor fd = asset(res)) {
			extractor.setDataSource(fd);
		}
		for (int track : tracks)
			extractor.selectTrack(track);
		return extractor;
	}

	private byte[] bytes(int res) throws IOException {
		ByteArrayOutputStream all = new ByteArrayOutputStream();
		try (InputStream in = context().getResources().openRawResource(res)) {
			byte[] some = new byte[8192];
			for (int n; (n = in.read(some)) > 0;)
				all.write(some, 0, n);
		}
		return all.toByteArray();
	}

	private File file(byte[]... parts) throws IOException {
		File file = File.createTempFile("extractor", null, context().getCacheDir());
		files.add(file);
		try (FileOutputStream out = new FileOutputStream(file)) {
			for (byte[] part : parts)
				out.write(part);
		}
		return file;
	}

	private static final class Sample {
		int track, flags;
		long time;
		byte[] data;

		boolean same(Sample other) {
			return track == other.track && flags == other.flags && time == other.time && Arrays.equals(data, other.data);
		}
	}

	private static Sample sample(MediaExtractor extractor) {
		Sample sample = new Sample();
		sample.track = extractor.getSampleTrackIndex();
		sample.time = extractor.getSampleTime();
		sample.flags = extractor.getSampleFlags();
		ByteBuffer buffer = ByteBuffer.allocateDirect(65536);
		int size = extractor.readSampleData(buffer, 0);
		assertEquals(size, extractor.getSampleSize());
		assertEquals(size, buffer.remaining());
		sample.data = new byte[size];
		buffer.get(sample.data);
		return sample;
	}

	private static void assertAtItsEnd(MediaExtractor extractor) {
		assertEquals(-1, extractor.getSampleTrackIndex());
		assertEquals(-1, extractor.getSampleTime());
		assertEquals(-1, extractor.getSampleSize());
		assertEquals(-1, extractor.getSampleFlags());
		assertEquals(-1, extractor.readSampleData(ByteBuffer.allocate(16), 0));
		assertFalse(extractor.advance());
	}

	private static List<Sample> samples(MediaExtractor extractor) {
		List<Sample> samples = new ArrayList<>();
		boolean more = extractor.getSampleTime() >= 0;
		while (more) {
			samples.add(sample(extractor));
			more = extractor.advance();
		}
		assertAtItsEnd(extractor);
		return samples;
	}

	private static byte[] csd(MediaFormat format, int index) {
		ByteBuffer csd = format.getByteBuffer("csd-" + index);
		byte[] bytes = new byte[csd.remaining()];
		csd.duplicate().get(bytes);
		return bytes;
	}

	// the type of the unit behind the start code at the front
	private static int unit(byte[] data) {
		assertTrue("a start code", data[0] == 0 && data[1] == 0 && data[2] == 0 && data[3] == 1);
		return data[4] & 0x1f;
	}

	public void testFormats() throws Exception {
		if (!extracts())
			return;
		MediaExtractor extractor = open(R.raw.clip_mp4);
		assertEquals(2, extractor.getTrackCount());
		MediaFormat video = extractor.getTrackFormat(VIDEO);
		assertEquals(MediaFormat.MIMETYPE_VIDEO_AVC, video.getString(MediaFormat.KEY_MIME));
		assertEquals(160, video.getInteger(MediaFormat.KEY_WIDTH));
		assertEquals(120, video.getInteger(MediaFormat.KEY_HEIGHT));
		assertEquals(10, video.getInteger(MediaFormat.KEY_FRAME_RATE));
		assertEquals(1000000, video.getLong(MediaFormat.KEY_DURATION), 1000);
		assertEquals("und", video.getString(MediaFormat.KEY_LANGUAGE));
		assertFalse(video.containsKey(MediaFormat.KEY_SAMPLE_RATE));
		assertEquals("SPS", 7, unit(csd(video, 0)));
		assertEquals("PPS", 8, unit(csd(video, 1)));
		assertLargest(R.raw.clip_mp4, VIDEO);
		assertThrows(IllegalArgumentException.class, () -> extractor.getTrackFormat(2));
		assertThrows(IllegalArgumentException.class, () -> extractor.getTrackFormat(-1));
	}

	private void assertLargest(int res, int track) throws Exception {
		int largest = 0;
		for (Sample sample : samples(open(res, track)))
			largest = Math.max(largest, sample.data.length);
		assertTrue("a buffer of max-input-size holds each sample", open(res).getTrackFormat(track).getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) >= largest);
	}

	// iOS lists no video track
	private static int soundTrack(MediaExtractor extractor) {
		int track = 0;
		while (!extractor.getTrackFormat(track).getString(MediaFormat.KEY_MIME).startsWith("audio/"))
			track++;
		return track;
	}

	public void testSoundFormats() throws Exception {
		if (!extracts())
			return;
		MediaExtractor extractor = open(R.raw.clip_mp4);
		int track = soundTrack(extractor);
		MediaFormat audio = extractor.getTrackFormat(track);
		assertEquals(MediaFormat.MIMETYPE_AUDIO_AAC, audio.getString(MediaFormat.KEY_MIME));
		assertEquals(44100, audio.getInteger(MediaFormat.KEY_SAMPLE_RATE));
		assertEquals(2, audio.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
		assertEquals(1000000, audio.getLong(MediaFormat.KEY_DURATION), 50000);
		assertFalse(audio.containsKey(MediaFormat.KEY_WIDTH));
		assertFalse(audio.containsKey("csd-1"));
		byte[] config = csd(audio, 0);
		assertTrue("AAC-LC, 44100 Hz, stereo", config[0] == 0x12 && config[1] == 0x10);
		assertLargest(R.raw.clip_mp4, track);

		MediaFormat raw = open(R.raw.blip_wav).getTrackFormat(0);
		assertEquals(MediaFormat.MIMETYPE_AUDIO_RAW, raw.getString(MediaFormat.KEY_MIME));
		assertEquals(android.media.AudioFormat.ENCODING_PCM_16BIT, raw.getInteger(MediaFormat.KEY_PCM_ENCODING));
	}

	public void testVideoSamples() throws Exception {
		if (!extracts())
			return;
		List<Sample> samples = samples(open(R.raw.clip_mp4, VIDEO));
		assertEquals(10, samples.size());
		List<Long> times = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			Sample sample = samples.get(i);
			assertEquals(i % 4 == 0 ? MediaExtractor.SAMPLE_FLAG_SYNC : 0, sample.flags);
			unit(sample.data);
			times.add(sample.time);
		}
		assertEquals("a sync sample is shown when it is decoded", 400000L, (long)times.get(4));
		Collections.sort(times);
		for (int i = 0; i < 10; i++)
			assertEquals(i * 100000L, (long)times.get(i));
	}

	public void testTwoTracksInOrder() throws Exception {
		if (!extracts())
			return;
		List<Sample> video = samples(open(R.raw.clip_mp4, VIDEO)), audio = samples(open(R.raw.clip_mp4, AUDIO));
		List<Sample> both = samples(open(R.raw.clip_mp4, VIDEO, AUDIO));
		assertEquals(video.size() + audio.size(), both.size());
		int v = 0, a = 0;
		for (Sample sample : both) {
			boolean first = a == audio.size() || v < video.size() && video.get(v).time <= audio.get(a).time;
			assertTrue("the earlier of the two next ones", sample.same(first ? video.get(v++) : audio.get(a++)));
		}
	}

	public void testSelecting() throws Exception {
		if (!extracts())
			return;
		MediaExtractor extractor = open(R.raw.clip_mp4);
		assertAtItsEnd(extractor); // nothing selected
		extractor.selectTrack(AUDIO);
		for (int i = 0; i < 20; i++)
			assertTrue(extractor.advance());
		long time = extractor.getSampleTime();
		extractor.selectTrack(AUDIO);
		assertEquals("selected already", time, extractor.getSampleTime());
		extractor.selectTrack(VIDEO);
		assertEquals("a track selected later starts at its start", VIDEO, extractor.getSampleTrackIndex());
		assertEquals(0, extractor.getSampleTime());
		extractor.unselectTrack(VIDEO);
		extractor.unselectTrack(VIDEO);
		assertEquals("the other one keeps its place", time, extractor.getSampleTime());
		extractor.unselectTrack(AUDIO);
		assertAtItsEnd(extractor);
		extractor.selectTrack(AUDIO);
		extractor.selectTrack(VIDEO);
		assertEquals("of two at 0 the track selected first", AUDIO, extractor.getSampleTrackIndex());
		assertThrows(IllegalArgumentException.class, () -> extractor.selectTrack(2));
		assertThrows(IllegalArgumentException.class, () -> extractor.selectTrack(-1));
		assertThrows(IllegalArgumentException.class, () -> extractor.unselectTrack(2));
	}

	public void testReadingIntoBuffers() throws Exception {
		if (!extracts())
			return;
		MediaExtractor extractor = open(R.raw.clip_mp4, VIDEO);
		byte[] data = sample(extractor).data;
		int size = data.length;
		ByteBuffer slice = ((ByteBuffer)ByteBuffer.allocate(size + 20).position(7)).slice();
		for (ByteBuffer buffer : new ByteBuffer[] {ByteBuffer.allocateDirect(size + 5), ByteBuffer.allocate(size + 5), slice}) {
			buffer.position(3).limit(4);
			assertEquals(size, extractor.readSampleData(buffer, 5));
			assertEquals(5, buffer.position());
			assertEquals(5 + size, buffer.limit());
			byte[] got = new byte[size];
			buffer.get(got);
			assertTrue(Arrays.equals(data, got));
		}
		for (ByteBuffer small : new ByteBuffer[] {ByteBuffer.allocateDirect(size + 4), ByteBuffer.allocate(size + 4)}) {
			assertThrows(IllegalArgumentException.class, () -> extractor.readSampleData(small, 5));
			assertThrows(IllegalArgumentException.class, () -> extractor.readSampleData(small, size + 5));
			assertThrows(IllegalArgumentException.class, () -> extractor.readSampleData(small, -1));
			assertEquals("the sample stays", size, extractor.readSampleData(small, 4));
		}
	}

	private static void assertSeek(MediaExtractor extractor, long to, int mode, long wanted) {
		extractor.seekTo(to, mode);
		assertEquals("to " + to + " in mode " + mode, wanted, extractor.getSampleTime());
		assertEquals(wanted < 0 ? -1 : MediaExtractor.SAMPLE_FLAG_SYNC, extractor.getSampleFlags());
	}

	public void testSeeks() throws Exception {
		if (!extracts())
			return;
		MediaExtractor extractor = open(R.raw.clip_mp4, VIDEO);
		assertSeek(extractor, 500000, PREVIOUS, 400000);
		assertSeek(extractor, 500000, NEXT, 800000);
		assertSeek(extractor, 500000, CLOSEST, 400000);
		assertSeek(extractor, 700000, CLOSEST, 800000);
		for (int mode = PREVIOUS; mode <= CLOSEST; mode++)
			assertSeek(extractor, 400000, mode, 400000);
		assertSeek(extractor, 900000, PREVIOUS, 800000);
		assertSeek(extractor, 900000, NEXT, -1);
		assertAtItsEnd(extractor);
		assertSeek(extractor, 5000000, CLOSEST, 800000);
		assertTrue(extractor.advance());
		assertFalse(extractor.advance());
		assertSeek(extractor, 0, PREVIOUS, 0);
		assertSeek(extractor, 400000, PREVIOUS, 400000);
		assertSeek(extractor, -1, PREVIOUS, 400000); // no seek
		assertThrows(IllegalArgumentException.class, () -> extractor.seekTo(0, 3));
		assertThrows(IllegalArgumentException.class, () -> extractor.seekTo(0, -1));

		// each track goes to its own sync sample
		extractor.selectTrack(AUDIO);
		extractor.seekTo(500000, PREVIOUS);
		List<Sample> samples = samples(extractor);
		assertEquals(VIDEO, samples.get(0).track);
		assertEquals(400000, samples.get(0).time);
		Sample sound = null;
		for (Sample sample : samples)
			if (sound == null && sample.track == AUDIO)
				sound = sample;
		assertTrue("the sound's at " + sound.time, sound.time <= 500000 && sound.time > 500000 - 23220);
	}

	private static class Data extends MediaDataSource {
		final byte[] data;
		final CountDownLatch read = new CountDownLatch(1), closed = new CountDownLatch(1);

		Data(byte[] data) { // null: endless
			this.data = data;
		}

		@Override
		public int readAt(long position, byte[] buffer, int offset, int size) {
			read.countDown();
			if (data == null)
				return size;
			if (position >= data.length)
				return -1;
			int n = Math.min(size, data.length - (int)position);
			System.arraycopy(data, (int)position, buffer, offset, n);
			return n;
		}

		@Override
		public long getSize() {
			return data == null ? -1 : data.length;
		}

		@Override
		public void close() {
			closed.countDown();
		}
	}

	private static void assertTone(MediaExtractor extractor) {
		assertEquals(1, extractor.getTrackCount());
		extractor.selectTrack(0);
		assertTrue(samples(extractor).size() >= 44);
	}

	public void testSources() throws Exception {
		if (!extracts())
			return;
		byte[] tone = bytes(R.raw.tone_m4a);
		File file = file(tone), inside = file(new byte[1000], tone, new byte[1000]);
		MediaExtractor extractor = extractor();
		extractor.setDataSource(file.getPath());
		assertTone(extractor);
		extractor = extractor();
		extractor.setDataSource("file://" + file.getPath());
		assertTone(extractor);
		extractor = extractor();
		extractor.setDataSource(file.getPath(), Collections.singletonMap("X-Other", "ignored"));
		assertTone(extractor);
		extractor = extractor();
		try (FileInputStream in = new FileInputStream(file)) {
			extractor.setDataSource(in.getFD());
		}
		assertTone(extractor);
		extractor = extractor();
		try (FileInputStream in = new FileInputStream(inside)) {
			extractor.setDataSource(in.getFD(), 1000, tone.length);
		}
		assertTone(extractor);
		for (String uri : new String[] {file.toURI().toString(), "content://dev.dine.appcode.media.sounds/" + file.getName(),
		                                "android.resource://" + context().getPackageName() + "/" + R.raw.tone_m4a}) {
			extractor = extractor();
			extractor.setDataSource(context(), Uri.parse(uri), null);
			assertTone(extractor);
		}
		Data data = new Data(tone);
		extractor = extractor();
		extractor.setDataSource(data);
		assertTone(extractor);
		assertEquals(1, data.closed.getCount());
		extractor.release();
		assertEquals(0, data.closed.getCount());
	}

	public void testSourcesThatFail() throws Exception {
		MediaExtractor extractor = extractor();
		File broken = file(new byte[5000]);
		assertThrows(IOException.class, () -> extractor.setDataSource(broken.getPath()));
		assertThrows(IOException.class, () -> extractor.setDataSource("/no/such/file"));
		assertThrows(IOException.class, () -> extractor.setDataSource("http://127.0.0.1:1/tone.mp3"));
		assertThrows(IOException.class, () -> extractor.setDataSource(context(), Uri.parse("https://127.0.0.1:1/tone.mp3"), null));
		assertThrows(IllegalArgumentException.class, () -> extractor.setDataSource((String)null));
		assertThrows(IllegalArgumentException.class, () -> extractor.setDataSource((FileDescriptor)null));
		assertThrows(IllegalArgumentException.class, () -> extractor.setDataSource((MediaDataSource)null));
		Data data = new Data(new byte[5000]);
		assertThrows(IOException.class, () -> extractor.setDataSource(data));
		assertEquals("a source that failed is closed", 0, data.closed.getCount());

		assertEquals(0, extractor.getTrackCount());
		assertThrows(IllegalArgumentException.class, () -> extractor.getTrackFormat(0));
		assertThrows(IllegalArgumentException.class, () -> extractor.selectTrack(0));
		extractor.seekTo(0, PREVIOUS);
		assertAtItsEnd(extractor);
		if (!extracts())
			return;
		byte[] tone = bytes(R.raw.tone_m4a);
		extractor.setDataSource(file(tone).getPath());
		assertEquals("another source after it", 1, extractor.getTrackCount());
		Data second = new Data(tone);
		assertThrows(IOException.class, () -> extractor.setDataSource(second));
		assertEquals(0, second.closed.getCount());
		assertEquals("the first one stays", 1, extractor.getTrackCount());
	}

	// a tag of an Ogg file, which holds any bytes
	public void testALanguageThatIsNotUtf8() throws Exception {
		if (!extracts())
			return;
		MediaFormat format = open(R.raw.language).getTrackFormat(0);
		assertEquals("\ufffd", format.getString(MediaFormat.KEY_LANGUAGE));
	}

	public void testTheAppsCloseRunsWithoutALock() throws Exception {
		if (!extracts())
			return;
		MediaExtractor extractor = extractor();
		FutureTask<Boolean> asked = new FutureTask<>(() -> {
			assertThrows(IllegalStateException.class, extractor::getTrackCount);
			return true;
		});
		boolean[] answered = new boolean[1];
		extractor.setDataSource(new Data(bytes(R.raw.tone_m4a)) {
			@Override
			public void close() {
				new Thread(asked).start();
				try {
					answered[0] = asked.get(5, TimeUnit.SECONDS);
				} catch (Exception e) {
				}
			}
		});
		extractor.release();
		assertTrue(answered[0]);
	}

	public void testReleased() throws Exception {
		MediaExtractor extractor = MediaCodecList.getCodecCount() > 0 ? open(R.raw.clip_mp4, VIDEO) : extractor();
		assertNull(extractor.getPsshInfo());
		assertFalse(extractor.getSampleCryptoInfo(new MediaCodec.CryptoInfo()));
		assertEquals(-1, extractor.getCachedDuration());
		assertTrue(extractor.hasCacheReachedEndOfStream());
		assertTrue(extractor.getMetrics().isEmpty());
		extractor.release();
		extractor.release();
		Call[] calls = {
			extractor::getTrackCount,
			() -> extractor.getTrackFormat(0),
			() -> extractor.selectTrack(0),
			() -> extractor.unselectTrack(0),
			() -> extractor.seekTo(0, PREVIOUS),
			extractor::advance,
			() -> extractor.readSampleData(ByteBuffer.allocate(16), 0),
			extractor::getSampleTime,
			extractor::getSampleSize,
			extractor::getSampleFlags,
			extractor::getSampleTrackIndex,
			extractor::getPsshInfo,
			extractor::getCachedDuration,
			extractor::hasCacheReachedEndOfStream,
			extractor::getMetrics,
			() -> extractor.getSampleCryptoInfo(new MediaCodec.CryptoInfo()),
			() -> extractor.setDataSource(asset(R.raw.clip_mp4)),
			() -> extractor.setDataSource("/no/such/file"),
			() -> extractor.setDataSource(new Data(new byte[1])),
		};
		for (Call call : calls)
			assertThrows(IllegalStateException.class, call);
	}

	public void testReleaseWhileASourceIsRead() throws Exception {
		MediaExtractor extractor = extractor();
		Data endless = new Data(null);
		FutureTask<Void> reading = new FutureTask<>(() -> {
			assertThrows(IOException.class, () -> extractor.setDataSource(endless));
			return null;
		});
		new Thread(reading).start();
		assertTrue(endless.read.await(5, TimeUnit.SECONDS));
		extractor.release();
		reading.get(5, TimeUnit.SECONDS);
		assertEquals(0, endless.closed.getCount());
	}

	public void testAnAppsEndClosesItsExtractors() throws Exception {
		if (!extracts())
			return;
		int before = ATLTestHooks.openMediaExtractors();
		ATLLoadedApp other = ATLTestHooks.newApp(ATLLoadedApp.ofCurrentThread().pkg);
		String path = file(bytes(R.raw.tone_m4a)).getPath();
		FutureTask<MediaExtractor> made = new FutureTask<>(() -> {
			MediaExtractor extractor = extractor();
			extractor.setDataSource(path);
			extractor.selectTrack(0);
			return extractor;
		});
		new Thread(other.group, made).start();
		MediaExtractor theirs = made.get(5, TimeUnit.SECONDS), ours = open(R.raw.tone_m4a, 0);
		assertEquals(before + 2, ATLTestHooks.openMediaExtractors());
		ATLTestHooks.endApp(other);
		assertEquals("theirs is closed", before + 1, ATLTestHooks.openMediaExtractors());
		assertEquals(0, theirs.getTrackCount());
		assertAtItsEnd(theirs);
		theirs.release();
		assertEquals(45, samples(ours).size());
		ours.release();
		assertEquals(before, ATLTestHooks.openMediaExtractors());
	}

	// the usual loop of an app: each sample into the codec, each buffer out of it
	private void heard(int res, int track, int frames) throws Exception {
		MediaExtractor extractor = open(res, track);
		MediaFormat format = extractor.getTrackFormat(track);
		MediaCodec codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
		MediaCodecTest.Heard heard = new MediaCodecTest.Heard();
		try {
			codec.configure(format, null, null, 0);
			codec.start();
			boolean sent = false;
			long end = System.nanoTime() + 10 * 1000000000L;
			while (!heard.ended) {
				assertTrue("stuck", System.nanoTime() < end);
				int index = sent ? -1 : codec.dequeueInputBuffer(0);
				if (index >= 0) {
					int size = extractor.readSampleData(codec.getInputBuffer(index), 0);
					sent = size < 0;
					codec.queueInputBuffer(index, 0, sent ? 0 : size, sent ? 0 : extractor.getSampleTime(), sent ? EOS : 0);
					extractor.advance();
				}
				heard.take(codec, 1000);
			}
		} finally {
			codec.release();
		}
		assertEquals(44100, heard.rate);
		assertEquals(frames, heard.frames());
		assertTrue("tone " + heard.tone(), heard.tone() > 0.98);
	}

	public void testTheToneThroughACodec() throws Exception {
		if (!extracts())
			return;
		heard(R.raw.tone_m4a, 0, 45 * 1024);
		heard(R.raw.clip_mp4, soundTrack(open(R.raw.clip_mp4)), 45 * 1024);
		int packets = samples(open(R.raw.tone_mp3, 0)).size();
		heard(R.raw.tone_mp3, 0, packets * 1152);
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.appcode.media;

import static android.media.MediaMetadataRetriever.*;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.MediaCodecList;
import android.media.MediaDataSource;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

// On the tags_* files, which hold the same tags and a cover of 96 bytes. A build that takes no file apart
// (headless) refuses each source: there a test checks that and ends.
public class MediaMetadataRetrieverTest extends android.test.InstrumentationTestCase {
	private final MediaMetadataRetriever retriever = new MediaMetadataRetriever();
	private final List<File> files = new ArrayList<>();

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
	protected void tearDown() throws Exception {
		retriever.release();
		for (File file : files)
			file.delete();
		super.tearDown();
	}

	private Context context() {
		return getInstrumentation().getContext();
	}

	private void open(int res) throws IOException {
		try (AssetFileDescriptor fd = context().getResources().openRawResourceFd(res)) {
			retriever.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
		}
	}

	private boolean reads() {
		if (MediaCodecList.getCodecCount() > 0)
			return true;
		assertThrows(RuntimeException.class, () -> open(R.raw.tags_mp3));
		assertNull(retriever.extractMetadata(METADATA_KEY_DURATION));
		assertNull(retriever.getEmbeddedPicture());
		return false;
	}

	private byte[] bytes(int res) throws IOException {
		try (InputStream in = context().getResources().openRawResource(res)) {
			byte[] bytes = new byte[in.available()];
			assertEquals(bytes.length, in.read(bytes));
			return bytes;
		}
	}

	private File file(int res) throws IOException {
		File file = File.createTempFile("retriever", null, getInstrumentation().getTargetContext().getCacheDir());
		files.add(file);
		Files.write(file.toPath(), bytes(res));
		return file;
	}

	private int copied() {
		String[] names = new File(getInstrumentation().getTargetContext().getCacheDir(), "atl-media").list();
		return names == null ? 0 : names.length;
	}

	private void assertTags(String mime, String year, String track) {
		assertEquals(mime, retriever.extractMetadata(METADATA_KEY_MIMETYPE));
		assertEquals("Dine t\u00e4g", retriever.extractMetadata(METADATA_KEY_TITLE));
		assertEquals("An Artist", retriever.extractMetadata(METADATA_KEY_ARTIST));
		assertEquals("An Album", retriever.extractMetadata(METADATA_KEY_ALBUM));
		assertEquals("Another Artist", retriever.extractMetadata(METADATA_KEY_ALBUMARTIST));
		assertEquals("Test Genre", retriever.extractMetadata(METADATA_KEY_GENRE));
		assertEquals(year, retriever.extractMetadata(METADATA_KEY_YEAR));
		assertEquals(track, retriever.extractMetadata(METADATA_KEY_CD_TRACK_NUMBER));
		assertEquals("yes", retriever.extractMetadata(METADATA_KEY_HAS_AUDIO));
		assertNull(retriever.extractMetadata(METADATA_KEY_HAS_VIDEO));
		assertNull(retriever.extractMetadata(METADATA_KEY_VIDEO_WIDTH));
		assertNull(retriever.extractMetadata(METADATA_KEY_VIDEO_ROTATION));
	}

	public void testAnUnknownLength() throws Exception {
		if (!reads())
			return;
		byte[] flac = bytes(R.raw.tags_flac);
		// STREAMINFO's count of samples, 36 bits; 0: unknown
		flac[21] &= 0xf0;
		Arrays.fill(flac, 22, 26, (byte)0);
		File file = File.createTempFile("retriever", null, getInstrumentation().getTargetContext().getCacheDir());
		files.add(file);
		Files.write(file.toPath(), flac);
		retriever.setDataSource(file.getPath());
		assertEquals("Dine t\u00e4g", retriever.extractMetadata(METADATA_KEY_TITLE));
		assertEquals("0", retriever.extractMetadata(METADATA_KEY_DURATION));
	}

	public void testAnOnlySoundTracksBitRate() throws Exception {
		if (!reads())
			return;
		open(R.raw.tags_mp3);
		assertEquals("64000", retriever.extractMetadata(METADATA_KEY_BITRATE));
	}

	public void testTags() throws Exception {
		if (!reads())
			return;
		open(R.raw.tags_mp3);
		assertTags("audio/mpeg", "2019", "3/12");
		open(R.raw.tags_m4a);
		assertTags("audio/mp4", "2019-05-01", "3/0");
		open(R.raw.tags_ogg);
		assertTags("audio/ogg", "2019-05-01", "3/12");
		assertEquals("200", retriever.extractMetadata(METADATA_KEY_DURATION));
		assertEquals(96, retriever.getEmbeddedPicture().length);
		assertEquals("80000", retriever.extractMetadata(METADATA_KEY_BITRATE));
		open(R.raw.clip_turned);
		assertNull("the file before had one", retriever.getEmbeddedPicture());
		retriever.setDataSource(file(R.raw.tags_flac).getPath()); // the APK has it compressed
		assertTags("audio/flac", "2019-05-01", "3/12");
		assertEquals("its 11722 bytes over 0.2 s", "468880", retriever.extractMetadata(METADATA_KEY_BITRATE));
		byte[] picture = retriever.getEmbeddedPicture();
		assertEquals(96, picture.length);
		assertEquals("a PNG file", "PNG", new String(picture, 1, 3, "US-ASCII"));
		picture[1] = 0;
		assertEquals("the caller's own copy", 'P', retriever.getEmbeddedPicture()[1]);
		assertNull(retriever.extractMetadata(METADATA_KEY_COMPOSER));
		assertNull(retriever.extractMetadata(METADATA_KEY_XMP_LENGTH));
		assertNull(retriever.extractMetadata(-1));
	}

	public void testVideos() throws Exception {
		if (!reads())
			return;
		open(R.raw.clip_mp4);
		assertEquals("video/mp4", retriever.extractMetadata(METADATA_KEY_MIMETYPE));
		assertEquals("yes", retriever.extractMetadata(METADATA_KEY_HAS_AUDIO));
		assertEquals("yes", retriever.extractMetadata(METADATA_KEY_HAS_VIDEO));
		assertEquals("160", retriever.extractMetadata(METADATA_KEY_VIDEO_WIDTH));
		assertEquals("120", retriever.extractMetadata(METADATA_KEY_VIDEO_HEIGHT));
		assertEquals("0", retriever.extractMetadata(METADATA_KEY_VIDEO_ROTATION));
		assertEquals("the longest track's", "1045", retriever.extractMetadata(METADATA_KEY_DURATION));
		assertNull(retriever.extractMetadata(METADATA_KEY_TITLE));
		assertNull(retriever.getEmbeddedPicture());
		assertNull(retriever.getFrameAtTime());
		open(R.raw.clip_turned);
		assertEquals("90", retriever.extractMetadata(METADATA_KEY_VIDEO_ROTATION));
		assertEquals("160", retriever.extractMetadata(METADATA_KEY_VIDEO_WIDTH));
		assertNull(retriever.extractMetadata(METADATA_KEY_HAS_AUDIO));
	}

	public void testSources() throws Exception {
		if (!reads())
			return;
		assertNull("no source yet", retriever.extractMetadata(METADATA_KEY_DURATION));
		File tone = file(R.raw.tone_m4a);
		Call[] sources = {
		    () -> retriever.setDataSource(tone.getPath()),
		    () -> retriever.setDataSource("file://" + tone.getPath()),
		    () -> {
			    try (FileInputStream in = new FileInputStream(tone)) {
				    retriever.setDataSource(in.getFD());
			    }
		    },
		    () -> retriever.setDataSource(context(), Uri.parse("content://dev.dine.appcode.media.sounds/" + tone.getName())),
		    () -> retriever.setDataSource(context(), Uri.parse("android.resource://dev.dine.appcode.media/" + R.raw.tone_m4a)),
		    () -> retriever.setDataSource(new Data(bytes(R.raw.tone_m4a))),
		};
		for (int i = 0; i < sources.length; i++) {
			open(R.raw.clip_turned);
			sources[i].run();
			assertEquals("source " + i, "Dine tone", retriever.extractMetadata(METADATA_KEY_TITLE));
			assertEquals("1045", retriever.extractMetadata(METADATA_KEY_DURATION));
		}
		retriever.release();
		assertEquals("its copies are gone", 0, copied());
	}

	// as AOSP keeps one: an app may hand the same object to a player next
	public void testADataSourceStaysOpenUntilTheNextSource() throws Exception {
		Data refused = new Data(new byte[5000]);
		assertThrows(RuntimeException.class, () -> retriever.setDataSource(refused));
		assertTrue("one that failed is let go", refused.closed);
		if (!reads())
			return;
		Data first = new Data(bytes(R.raw.tone_m4a)), second = new Data(bytes(R.raw.tags_mp3));
		retriever.setDataSource(first);
		assertFalse(first.closed);
		retriever.setDataSource(second);
		assertTrue(first.closed);
		assertFalse(second.closed);
		assertEquals("2019", retriever.extractMetadata(METADATA_KEY_YEAR));
		assertFalse(second.closed);
		retriever.release();
		assertTrue(second.closed);
	}

	public void testAnExceptionOfASourcesCloseStaysInside() throws Exception {
		if (!reads())
			return;
		Data source = new Data(bytes(R.raw.tone_m4a)) {
			@Override
			public void close() {
				super.close();
				throw new IllegalStateException("close");
			}
		};
		retriever.setDataSource(source);
		open(R.raw.tags_mp3);
		assertTrue(source.closed);
		assertEquals("2019", retriever.extractMetadata(METADATA_KEY_YEAR));
		retriever.release();
	}

	public void testRefusedSources() throws Exception {
		if (reads())
			open(R.raw.tags_mp3);
		try (FileInputStream in = new FileInputStream(file(R.raw.tags_ogg))) {
			assertThrows(RuntimeException.class, () -> retriever.setDataSource(in.getFD(), 5000000, 10));
		}
		assertNull("not the file's before", retriever.extractMetadata(METADATA_KEY_TITLE));
		assertNull(retriever.getEmbeddedPicture());
		assertThrows(RuntimeException.class, () -> retriever.setDataSource(new Data(new byte[5000])));
		assertNull(retriever.extractMetadata(METADATA_KEY_DURATION));
		assertThrows(RuntimeException.class, () -> retriever.setDataSource(new Data(new byte[0])));
		assertThrows(IllegalArgumentException.class, () -> retriever.setDataSource("/nonexistent/sound.wav"));
		assertThrows(IllegalArgumentException.class, () -> retriever.setDataSource("http://localhost/a.mp3", new HashMap<>()));
		assertThrows(IllegalArgumentException.class, () -> retriever.setDataSource(context(), Uri.parse("http://localhost/a.mp3")));
		assertEquals("its copies are gone", 0, copied());
		retriever.release();
		assertThrows(IllegalStateException.class, () -> retriever.extractMetadata(METADATA_KEY_DURATION));
		assertThrows(IllegalStateException.class, () -> open(R.raw.tags_mp3));
	}

	private static class Data extends MediaDataSource {
		private final byte[] bytes;
		volatile boolean closed;

		Data(byte[] bytes) {
			this.bytes = bytes;
		}

		@Override
		public int readAt(long position, byte[] buffer, int offset, int size) {
			int n = (int)Math.min(size, bytes.length - position);
			if (n <= 0)
				return -1;
			System.arraycopy(bytes, (int)position, buffer, offset, n);
			return n;
		}

		@Override
		public long getSize() {
			return bytes.length;
		}

		@Override
		public void close() {
			closed = true;
		}
	}
}

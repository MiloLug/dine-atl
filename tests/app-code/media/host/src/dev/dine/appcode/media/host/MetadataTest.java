// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.host;

import android.content.Context;
import android.media.MediaMetadataRetriever;

import dev.dine.appcode.media.shared.Raw;

import java.io.File;
import java.nio.charset.StandardCharsets;

public class MetadataTest extends android.test.InstrumentationTestCase {
	private static final String TAGS = "Dine t\u00e4g|An Artist|An Album|Another Artist|Test Genre";
	private static final int[] TEXTS = {MediaMetadataRetriever.METADATA_KEY_MIMETYPE, MediaMetadataRetriever.METADATA_KEY_TITLE,
	                                    MediaMetadataRetriever.METADATA_KEY_ARTIST, MediaMetadataRetriever.METADATA_KEY_ALBUM,
	                                    MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST, MediaMetadataRetriever.METADATA_KEY_GENRE,
	                                    MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER,
	                                    MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO, MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO,
	                                    MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT,
	                                    MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION};

	/* AOSP's lengths, of the longest track with its padding, and bit rates: the single sound track's own, where its container
	 * names one, else the file's bits over its length. */
	private void check(String name, String texts, int length, int bitRate, boolean cover) throws Exception {
		Context context = getInstrumentation().getTargetContext();
		File file = Raw.file(context, name, Raw.bytes(context, name)); // the APK has a .flac compressed
		MediaMetadataRetriever retriever = new MediaMetadataRetriever();
		try {
			retriever.setDataSource(file.getPath());
			StringBuilder got = new StringBuilder();
			for (int key : TEXTS)
				got.append(got.length() > 0 ? "|" : "").append(retriever.extractMetadata(key));
			assertEquals(texts, got.toString());
			assertEquals("length", "" + length, retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
			assertEquals("bit rate", "" + bitRate, retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE));
			byte[] picture = retriever.getEmbeddedPicture();
			assertEquals("a cover", cover, picture != null);
			if (cover) {
				assertEquals(96, picture.length);
				assertEquals("PNG", new String(picture, 1, 3, StandardCharsets.US_ASCII));
			}
		} finally {
			retriever.release();
			file.delete();
		}
	}

	public void testM4a() throws Exception {
		check("tone_m4a", "audio/mp4|Dine tone|null|null|null|null|null|yes|null|null|null|null", 1045, 80405, false);
	}

	public void testATaggedMp3() throws Exception {
		check("tags_mp3", "audio/mpeg|" + TAGS + "|3/12|yes|null|null|null|null", 235, 64000, true);
	}

	public void testATaggedM4a() throws Exception {
		check("tags_m4a", "audio/mp4|" + TAGS + "|3/0|yes|null|null|null|null", 232, 53436, true);
	}

	public void testATaggedFlac() throws Exception {
		check("tags_flac", "audio/flac|" + TAGS + "|3/12|yes|null|null|null|null", 200, 468880, true);
	}

	public void testATaggedOgg() throws Exception {
		check("tags_ogg", "audio/ogg|" + TAGS + "|3/12|yes|null|null|null|null", 200, 80000, true);
	}

	public void testAVideo() throws Exception {
		check("clip_mp4", "video/mp4|null|null|null|null|null|null|yes|yes|160|120|0", 1045, 177571, false);
	}

	public void testATurnedVideo() throws Exception {
		check("clip_turned", "video/mp4|A turned clip|null|null|null|null|null|null|yes|160|120|90", 300, 99546, false);
	}

	private String extracted(String name, int key) throws Exception {
		Context context = getInstrumentation().getTargetContext();
		File file = Raw.file(context, name, Raw.bytes(context, name));
		MediaMetadataRetriever retriever = new MediaMetadataRetriever();
		try {
			retriever.setDataSource(file.getPath());
			return retriever.extractMetadata(key);
		} finally {
			retriever.release();
			file.delete();
		}
	}

	public void testTheYear() throws Exception {
		assertEquals("2019", extracted("tags_mp3", MediaMetadataRetriever.METADATA_KEY_YEAR));
		assertEquals("2019-05-01", extracted("tags_m4a", MediaMetadataRetriever.METADATA_KEY_YEAR));
		assertNull(extracted("tone_m4a", MediaMetadataRetriever.METADATA_KEY_YEAR));
	}

	// AOSP's parseVorbisComment: DATE and YEAR are keys of their own
	public void testAVorbisDateIsNoYear() throws Exception {
		for (String name : new String[] {"tags_flac", "tags_ogg"}) {
			assertEquals(name, "2019-05-01", extracted(name, MediaMetadataRetriever.METADATA_KEY_DATE));
			assertNull(name, extracted(name, MediaMetadataRetriever.METADATA_KEY_YEAR));
		}
	}
}

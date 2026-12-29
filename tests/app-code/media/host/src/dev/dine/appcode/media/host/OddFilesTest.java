// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.host;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;

import dev.dine.appcode.media.shared.Raw;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/* Files whose type doesn't show in the usual place. */
public class OddFilesTest extends android.test.InstrumentationTestCase {
	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	/* tone_mov.mov is wide, 8 bytes, mdat, 10510, and moov, whose stco has mdat's one chunk at 11421. */
	private static byte[] startingWith(byte[] mov, String atom) {
		ByteBuffer out = ByteBuffer.wrap(mov.clone());
		int chunk = 11421;
		if (atom.equals("moov")) {
			out.put(mov, 10518, mov.length - 10518).put(mov, 0, 10518);
			chunk -= 10518;
			out.putInt(chunk, mov.length - 10518 + 16);
		} else if (atom.equals("mdat")) {
			out.put(mov, 8, mov.length - 8).putInt(chunk - 8, 8);
			return Arrays.copyOf(out.array(), mov.length - 8);
		} else {
			out.position(4);
			out.put(atom.getBytes(StandardCharsets.US_ASCII));
		}
		return out.array();
	}

	/* An ID3v2.4 tag with a title in front. */
	private static byte[] tagged(byte[] file) {
		return ByteBuffer.allocate(file.length + 33)
		    .put("ID3".getBytes(StandardCharsets.US_ASCII)).put(new byte[] {4, 0, 0, 0, 0, 0, 23})
		    .put("TIT2".getBytes(StandardCharsets.US_ASCII)).put(new byte[] {0, 0, 0, 13, 0, 0, 3})
		    .put("Another tone".getBytes(StandardCharsets.US_ASCII)).put(file).array();
	}

	private void checkSamples(String what, byte[] bytes, int samples) throws Exception {
		File file = Raw.file(context(), what, bytes);
		MediaExtractor extractor = new MediaExtractor();
		try {
			extractor.setDataSource(file.getPath());
			extractor.selectTrack(0);
			int count = 1;
			while (extractor.advance())
				count++;
			assertEquals(what + ": samples", samples, count);
		} finally {
			extractor.release();
			file.delete();
		}
	}

	// AOSP's extractor knows an MP4 or QuickTime file by its ftyp atom
	public void testQuickTimeWithoutAnFtypAtomIsRefused() throws Exception {
		byte[] mov = Raw.bytes(context(), "tone_mov");
		for (String atom : new String[] {"free", "skip", "wide", "mdat", "moov"}) {
			File file = Raw.file(context(), "first-" + atom, startingWith(mov, atom));
			MediaExtractor extractor = new MediaExtractor();
			try {
				extractor.setDataSource(file.getPath());
				fail("opened a file that starts with " + atom);
			} catch (IOException e) {
			} finally {
				extractor.release();
				file.delete();
			}
		}
	}

	public void testAnId3TagInFront() throws Exception {
		ByteArrayOutputStream aac = new ByteArrayOutputStream();
		for (byte[] packet : Decoding.adts(Decoding.read(context(), "packets_aac"), 4, 2).packets)
			aac.write(packet);
		checkSamples("id3-aac", tagged(aac.toByteArray()), 45);

		byte[] flac = tagged(Raw.bytes(context(), "tags_flac"));
		checkSamples("id3-flac", flac, 9);
		File file = Raw.file(context(), "id3-flac", flac);
		MediaMetadataRetriever retriever = new MediaMetadataRetriever();
		retriever.setDataSource(file.getPath());
		assertEquals("audio/flac", retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE));
		// the tag's or the FLAC file's own
		String title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
		assertTrue(title, "Another tone".equals(title) || "Dine t\u00e4g".equals(title));
		assertEquals(96, retriever.getEmbeddedPicture().length);
		retriever.release();
		file.delete();
	}

	// AOSP's extractor decodes the file itself
	public void testAFlacFilesTrackIsPcm() throws Exception {
		File file = Raw.file(context(), "tags_flac", Raw.bytes(context(), "tags_flac")); // the APK has it compressed
		MediaExtractor extractor = new MediaExtractor();
		try {
			extractor.setDataSource(file.getPath());
			assertEquals("audio/raw", extractor.getTrackFormat(0).getString(MediaFormat.KEY_MIME));
		} finally {
			extractor.release();
			file.delete();
		}
	}

	private String tracks(String name) throws Exception {
		MediaExtractor extractor = new MediaExtractor();
		try (AssetFileDescriptor file = Raw.fd(context(), name)) {
			extractor.setDataSource(file);
			StringBuilder types = new StringBuilder();
			for (int i = 0; i < extractor.getTrackCount(); i++)
				types.append(i > 0 ? " " : "").append(extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME));
			return types.toString();
		} finally {
			extractor.release();
		}
	}

	public void testAVideosTracks() throws Exception {
		String types = tracks("clip_mp4");
		assertTrue(types, types.equals("video/avc audio/mp4a-latm") || types.equals("audio/mp4a-latm video/avc"));
	}

	public void testAVideoWithoutSound() throws Exception {
		assertEquals("video/avc", tracks("clip_silent"));
	}

	public void testAnOggFilesTrack() throws Exception {
		assertEquals("audio/vorbis", tracks("blip_ogg"));
	}
}

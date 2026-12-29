// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.host;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import dev.dine.appcode.media.shared.Raw;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/* Files that MediaExtractor takes apart: their packets decode to the files' 440 Hz tone, from the start and after a seek. */
public class ExtractorTest extends android.test.InstrumentationTestCase {
	private Context context;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
	}

	private MediaExtractor open(String name) throws IOException {
		MediaExtractor extractor = new MediaExtractor();
		try (AssetFileDescriptor file = Raw.fd(context, name)) {
			extractor.setDataSource(file);
		}
		return extractor;
	}

	/* csd: csd-0 and csd-1 in hex. whole, half: the frames from the start and from 0.5 s on; half 0: about half of them. seeks: where the modes
	 * (previous, next, closest) land for 0.5 s; none: a file without a table of its packets, whose seeks land near. */
	private void check(String file, String mime, int rate, String csd, long shortest, long longest, int whole, int half, Long... seeks) throws IOException {
		MediaExtractor extractor = open(file);
		int sound = 0;
		while (!extractor.getTrackFormat(sound).getString(MediaFormat.KEY_MIME).startsWith("audio/"))
			sound++;
		extractor.selectTrack(sound);
		MediaFormat format = extractor.getTrackFormat(sound);
		assertEquals(mime, format.getString(MediaFormat.KEY_MIME));
		assertEquals(rate, format.getInteger(MediaFormat.KEY_SAMPLE_RATE));
		assertEquals(csd, hex(format, "csd-0") + " " + hex(format, "csd-1"));
		long duration = format.getLong(MediaFormat.KEY_DURATION);
		assertTrue("duration " + duration, duration >= shortest && duration <= longest);

		boolean opus = mime.endsWith("/opus");
		MediaCodec codec = MediaCodec.createDecoderByType(mime);
		codec.configure(format, null, null, 0);
		codec.start();
		try {
			Decoding.play(codec, extractor, opus).check("whole", whole, rate, 440, 440);
			Long[] times = new Long[3];
			for (int mode = 0; mode < 3; mode++) {
				extractor.seekTo(500000, mode);
				times[mode] = extractor.getSampleTime();
			}
			if (seeks.length > 0)
				assertEquals(Arrays.asList(seeks), Arrays.asList(times));
			else
				assertTrue(Arrays.toString(times), times[0] <= 500000 && times[1] >= 500000 && Math.abs(times[2] - 500000) <= 1152 * 1000000L / rate);
			extractor.seekTo(5000000, MediaExtractor.SEEK_TO_NEXT_SYNC);
			assertEquals("past the end", -1, extractor.getSampleTime());
			if (seeks.length > 0)
				assertEquals("seeks that land elsewhere", 0, seeksOff(extractor));
			codec.flush();
			extractor.seekTo(500000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
			// MP3's first frames need data of the packets before
			Heard rest = Decoding.play(codec, extractor, opus);
			if (half == 0)
				assertTrue(rest.frames() + " of " + whole + " frames", rest.frames() > whole / 3 && rest.frames() < whole * 2 / 3);
			rest.checkFrom(4 * 1152, "half", half != 0 ? half : rest.frames(), rate, 440, 440);
		} finally {
			codec.release();
			extractor.release();
		}
	}

	private static String hex(MediaFormat format, String key) {
		ByteBuffer bytes = format.getByteBuffer(key);
		StringBuilder hex = new StringBuilder();
		for (int i = 0; bytes != null && i < bytes.remaining(); i++)
			hex.append(String.format("%02x", bytes.get(bytes.position() + i)));
		return hex.length() > 0 ? hex.toString() : "-";
	}

	/* Seeks all over the file that land elsewhere than the samples' times say, or lose one of the next samples. */
	private static int seeksOff(MediaExtractor extractor) {
		List<Long> times = new ArrayList<>();
		extractor.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
		do {
			times.add(extractor.getSampleTime());
		} while (extractor.advance());
		int off = 0, count = times.size();
		for (long to = 0; to < times.get(count - 1); to += 37000) {
			int before = 0;
			while (before + 1 < count && times.get(before + 1) <= to)
				before++;
			int after = times.get(before) == to ? before : before + 1;
			boolean nearer = times.get(after) - to <= to - times.get(before);
			int[] wanted = {before, after, nearer ? after : before}; // by the mode
			for (int mode = 0; mode < 3; mode++) {
				extractor.seekTo(to, mode);
				for (int i = wanted[mode]; i < wanted[mode] + 8; i++) {
					if (extractor.getSampleTime() != (i < count ? times.get(i) : -1)) {
						off++;
						break;
					}
					extractor.advance();
				}
			}
		}
		return off;
	}

	public void testAacInM4a() throws Exception {
		check("tone_m4a", "audio/mp4a-latm", 44100, "121056e500 -", 1044898, 1044898, 45 * 1024, 24 * 1024, 487619L, 510839L, 510839L);
	}

	public void testMp3() throws Exception {
		// the hosts guess its length each in its own way
		check("tone_mp3", "audio/mpeg", 44100, "- -", 1000000, 1999999, 40 * 1152, 0);
	}

	public void testTheSoundOfAVideo() throws Exception {
		check("clip_mp4", "audio/mp4a-latm", 44100, "121056e500 -", 1044898, 1044898, 45 * 1024, 24 * 1024, 487619L, 510839L, 510839L);
	}

	public void testHeAac() throws Exception {
		check("tone_he", "audio/mp4a-latm", 44100, "139056e5a0 -", 1160998, 1160998, 25 * 2048, 15 * 2048, 464399L, 510839L, 510839L);
	}

	// half: without the 80 ms of preroll
	public void testOpus() throws Exception {
		check("tone_opus", "audio/opus", 48000, "4f707573486561640102380180bb0000000000 a02e630000000000", 1020000, 1020000,
		      51 * 960 - 312, 22 * 960, 500000L, 500000L, 500000L);
	}

	public void testFlac() throws Exception {
		check("tone_flac", "audio/flac", 44100,
		      "664c6143800000221000100000038a00048a0ac442f00000ac44e3d5a52400c85f978eebd475ec8a10bf -", 1000000, 1000000,
		      44100, 44100 - 5 * 4096, 464399L, 557278L, 464399L);
	}

	/* A mono WAV file's samples are its frames from byte at on, the high 16 bits of each. */
	private void checkWav(String name, int at, int width, int frames) throws IOException {
		byte[] file = Raw.bytes(context, name);
		MediaExtractor extractor = open(name);
		extractor.selectTrack(0);
		int rate = extractor.getTrackFormat(0).getInteger(MediaFormat.KEY_SAMPLE_RATE);
		ByteBuffer samples = ByteBuffer.allocate(200000);
		int size = 0;
		do {
			assertEquals("the time of frame " + size / 2, size / 2 * 1000000L / rate, extractor.getSampleTime(), 1.0);
			size += extractor.readSampleData(samples, size);
		} while (extractor.advance());
		extractor.release();
		assertEquals(frames, size / 2);
		for (int i = 0; i < frames; i++) {
			int high = at + (i + 1) * width - 2;
			assertTrue("frame " + i, samples.get(2 * i) == file[high] && samples.get(2 * i + 1) == file[high + 1]);
		}
		int left = file.length - at - frames * width;
		assertTrue(left + " bytes left", left == 0 || left == 1); // the chunk's padding
	}

	public void testWavs() throws Exception {
		checkWav("blip_wav", 44, 2, 5512);
		checkWav("blip_wav24", 68, 3, 61740);
	}
}

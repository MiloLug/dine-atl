// SPDX-License-Identifier: MIT
package dev.dine.media;

import android.app.Activity;
import android.content.res.AssetFileDescriptor;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.os.Bundle;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/* For the media:codec rows: decodes the packets_*.bin files (make_packets.py), a 440 Hz tone each and one of
 * six channels with a tone of its own, then whole files that MediaExtractor takes apart, and plays nothing.
 * Lines start "media: codec <type> ". */
public class CodecActivity extends Activity {
	private static final int PACKET_US = 1000000; // apart in time, so a frame's time names its packet
	private static final long STUCK_US = 5000000;

	private static final class Stream {
		int rate, channels;
		byte[] csd;
		final List<byte[]> packets = new ArrayList<>();
	}

	private static final class Heard {
		final ByteArrayOutputStream pcm = new ByteArrayOutputStream();
		final StringBuilder by_channels = new StringBuilder();
		int rate, channels, frames, times_off;

		void end() {
			if (frames > 0)
				by_channels.append(" ").append(channels).append(":").append(frames);
			frames = 0;
		}
	}

	private static final int OPUS_PRE_SKIP = 312; // the files'
	private String type;
	private int packet_frames;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		new Thread(this::decodeAll).start();
	}

	private void decodeAll() {
		try {
			decode("aac", MediaFormat.MIMETYPE_AUDIO_AAC, read(R.raw.packets_aac), 1024);
			decode("he-aac", MediaFormat.MIMETYPE_AUDIO_AAC, read(R.raw.packets_he_aac), 2048);
			Stream implicit = read(R.raw.packets_he_aac);
			implicit.csd = new byte[] {0x13, (byte)0x90}; // names the core only: AAC-LC, 22050 Hz, stereo
			decode("he-aac-implicit", MediaFormat.MIMETYPE_AUDIO_AAC, implicit, 2048);
			decode("he-aac-adts", MediaFormat.MIMETYPE_AUDIO_AAC, adts(read(R.raw.packets_he_aac), 7, 2), 2048);
			decode("aac-adts", MediaFormat.MIMETYPE_AUDIO_AAC, adts(read(R.raw.packets_aac), 4, 2), 1024);
			decode("mp3", MediaFormat.MIMETYPE_AUDIO_MPEG, read(R.raw.packets_mp3), 1152);
			decode("opus", MediaFormat.MIMETYPE_AUDIO_OPUS, read(R.raw.packets_opus), 960);
			decode("opus-six", MediaFormat.MIMETYPE_AUDIO_OPUS, read(R.raw.packets_opus_six), 960);
			decode("flac", MediaFormat.MIMETYPE_AUDIO_FLAC, read(R.raw.packets_flac), 20000);
			change();
			extract("m4a", R.raw.tone_m4a);
			extract("mp3-file", R.raw.tone_mp3);
			extract("mp4", R.raw.clip_mp4);
			extract("he-aac-file", R.raw.tone_he);
			extract("opus-file", R.raw.tone_opus);
			extract("flac-file", R.raw.tone_flac);
			extractRaw("wav", R.raw.blip_wav, 44, 2);
			extractRaw("wav-24", R.raw.blip_wav24, 68, 3);
			count("ogg", R.raw.blip_ogg);
			count("silent", R.raw.clip_silent);
			startsOtherwise();
			describe("m4a", R.raw.tone_m4a);
			describe("tags-mp3", R.raw.tags_mp3);
			describe("tags-m4a", R.raw.tags_m4a);
			describe("tags-flac", R.raw.tags_flac);
			describe("tags-ogg", R.raw.tags_ogg);
			describe("mp4", R.raw.clip_mp4);
			describe("turned", R.raw.clip_turned);
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		MainActivity.log("codec done");
		runOnUiThread(this::finish);
	}

	private void log(String line) {
		MainActivity.log("codec " + type + " " + line);
	}

	private Stream read(int resource) throws IOException {
		Stream stream = new Stream();
		try (DataInputStream in = new DataInputStream(getResources().openRawResource(resource))) {
			stream.rate = in.readInt();
			stream.channels = in.readInt();
			stream.csd = new byte[in.readInt()];
			in.readFully(stream.csd);
			for (;;) {
				byte[] packet;
				try {
					packet = new byte[in.readInt()];
				} catch (EOFException e) {
					return stream;
				}
				in.readFully(packet);
				stream.packets.add(packet);
			}
		}
	}

	/* No csd: each packet has its own header, which names AAC-LC only; SBR shows in the data. */
	private static Stream adts(Stream stream, int rateIndex, int channels) {
		stream.csd = new byte[0];
		for (int i = 0; i < stream.packets.size(); i++) {
			byte[] packet = stream.packets.get(i);
			int size = packet.length + 7;
			stream.packets.set(i, ByteBuffer.allocate(size).put((byte)0xff).put((byte)0xf1).put((byte)(0x40 | rateIndex << 2)).put((byte)(channels << 6 | size >> 11))
			                          .put((byte)(size >> 3)).put((byte)((size & 7) << 5 | 0x1f)).put((byte)0xfc).put(packet).array());
		}
		return stream;
	}

	private void decode(String type, String mime, Stream stream, int packetFrames) throws IOException {
		this.type = type;
		packet_frames = packetFrames;
		MediaCodec codec;
		try {
			codec = MediaCodec.createDecoderByType(mime);
		} catch (IOException e) {
			log("IOException");
			return;
		}
		try {
			MediaFormat format = MediaFormat.createAudioFormat(mime, stream.rate, stream.channels);
			if (stream.csd.length > 0)
				format.setByteBuffer("csd-0", ByteBuffer.wrap(stream.csd));
			codec.configure(format, null, null, 0);
			codec.start();
			report("whole", play(codec, stream));
			codec.flush();
			report("flushed", play(codec, stream));

			// what a flush in the middle drops is not heard after it
			for (int i = 0; i < 3; i++)
				queue(codec, codec.dequeueInputBuffer(STUCK_US), stream.packets.get(i), i, 0);
			codec.flush();
			report("cut", play(codec, stream));

			byte[] junk = new byte[200];
			Arrays.fill(junk, (byte)0xff);
			// the others: ADTS headers that name more bytes than there are, and fewer than their own
			for (byte[] broken : new byte[][] {junk, {-1, (byte)0xf1, 0x50, (byte)0x83, -1, (byte)0xe0, 0}, {-1, (byte)0xf1, 0x50, (byte)0x80, 0, 0, 0}}) {
				stream.packets.set(stream.packets.size() / 2, broken);
				codec.flush();
				Heard heard = play(codec, stream);
				log("with a broken packet frames " + heard.pcm.size() / 2 / heard.channels);
			}
		} catch (IllegalStateException | IllegalArgumentException e) {
			log("failed " + e);
		} finally {
			codec.release();
		}
	}

	/* HE-AAC, whose decoder may hold frames back, then mono, then stereo in one ADTS stream; one header in it
	 * names no rate there is. */
	private void change() throws IOException {
		type = "aac-change";
		packet_frames = 2048;
		Stream stream = adts(read(R.raw.packets_he_aac), 7, 2);
		stream.packets.addAll(adts(read(R.raw.packets_aac_mono), 4, 1).packets);
		stream.packets.addAll(adts(read(R.raw.packets_aac), 4, 2).packets);
		byte[] wrong = stream.packets.get(5).clone();
		wrong[2] |= 0x3c;
		stream.packets.set(5, wrong);
		MediaCodec codec;
		try {
			codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
		} catch (IOException e) {
			log("IOException");
			return;
		}
		codec.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, stream.rate, 2), null, null, 0);
		codec.start();
		log("frames by channels" + play(codec, stream).by_channels);
		codec.release();
	}

	private MediaExtractor open(int resource) throws IOException {
		MediaExtractor extractor = new MediaExtractor();
		try (AssetFileDescriptor file = getResources().openRawResourceFd(resource)) {
			extractor.setDataSource(file);
		}
		return extractor;
	}

	private void count(String type, int resource) {
		this.type = type;
		try {
			MediaExtractor extractor = open(resource);
			log("tracks " + extractor.getTrackCount());
			extractor.release();
		} catch (IOException e) {
			log("IOException");
		}
	}

	/* Files whose type doesn't show in the usual place: QuickTime's without an ftyp atom, FLAC and AAC behind an ID3 tag. */
	private void startsOtherwise() throws IOException {
		byte[] mov = MainActivity.bytes(this, R.raw.tone_mov);
		for (String atom : new String[] {"free", "skip", "wide", "mdat", "moov"})
			samples("first-" + atom, startingWith(mov, atom));
		byte[] flac = tagged(MainActivity.bytes(this, R.raw.tags_flac));
		samples("id3-flac", flac);
		describe("id3-flac", flac);
		ByteArrayOutputStream aac = new ByteArrayOutputStream();
		for (byte[] packet : adts(read(R.raw.packets_aac), 4, 2).packets)
			aac.write(packet);
		samples("id3-aac", tagged(aac.toByteArray()));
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

	private void samples(String type, byte[] bytes) throws IOException {
		this.type = type;
		File file = file(bytes);
		MediaExtractor extractor = new MediaExtractor();
		try {
			extractor.setDataSource(file.getPath());
			extractor.selectTrack(0);
			int count = 1;
			while (extractor.advance())
				count++;
			log("samples " + count + " type " + extractor.getTrackFormat(0).getString(MediaFormat.KEY_MIME));
		} catch (IOException e) {
			log("IOException");
		}
		extractor.release();
		file.delete();
	}

	private File file(byte[] bytes) throws IOException {
		File file = new File(getCacheDir(), type);
		Files.write(file.toPath(), bytes);
		return file;
	}

	private void describe(String type, int resource) throws IOException {
		describe(type, MainActivity.bytes(this, resource));
	}

	/* As a file, since the APK has a .flac compressed. */
	private void describe(String type, byte[] bytes) throws IOException {
		this.type = type;
		File file = file(bytes);
		MediaMetadataRetriever retriever = new MediaMetadataRetriever();
		try {
			retriever.setDataSource(file.getPath());
			StringBuilder line = new StringBuilder("metadata");
			for (int key : new int[] {MediaMetadataRetriever.METADATA_KEY_MIMETYPE, MediaMetadataRetriever.METADATA_KEY_TITLE,
			                          MediaMetadataRetriever.METADATA_KEY_ARTIST, MediaMetadataRetriever.METADATA_KEY_ALBUM,
			                          MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST, MediaMetadataRetriever.METADATA_KEY_GENRE,
			                          MediaMetadataRetriever.METADATA_KEY_YEAR, MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER,
			                          MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO, MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO,
			                          MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT,
			                          MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION, MediaMetadataRetriever.METADATA_KEY_DURATION,
			                          MediaMetadataRetriever.METADATA_KEY_BITRATE})
				line.append(line.length() > 8 ? "|" : " ").append(retriever.extractMetadata(key));
			byte[] picture = retriever.getEmbeddedPicture();
			log(line + "|" + (picture == null ? "no cover" : "cover " + picture.length + " " + new String(picture, 1, 3, StandardCharsets.US_ASCII)));
		} catch (RuntimeException e) {
			log("metadata " + e.getClass().getSimpleName());
		}
		retriever.release();
		file.delete();
	}

	private void extract(String type, int resource) throws IOException {
		this.type = type;
		MediaExtractor extractor;
		try {
			extractor = open(resource);
		} catch (IOException e) {
			log("IOException");
			return;
		}
		int tracks = extractor.getTrackCount(), sound = 0;
		while (!extractor.getTrackFormat(sound).getString(MediaFormat.KEY_MIME).startsWith("audio/"))
			sound++;
		extractor.selectTrack(sound);
		MediaFormat format = extractor.getTrackFormat(sound);
		log("tracks " + tracks + " type " + format.getString(MediaFormat.KEY_MIME) + " rate " + format.getInteger(MediaFormat.KEY_SAMPLE_RATE) + " csd " + hex(format, "csd-0")
		    + " " + hex(format, "csd-1") + " duration " + format.getLong(MediaFormat.KEY_DURATION));
		MediaCodec codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
		codec.configure(format, null, null, 0);
		codec.start();
		report("whole", play(codec, extractor));
		long[] times = new long[4];
		for (int mode = 0; mode < 3; mode++) {
			extractor.seekTo(500000, mode);
			times[mode] = extractor.getSampleTime();
		}
		extractor.seekTo(5000000, MediaExtractor.SEEK_TO_NEXT_SYNC);
		times[3] = extractor.getSampleTime();
		log("seeks " + times[0] + " " + times[1] + " " + times[2] + " " + times[3]);
		log("seeks off " + seeksOff(extractor));
		codec.flush();
		extractor.seekTo(500000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
		report("half", play(codec, extractor), 4 * 1152); // MP3's first ones need data of the packets before
		codec.release();
		extractor.release();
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

	private Heard play(MediaCodec codec, MediaExtractor extractor) {
		boolean opus = type.startsWith("opus"); // MediaCodec leaves out its first frames, 6.5 ms or 80 ms
		Heard heard = new Heard();
		MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
		long first = extractor.getSampleTime();
		boolean more = true;
		do {
			int input = more ? codec.dequeueInputBuffer(0) : -1;
			if (input >= 0) {
				int size = extractor.readSampleData(codec.getInputBuffer(input), 0);
				more = size >= 0;
				codec.queueInputBuffer(input, 0, Math.max(size, 0), more ? extractor.getSampleTime() : 0, more ? 0 : MediaCodec.BUFFER_FLAG_END_OF_STREAM);
				extractor.advance();
			}
			int output = codec.dequeueOutputBuffer(info, input >= 0 ? 0 : STUCK_US);
			if (output >= 0) {
				MediaFormat format = codec.getOutputFormat(output);
				heard.rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
				heard.channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
				if (opus && heard.pcm.size() == 0)
					first = info.presentationTimeUs;
				long time = first + heard.pcm.size() / 2 / heard.channels * 1000000L / heard.rate;
				if (info.size > 0 && Math.abs(info.presentationTimeUs - time) > (opus ? 7000 : 100))
					heard.times_off++;
				byte[] bytes = new byte[info.size];
				codec.getOutputBuffer(output).get(bytes);
				heard.pcm.write(bytes, 0, bytes.length);
				codec.releaseOutputBuffer(output, false);
			} else if (output == MediaCodec.INFO_TRY_AGAIN_LATER && input < 0) {
				throw new IllegalStateException("stuck");
			}
		} while ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) == 0);
		return heard;
	}

	/* A mono WAV file's samples are its frames from byte at on, the high 16 bits of each. */
	private void extractRaw(String type, int resource, int at, int width) throws IOException {
		this.type = type;
		MediaExtractor extractor;
		try {
			extractor = open(resource);
		} catch (IOException e) {
			log("IOException");
			return;
		}
		extractor.selectTrack(0);
		int rate = extractor.getTrackFormat(0).getInteger(MediaFormat.KEY_SAMPLE_RATE);
		ByteBuffer frames = ByteBuffer.allocate(200000);
		int size = 0;
		boolean on_time = true;
		do {
			on_time &= Math.abs(extractor.getSampleTime() - size / 2 * 1000000L / rate) <= 1;
			size += extractor.readSampleData(frames, size);
		} while (extractor.advance());
		extractor.release();
		int different = 0;
		try (DataInputStream in = new DataInputStream(getResources().openRawResource(resource))) {
			in.readFully(new byte[at]);
			byte[] frame = new byte[width];
			for (int i = 0; i < size; i += 2) {
				in.readFully(frame);
				if (frames.get(i) != frame[width - 2] || frames.get(i + 1) != frame[width - 1])
					different++;
			}
			log("frames " + size / 2 + " different " + different + " left " + in.available() + " on-time " + on_time);
		}
	}

	private static void queue(MediaCodec codec, int index, byte[] packet, int number, int flags) {
		codec.getInputBuffer(index).put(packet);
		codec.queueInputBuffer(index, 0, packet.length, (long)number * PACKET_US, flags);
	}

	private Heard play(MediaCodec codec, Stream stream) {
		Heard heard = new Heard();
		MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
		int next = 0, count = stream.packets.size(), at = type.startsWith("opus") ? OPUS_PRE_SKIP : 0;
		do {
			int input = next < count ? codec.dequeueInputBuffer(0) : -1;
			if (input >= 0) {
				queue(codec, input, stream.packets.get(next), next, next == count - 1 ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
				next++;
			}
			int output = codec.dequeueOutputBuffer(info, input >= 0 ? 0 : STUCK_US);
			if (output >= 0) {
				MediaFormat format = codec.getOutputFormat(output);
				heard.rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
				int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
				if (channels != heard.channels)
					heard.end();
				heard.channels = channels;
				heard.frames += info.size / 2 / channels;
				byte[] bytes = new byte[info.size];
				codec.getOutputBuffer(output).get(bytes);
				heard.pcm.write(bytes, 0, bytes.length);
				// at the frame's place in its packet; the pre-skip, 6.5 ms, isn't counted in
				long time = (long)(at / packet_frames) * PACKET_US + at % packet_frames * 1000000L / heard.rate;
				if (info.size > 0 && Math.abs(info.presentationTimeUs - time) > 7000)
					heard.times_off++;
				at += info.size / 2 / heard.channels;
				codec.releaseOutputBuffer(output, false);
			} else if (output == MediaCodec.INFO_TRY_AGAIN_LATER && input < 0) {
				throw new IllegalStateException("stuck at packet " + next);
			}
		} while ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) == 0);
		heard.end();
		return heard;
	}

	/* Each channel's frequency in its middle, by the upward zero crossings, and how much of the first one's
	 * is one 440 Hz sine without a jump, in percent. */
	private void report(String what, Heard heard) {
		report(what, heard, heard.pcm.size() / 2 / heard.channels / 10);
	}

	private void report(String what, Heard heard, int from) {
		ShortBuffer pcm = ByteBuffer.wrap(heard.pcm.toByteArray()).order(ByteOrder.nativeOrder()).asShortBuffer();
		int frames = pcm.remaining() / heard.channels, n = frames * 9 / 10 - from;
		double re = 0, im = 0, all = 0, step = 2 * Math.PI * 440 / heard.rate;
		for (int i = 0; i < n; i++) {
			int x = pcm.get((from + i) * heard.channels);
			re += x * Math.cos(step * i);
			im += x * Math.sin(step * i);
			all += (double)x * x;
		}
		StringBuilder hz = new StringBuilder();
		for (int channel = 0; channel < heard.channels; channel++)
			hz.append(String.format(Locale.ROOT, " %.1f", hz(pcm, channel, heard.channels, from, n) * heard.rate));
		log(String.format(Locale.ROOT, "%s frames %d rate %d hz%s tone %.0f times-off %d", what, frames, heard.rate, hz,
		                  all / Math.max(n, 1) > 1000 * 1000 ? 200 * (re * re + im * im) / (n * all) : 0, heard.times_off));
	}

	// periods per frame
	private static double hz(ShortBuffer pcm, int channel, int channels, int from, int n) {
		double first = 0, last = 0;
		int periods = -1, before = 0;
		for (int i = from; i < from + n; i++) {
			int x = pcm.get(i * channels + channel);
			if (before < 0 && x >= 0) {
				last = i - (double)x / (x - before);
				if (periods++ < 0)
					first = last;
			}
			before = x;
		}
		return periods > 0 ? periods / (last - first) : 0;
	}
}

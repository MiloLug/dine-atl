package dev.dine.media;

import android.app.Activity;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Bundle;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/* For the media:codec rows: decodes the packets_*.bin files (make_packets.py), a 440 Hz tone each and one of
 * six channels with a tone of its own, and plays nothing. Lines start "media: codec <type> ". */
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
		ShortBuffer pcm = ByteBuffer.wrap(heard.pcm.toByteArray()).order(ByteOrder.nativeOrder()).asShortBuffer();
		int frames = pcm.remaining() / heard.channels, from = frames / 10, n = frames * 8 / 10;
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

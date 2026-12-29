// SPDX-License-Identifier: MIT
package dev.dine.appcode.media.host;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import dev.dine.appcode.media.shared.Raw;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/* The packets_*.bin files (make_packets.py), 440 Hz tones, through a decoder. */
public final class Decoding {
	private static final int PACKET_US = 1000000; // apart in time, so a frame's time names its packet
	private static final long STUCK_US = 5000000;
	private static final int OPUS_PRE_SKIP = 312; // the files'

	public static final class Stream {
		public int rate, channels;
		public boolean adts;
		public byte[] csd;
		public final List<byte[]> packets = new ArrayList<>();
	}

	private Decoding() {}

	public static Stream read(Context context, String name) throws IOException {
		Stream stream = new Stream();
		DataInputStream in = new DataInputStream(new ByteArrayInputStream(Raw.bytes(context, name)));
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

	/* No csd: each packet has its own header, which names AAC-LC only; SBR shows in the data. */
	public static Stream adts(Stream stream, int rateIndex, int channels) {
		stream.csd = new byte[0];
		stream.adts = true;
		for (int i = 0; i < stream.packets.size(); i++) {
			byte[] packet = stream.packets.get(i);
			int size = packet.length + 7;
			stream.packets.set(i, ByteBuffer.allocate(size).put((byte)0xff).put((byte)0xf1).put((byte)(0x40 | rateIndex << 2)).put((byte)(channels << 6 | size >> 11))
			                          .put((byte)(size >> 3)).put((byte)((size & 7) << 5 | 0x1f)).put((byte)0xfc).put(packet).array());
		}
		return stream;
	}

	public static MediaCodec decoder(String mime, Stream stream) throws IOException {
		MediaCodec codec = MediaCodec.createDecoderByType(mime);
		MediaFormat format = MediaFormat.createAudioFormat(mime, stream.rate, stream.channels);
		if (stream.csd.length > 0)
			format.setByteBuffer("csd-0", ByteBuffer.wrap(stream.csd));
		if (stream.adts)
			format.setInteger(MediaFormat.KEY_IS_ADTS, 1);
		codec.configure(format, null, null, 0);
		codec.start();
		return codec;
	}

	public static void queue(MediaCodec codec, byte[] packet, int number) {
		queue(codec, codec.dequeueInputBuffer(STUCK_US), packet, number, 0);
	}

	private static void queue(MediaCodec codec, int index, byte[] packet, int number, int flags) {
		codec.getInputBuffer(index).put(packet);
		codec.queueInputBuffer(index, 0, packet.length, (long)number * PACKET_US, flags);
	}

	private static byte[] output(MediaCodec codec, int index, MediaCodec.BufferInfo info) {
		byte[] bytes = new byte[info.size];
		codec.getOutputBuffer(index).get(bytes);
		codec.releaseOutputBuffer(index, false);
		return bytes;
	}

	// packetFrames: in one packet
	public static Heard play(MediaCodec codec, Stream stream, int packetFrames, boolean opus) {
		Heard heard = new Heard();
		MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
		int next = 0, count = stream.packets.size(), at = opus ? OPUS_PRE_SKIP : 0;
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
				// at the frame's place in its packet; the pre-skip, 6.5 ms, isn't counted in
				long time = (long)(at / packetFrames) * PACKET_US + at % packetFrames * 1000000L / heard.rate;
				if (info.size > 0 && Math.abs(info.presentationTimeUs - time) > 7000)
					heard.times_off++;
				at += info.size / 2 / channels;
				heard.add(output(codec, output, info), channels);
			} else if (output == MediaCodec.INFO_TRY_AGAIN_LATER && input < 0) {
				throw new AssertionError("stuck at packet " + next);
			}
		} while ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) == 0);
		heard.end();
		return heard;
	}

	// the selected track from where the extractor is; opus: MediaCodec leaves out its first frames, 6.5 ms or 80 ms
	public static Heard play(MediaCodec codec, MediaExtractor extractor, boolean opus) {
		Heard heard = new Heard();
		MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
		long first = extractor.getSampleTime();
		boolean more = true;
		do {
			int input = more ? codec.dequeueInputBuffer(0) : -1;
			if (input >= 0) {
				int size = extractor.readSampleData(codec.getInputBuffer(input), 0);
				more = size >= 0;
				codec.queueInputBuffer(input, 0, Math.max(size, 0), more ? extractor.getSampleTime() : 0,
				                       more ? 0 : MediaCodec.BUFFER_FLAG_END_OF_STREAM);
				extractor.advance();
			}
			int output = codec.dequeueOutputBuffer(info, input >= 0 ? 0 : STUCK_US);
			if (output >= 0) {
				MediaFormat format = codec.getOutputFormat(output);
				heard.rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
				int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
				if (opus && heard.pcm.size() == 0)
					first = info.presentationTimeUs;
				long time = first + heard.pcm.size() / 2 / channels * 1000000L / heard.rate;
				if (info.size > 0 && Math.abs(info.presentationTimeUs - time) > (opus ? 7000 : 100))
					heard.times_off++;
				heard.add(output(codec, output, info), channels);
			} else if (output == MediaCodec.INFO_TRY_AGAIN_LATER && input < 0) {
				throw new AssertionError("stuck");
			}
		} while ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) == 0);
		heard.end();
		return heard;
	}
}

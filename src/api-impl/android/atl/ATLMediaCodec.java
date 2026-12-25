/* Portions Copyright (C) 2018 The Android Open Source Project, from frameworks/av
 * media/codec2/components/opus/C2SoftOpusDec.cpp at android-17.0.0_r2, Apache License 2.0; see
 * licensing/AOSP.md. */
package android.atl;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * An audio decoder of the media slot (src/slots/media.h), for MediaCodec, which keeps its calls
 * apart. Buffers are direct. Once its app ended it takes every packet and gives nothing.
 */
public final class ATLMediaCodec {
	// enum media_codec_result
	public static final int OK = 0;
	public static final int WAIT = 1;
	public static final int END = 2;
	public static final int FAILED = 3;

	private static final String OPUS = "audio/opus";
	private static final byte[] OPUS_HEAD = "OpusHead".getBytes(StandardCharsets.US_ASCII);
	private static final int OPUS_RATE = 48000;
	private static final int OPUS_PREROLL = OPUS_RATE * 80 / 1000; // RFC 7845's

	private final String mime;
	private final int rate, channels; // the app's word
	private byte[] csd;
	private long codec;
	private final long[] answer = new long[4];

	// frames not to be heard, as AOSP's decoder drops them: at Opus's start, and after a flush
	private int delay, preroll, discard;
	private boolean fresh = true; // no packet since the open or the last flush
	private boolean flushed;

	/** What the last receive gave. */
	public int frames, frame_rate, frame_channels;
	public long pts_us;

	private ATLMediaCodec(String mime, int rate, int channels) {
		this.mime = mime;
		this.rate = rate;
		this.channels = channels;
	}

	/** The host's decoders, name and MIME type by turns; audio types only are for open. */
	public static native String[] types();

	/** csd: a MediaFormat's csd-0 to csd-2, null where it has none. Null: the host doesn't decode it. */
	public static ATLMediaCodec open(String mime, int rate, int channels, ByteBuffer... csd) {
		ATLMediaCodec codec = new ATLMediaCodec(mime, rate, channels);
		if (!codec.configure(csd[0]))
			return null;
		if (mime.equals(OPUS)) {
			codec.preroll = OPUS_PREROLL;
			if (csd[1] != null && csd[1].remaining() == 8)
				codec.delay = opusFrames(csd[1]);
			if (csd[2] != null && csd[2].remaining() == 8)
				codec.preroll = opusFrames(csd[2]);
		}
		return codec;
	}

	/* Copyright (C) 2018 The Android Open Source Project: C2SoftOpusDec.cpp's ns_to_samples */
	private static int opusFrames(ByteBuffer ns) {
		long frames = ns.duplicate().order(ByteOrder.nativeOrder()).getLong() * OPUS_RATE / 1000000000;
		return frames >= 0 && frames <= Integer.MAX_VALUE ? (int)frames : 0;
	}

	private static byte[] bytes(ByteBuffer buffer) {
		byte[] bytes = new byte[buffer.remaining()];
		buffer.duplicate().get(bytes);
		return bytes;
	}

	private boolean isOpusHead(byte[] bytes) {
		return bytes.length >= 19 && Arrays.equals(Arrays.copyOf(bytes, OPUS_HEAD.length), OPUS_HEAD);
	}

	/** Whether codec data that came as an input buffer has to go to configure: new, and csd-0. */
	public boolean wants(ByteBuffer config) {
		byte[] bytes = bytes(config);
		return bytes.length > 0 && !Arrays.equals(bytes, csd) && (!mime.equals(OPUS) || isOpusHead(bytes));
	}

	/** Starts anew with this csd-0; false: the host doesn't take it. */
	public boolean configure(ByteBuffer config) {
		close();
		csd = config != null ? bytes(config) : null;
		if (mime.equals(OPUS) && csd != null && isOpusHead(csd))
			delay = (csd[10] & 0xff) | (csd[11] & 0xff) << 8;
		discard = 0;
		fresh = true;
		flushed = false;
		codec = nativeOpen(mime, rate, channels, csd);
		return codec != 0;
	}

	/* Copyright (C) 2018 The Android Open Source Project: C2SoftOpusDec.cpp's pre-skip after a flush */
	/** Sends the bytes between packet's position and limit: OK, WAIT or FAILED. */
	public int send(ByteBuffer packet, long pts_us) {
		int result = nativeSend(codec, packet, packet.position(), packet.remaining(), pts_us);
		if (result != WAIT && fresh) {
			discard = flushed && pts_us != 0 ? preroll : delay;
			fresh = false;
		}
		return result;
	}

	/* Copyright (C) 2018 The Android Open Source Project: C2SoftOpusDec.cpp's dropped samples */
	/** Puts frames at the start of pcm: OK, WAIT, END or FAILED. */
	public int receive(ByteBuffer pcm) {
		for (;;) {
			int result = nativeReceive(codec, pcm, answer);
			if (result != OK)
				return result;
			frames = (int)answer[0];
			pts_us = answer[1];
			frame_rate = (int)answer[2];
			frame_channels = (int)answer[3];
			if (discard == 0)
				return OK;
			int dropped = Math.min(discard, frames);
			discard -= dropped;
			frames -= dropped;
			if (frames == 0)
				continue;
			byte[] rest = new byte[frames * frame_channels * 2];
			ByteBuffer view = pcm.duplicate();
			view.clear().position(dropped * frame_channels * 2);
			view.get(rest);
			view.rewind();
			view.put(rest);
			return OK;
		}
	}

	/** No packet follows until a flush: receive gives what is left, then END. */
	public void drain() {
		nativeDrain(codec);
	}

	public void flush() {
		nativeFlush(codec);
		discard = 0;
		fresh = flushed = true;
	}

	public void close() {
		if (codec != 0)
			nativeClose(codec);
		codec = 0;
	}

	private static native long nativeOpen(String mime, int rate, int channels, byte[] csd);
	private static native int nativeSend(long codec, ByteBuffer packet, int offset, int size, long pts_us);
	private static native int nativeReceive(long codec, ByteBuffer pcm, long[] answer); // frames, pts, rate, channels
	private static native void nativeDrain(long codec);
	private static native void nativeFlush(long codec);
	private static native void nativeClose(long codec);
}

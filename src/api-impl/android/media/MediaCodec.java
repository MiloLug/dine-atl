/* Portions Copyright (C) 2012 The Android Open Source Project, from media/java/android/media/MediaCodec.java
 * at android-security-10.0.0_r75, Apache License 2.0; see doc/AOSP.md. */
package android.media;

import android.os.Bundle;
import android.system.OsConstants;
import android.util.Log;
import android.view.Surface;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;

/**
 * A decoder over FFmpeg (src/api-impl-jni/media/android_media_MediaCodec.c, gtk only), with the
 * buffer queues here. Codec names are MediaCodecList's.
 */
public final class MediaCodec {
	private static final String TAG = "MediaCodec";

	public static final int BUFFER_FLAG_SYNC_FRAME = 1;
	public static final int BUFFER_FLAG_KEY_FRAME = 1;
	public static final int BUFFER_FLAG_CODEC_CONFIG = 2;
	public static final int BUFFER_FLAG_END_OF_STREAM = 4;
	public static final int BUFFER_FLAG_PARTIAL_FRAME = 8;

	public static final int CONFIGURE_FLAG_ENCODE = 1;

	public static final int CRYPTO_MODE_UNENCRYPTED = 0;
	public static final int CRYPTO_MODE_AES_CTR = 1;
	public static final int CRYPTO_MODE_AES_CBC = 2;

	public static final int INFO_TRY_AGAIN_LATER = -1;
	public static final int INFO_OUTPUT_FORMAT_CHANGED = -2;
	public static final int INFO_OUTPUT_BUFFERS_CHANGED = -3;

	public static final int VIDEO_SCALING_MODE_SCALE_TO_FIT = 1;
	public static final int VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING = 2;

	private static final int BUFFER_COUNT = 4;
	private static final int AUDIO_INPUT_SIZE = 64 * 1024;
	private static final int VIDEO_INPUT_SIZE = 1024 * 1024;
	// one decoded frame: 120 ms of 48 kHz stereo 16-bit PCM is 23,040 bytes, and the native write is unbounded
	private static final int OUTPUT_SIZE = 64 * 1024;

	private final String name;
	private long codec;
	private boolean video;
	private boolean surface;
	private MediaFormat format;
	private ByteBuffer[] input_buffers;
	private ByteBuffer[] output_buffers;
	private final ArrayDeque<Integer> free_inputs = new ArrayDeque<>();
	private final ArrayDeque<Integer> free_outputs = new ArrayDeque<>();
	// an input the decoder refused because it was full, sent again before anything else
	private int pending = -1;
	private long pending_time_us;
	private boolean pending_eos;
	private boolean started;

	private MediaCodec(String name) throws IOException {
		this.name = name;
		codec = construct(name);
	}

	// the native ends the process on a name FFmpeg lacks, so only MediaCodecList's names reach it
	private long construct(String name) throws IOException {
		try {
			return native_constructor(name);
		} catch (UnsatisfiedLinkError e) {
			throw new IOException("no codecs in this build", e);
		}
	}

	private static MediaCodecInfo find(String name, String type) {
		for (int i = 0; i < MediaCodecList.getCodecCount(); i++) {
			MediaCodecInfo info = MediaCodecList.getCodecInfoAt(i);
			if (name != null && info.getName().equals(name))
				return info;
			if (type != null)
				for (String supported : info.getSupportedTypes())
					if (supported.equalsIgnoreCase(type))
						return info;
		}
		return null;
	}

	public static MediaCodec createByCodecName(String name) throws IOException {
		if (name == null || find(name, null) == null)
			throw new IllegalArgumentException("no codec named " + name);
		return new MediaCodec(name);
	}

	public static MediaCodec createDecoderByType(String type) throws IOException {
		if (type == null)
			throw new IllegalArgumentException("type is null");
		MediaCodecInfo info = find(null, type);
		if (info == null)
			throw new IOException("no decoder for " + type);
		return new MediaCodec(info.getName());
	}

	public static MediaCodec createEncoderByType(String type) throws IOException {
		throw new IOException("no encoder for " + type);
	}

	public synchronized void configure(MediaFormat format, Surface surface, MediaCrypto crypto, int flags) {
		if (codec == 0)
			throw new IllegalStateException("released");
		if ((flags & CONFIGURE_FLAG_ENCODE) != 0)
			throw new IllegalArgumentException("not an encoder");
		video = find(name, null).getSupportedTypes()[0].startsWith("video/");
		int input_size = format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 0);
		if (video) {
			// the native shows frames only in a SurfaceView's widget
			if (surface == null || surface.widget == 0)
				throw new IllegalArgumentException("video decoding needs the Surface of a SurfaceView (ATL-301)");
			native_configure_video(codec, csd(format, "csd-0"), csd(format, "csd-1"), surface);
			this.surface = true;
			if (input_size <= 0)
				input_size = Math.max(VIDEO_INPUT_SIZE, format.getInteger(MediaFormat.KEY_WIDTH, 0) * format.getInteger(MediaFormat.KEY_HEIGHT, 0) * 3 / 2);
		} else {
			if (!format.containsKey(MediaFormat.KEY_SAMPLE_RATE))
				throw new IllegalArgumentException("no " + MediaFormat.KEY_SAMPLE_RATE);
			int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 0);
			// the native ends the process on other counts
			if (channels != 1 && channels != 2)
				throw new IllegalArgumentException("unsupported channel count " + channels);
			native_configure_audio(codec, csd(format, "csd-0"), format.getInteger(MediaFormat.KEY_SAMPLE_RATE), channels);
			if (input_size <= 0)
				input_size = AUDIO_INPUT_SIZE;
		}
		this.format = format;
		input_buffers = new ByteBuffer[BUFFER_COUNT];
		output_buffers = new ByteBuffer[BUFFER_COUNT];
		for (int i = 0; i < BUFFER_COUNT; i++) {
			input_buffers[i] = ByteBuffer.allocateDirect(input_size);
			output_buffers[i] = ByteBuffer.allocateDirect(OUTPUT_SIZE);
		}
	}

	private static ByteBuffer csd(MediaFormat format, String key) {
		ByteBuffer buffer = format.containsKey(key) ? format.getByteBuffer(key) : null;
		return buffer != null ? buffer.duplicate() : null;
	}

	public synchronized void start() {
		if (input_buffers == null)
			throw new IllegalStateException("not configured");
		native_start(codec);
		returnAllBuffers();
		started = true;
	}

	private void returnAllBuffers() {
		free_inputs.clear();
		free_outputs.clear();
		for (int i = 0; i < BUFFER_COUNT; i++) {
			free_inputs.add(i);
			free_outputs.add(i);
		}
		pending = -1;
	}

	// video output buffers hold a frame until released; dropping it frees it
	private void dropHeldFrames() {
		if (!video || output_buffers == null)
			return;
		for (int i = 0; i < BUFFER_COUNT; i++) {
			if (free_outputs.contains(i))
				continue;
			output_buffers[i].clear();
			native_releaseOutputBuffer(codec, output_buffers[i], false, 0);
		}
	}

	/** Back to the state after construction: FFmpeg's context can't be opened twice, so it is made anew. */
	public synchronized void stop() {
		if (codec == 0)
			throw new IllegalStateException("released");
		dropHeldFrames();
		native_release(codec);
		codec = 0;
		started = false;
		input_buffers = output_buffers = null;
		try {
			codec = construct(name);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	public synchronized void flush() {
		checkStarted();
		dropHeldFrames();
		native_flush(codec);
		returnAllBuffers();
	}

	public synchronized void release() {
		if (codec == 0)
			return;
		dropHeldFrames();
		native_release(codec);
		codec = 0;
		started = false;
	}

	private void checkStarted() {
		if (!started)
			throw new IllegalStateException("not started");
	}

	public ByteBuffer[] getInputBuffers() {
		checkStarted();
		return input_buffers;
	}

	public ByteBuffer[] getOutputBuffers() {
		checkStarted();
		return output_buffers;
	}

	public synchronized ByteBuffer getInputBuffer(int index) {
		checkStarted();
		if (index < 0 || index >= BUFFER_COUNT || free_inputs.contains(index) || index == pending)
			return null;
		input_buffers[index].clear();
		return input_buffers[index];
	}

	/** Null for a codec that renders to a Surface, as in AOSP. */
	public synchronized ByteBuffer getOutputBuffer(int index) {
		checkStarted();
		if (surface || index < 0 || index >= BUFFER_COUNT || free_outputs.contains(index))
			return null;
		return output_buffers[index];
	}

	public synchronized int dequeueInputBuffer(long timeoutUs) {
		checkStarted();
		sendPending();
		if (pending >= 0 || free_inputs.isEmpty())
			return INFO_TRY_AGAIN_LATER;
		int index = free_inputs.poll();
		input_buffers[index].clear();
		return index;
	}

	public synchronized void queueInputBuffer(int index, int offset, int size, long presentationTimeUs, int flags) {
		checkStarted();
		if (index < 0 || index >= BUFFER_COUNT || free_inputs.contains(index) || index == pending)
			throw new IllegalStateException("input buffer " + index + " is not dequeued");
		ByteBuffer buffer = input_buffers[index];
		buffer.limit(offset + size).position(offset);
		pending = index;
		pending_time_us = presentationTimeUs;
		pending_eos = (flags & BUFFER_FLAG_END_OF_STREAM) != 0;
		sendPending();
	}

	// the native returns FFmpeg's AVERROR(EAGAIN) when the decoder holds output to be taken first
	private void sendPending() {
		if (pending < 0)
			return;
		ByteBuffer buffer = input_buffers[pending];
		if (buffer.hasRemaining()) {
			int ret = native_queueInputBuffer(codec, buffer, pending_time_us);
			if (ret == -OsConstants.EAGAIN)
				return;
			buffer.position(buffer.limit());
		}
		if (pending_eos && native_queueInputBuffer(codec, null, 0) == -OsConstants.EAGAIN)
			return;
		free_inputs.add(pending);
		pending = -1;
	}

	public synchronized int dequeueOutputBuffer(BufferInfo info, long timeoutUs) {
		checkStarted();
		sendPending();
		Integer index = free_outputs.peek();
		if (index == null)
			return INFO_TRY_AGAIN_LATER;
		ByteBuffer buffer = output_buffers[index];
		buffer.clear();
		if (native_dequeueOutputBuffer(codec, buffer, info) != 0)
			return INFO_TRY_AGAIN_LATER;
		free_outputs.poll();
		buffer.limit(info.offset + info.size).position(info.offset);
		sendPending();
		return index;
	}

	public void releaseOutputBuffer(int index, boolean render) {
		releaseOutputBuffer(index, render, 0);
	}

	/** renderTimestampNs: System.nanoTime() at which the frame is shown. */
	public void releaseOutputBuffer(int index, long renderTimestampNs) {
		releaseOutputBuffer(index, true, renderTimestampNs);
	}

	private synchronized void releaseOutputBuffer(int index, boolean render, long time_ns) {
		checkStarted();
		if (index < 0 || index >= BUFFER_COUNT || free_outputs.contains(index))
			throw new IllegalStateException("output buffer " + index + " is not dequeued");
		ByteBuffer buffer = output_buffers[index];
		buffer.clear();
		native_releaseOutputBuffer(codec, buffer, render, time_ns);
		free_outputs.add(index);
	}

	public synchronized MediaFormat getOutputFormat() {
		if (format == null)
			throw new IllegalStateException("not configured");
		if (video)
			return format;
		MediaFormat output = MediaFormat.createAudioFormat("audio/raw", format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
		                                                   format.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
		output.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
		return output;
	}

	public void setVideoScalingMode(int mode) {}

	public void setOutputSurface(Surface surface) {
		Log.w(TAG, "setOutputSurface: frames stay on the first Surface (ATL-301)");
	}

	public void setParameters(Bundle params) {}

	@Override
	protected void finalize() throws Throwable {
		try {
			release();
		} finally {
			super.finalize();
		}
	}

	/* Copyright (C) 2012 The Android Open Source Project */
	public final static class BufferInfo {
		public int offset;
		public int size;
		public long presentationTimeUs;
		public int flags;

		public void set(int newOffset, int newSize, long newTimeUs, int newFlags) {
			offset = newOffset;
			size = newSize;
			presentationTimeUs = newTimeUs;
			flags = newFlags;
		}

		public BufferInfo dup() {
			BufferInfo copy = new BufferInfo();
			copy.set(offset, size, presentationTimeUs, flags);
			return copy;
		}
	}

	/* Copyright (C) 2012 The Android Open Source Project */
	public final static class CryptoInfo {
		public int numSubSamples;
		public int[] numBytesOfClearData;
		public int[] numBytesOfEncryptedData;
		public byte[] key;
		public byte[] iv;
		public int mode;
		private final Pattern zeroPattern = new Pattern(0, 0);
		private Pattern pattern;

		public final static class Pattern {
			private int mEncryptBlocks;
			private int mSkipBlocks;

			public Pattern(int blocksToEncrypt, int blocksToSkip) {
				set(blocksToEncrypt, blocksToSkip);
			}

			public void set(int blocksToEncrypt, int blocksToSkip) {
				mEncryptBlocks = blocksToEncrypt;
				mSkipBlocks = blocksToSkip;
			}

			public int getSkipBlocks() {
				return mSkipBlocks;
			}

			public int getEncryptBlocks() {
				return mEncryptBlocks;
			}
		}

		public void set(int newNumSubSamples, int[] newNumBytesOfClearData, int[] newNumBytesOfEncryptedData,
		                byte[] newKey, byte[] newIV, int newMode) {
			numSubSamples = newNumSubSamples;
			numBytesOfClearData = newNumBytesOfClearData;
			numBytesOfEncryptedData = newNumBytesOfEncryptedData;
			key = newKey;
			iv = newIV;
			mode = newMode;
			pattern = zeroPattern;
		}

		public void setPattern(Pattern newPattern) {
			pattern = newPattern;
		}
	}

	public interface OnFrameRenderedListener {
		public void onFrameRendered(MediaCodec codec, long presentationTimeUs, long nanoTime);
	}

	private native long native_constructor(String name);
	private native void native_configure_audio(long codec, ByteBuffer extradata, int sampleRate, int channels);
	private native void native_configure_video(long codec, ByteBuffer csd0, ByteBuffer csd1, Surface surface);
	private native void native_start(long codec);
	private native int native_queueInputBuffer(long codec, ByteBuffer buffer, long presentationTimeUs);
	private native int native_dequeueOutputBuffer(long codec, ByteBuffer buffer, BufferInfo info);
	private native void native_releaseOutputBuffer(long codec, ByteBuffer buffer, boolean render, long presentationTimeNs);
	private native void native_flush(long codec);
	private native void native_release(long codec);
}

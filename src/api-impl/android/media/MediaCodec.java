/* Portions Copyright (C) 2012 The Android Open Source Project, from media/java/android/media/MediaCodec.java
 * at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.media;

import android.atl.ATLLoadedApp;
import android.atl.ATLMediaCodec;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.system.OsConstants;
import android.util.Log;
import android.view.Surface;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.IntSupplier;

/**
 * The buffer queues of a decoder: the media slot's for audio (ATLMediaCodec), FFmpeg's natives for
 * video (src/api-impl-jni/media/android_media_MediaCodec.c, gtk only). A decoder works inside the
 * calls that hand it a buffer, input or output. Codec names are MediaCodecList's.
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
	// a verbatim FLAC block of 16384 24-bit stereo frames is 98 KB
	private static final int AUDIO_INPUT_SIZE = 128 * 1024;
	private static final int VIDEO_INPUT_SIZE = 1024 * 1024;
	private static final int OUTPUT_SIZE = 64 * 1024;
	private static final int UNKNOWN_ERROR = 0x80000000; // utils/Errors.h

	/** What decodes; its calls run under lock. */
	private interface Decoder {
		/** The bytes from packet's position to its limit: ATLMediaCodec.OK, WAIT or FAILED. */
		int send(ByteBuffer packet, long time_us);
		/** No packet follows until a flush; false: not taken, frames are to be received first. */
		boolean drain();
		/** Fills output and info but its flags: ATLMediaCodec's results. */
		int receive(ByteBuffer output, BufferInfo info);
		void flush();
		void close();
	}

	private enum State {
		INITIALIZED,
		CONFIGURED,
		STARTED,
		FLUSHED,
		RELEASED,
	}

	private static final class Input {
		final int index;
		final ByteBuffer data;
		final long time_us;
		final int flags;
		boolean sent;

		Input(int index, ByteBuffer data, long time_us, int flags) {
			this.index = index;
			this.data = data;
			this.time_us = time_us;
			this.flags = flags;
		}
	}

	private static final class Output {
		final int index;
		final BufferInfo info;
		final MediaFormat format;
		final boolean frame; // else only the end of the stream

		Output(int index, BufferInfo info, MediaFormat format, boolean frame) {
			this.index = index;
			this.info = info;
			this.format = format;
			this.frame = frame;
		}
	}

	private interface Event {
		void send(Callback callback);
	}

	private static final Set<MediaCodec> live = Collections.newSetFromMap(new WeakHashMap<>()); // under itself

	private final ATLLoadedApp app = ATLLoadedApp.ofCurrentThread();
	private final MediaCodecInfo codec_info;
	private final boolean video;
	private final Handler own_handler; // on the creating thread's Looper, else the main one

	private final Object lock = new Object(); // everything below; notified when a buffer may have come
	private State state = State.INITIALIZED;
	private Decoder decoder;
	private Callback callback; // null: the dequeue calls
	private Handler handler;
	private int generation; // an event posted in an earlier one is stale
	private CodecException error;

	private MediaFormat format;
	private boolean surface;
	private ByteBuffer[] input_buffers;
	private ByteBuffer[] output_buffers;
	private final ArrayDeque<Integer> free_inputs = new ArrayDeque<>();
	private final ArrayDeque<Integer> free_outputs = new ArrayDeque<>();
	private final boolean[] held_inputs = new boolean[BUFFER_COUNT]; // the app's
	private final Output[] held_outputs = new Output[BUFFER_COUNT];
	private final ArrayDeque<Input> queued = new ArrayDeque<>();
	private final ArrayDeque<Output> ready = new ArrayDeque<>();
	private boolean draining; // no packet goes in until the decoder is empty
	private boolean ended;    // the buffer with the end of the stream was given
	private boolean decoded;  // a frame came since configure
	private MediaFormat decoded_format; // the last frame's, a new object at each change
	private MediaFormat told_format;    // the one the app heard of last
	private MediaFormat posted_format;  // with a callback: the one it hears of next

	private MediaCodec(MediaCodecInfo info) {
		codec_info = info;
		video = info.getSupportedTypes()[0].startsWith("video/");
		Looper looper = Looper.myLooper() != null ? Looper.myLooper() : Looper.getMainLooper();
		own_handler = looper != null ? new Handler(looper) : null;
		synchronized (live) {
			live.add(this);
		}
	}

	/** @hide From C, once app's decoders are closed: a dequeue call that waits throws, as each later one. */
	public static void atlAppEnded(ATLLoadedApp app) {
		List<MediaCodec> codecs = new ArrayList<>();
		synchronized (live) {
			for (MediaCodec codec : live)
				if (codec.app == app)
					codecs.add(codec);
		}
		for (MediaCodec codec : codecs) {
			synchronized (codec.lock) {
				codec.error = new CodecException(UNKNOWN_ERROR, 0, codec.codec_info.getName() + ": the app ended");
				codec.lock.notifyAll();
			}
		}
	}

	public static MediaCodec createByCodecName(String name) throws IOException {
		if (name == null)
			throw new NullPointerException("name is null");
		MediaCodecInfo info = MediaCodecList.getInfoFor(name);
		if (info == null)
			throw new IllegalArgumentException("no codec named " + name);
		return new MediaCodec(info);
	}

	public static MediaCodec createDecoderByType(String type) throws IOException {
		if (type == null)
			throw new NullPointerException("type is null");
		MediaCodecInfo info = MediaCodecList.getDecoderOf(type);
		if (info == null)
			throw new IOException("no decoder for " + type);
		return new MediaCodec(info);
	}

	public static MediaCodec createEncoderByType(String type) throws IOException {
		throw new IOException("no encoder for " + type);
	}

	public String getName() {
		return getCodecInfo().getName();
	}

	public String getCanonicalName() {
		return getCodecInfo().getCanonicalName();
	}

	public MediaCodecInfo getCodecInfo() {
		synchronized (lock) {
			checkNotReleased();
			return codec_info;
		}
	}

	public void setCallback(Callback cb) {
		setCallback(cb, null);
	}

	/** A null handler: the Looper of the thread that made the codec, else the main one. */
	public void setCallback(Callback cb, Handler handler) {
		synchronized (lock) {
			if (state != State.INITIALIZED && state != State.CONFIGURED)
				throw new IllegalStateException("setCallback in state " + state);
			generation++;
			callback = cb;
			this.handler = handler != null ? handler : own_handler;
		}
	}

	public void configure(MediaFormat format, Surface surface, MediaCrypto crypto, int flags) {
		synchronized (lock) {
			if (state != State.INITIALIZED)
				throw new IllegalStateException("configure in state " + state);
			if ((flags & CONFIGURE_FLAG_ENCODE) != 0)
				throw new IllegalArgumentException("not an encoder");
			int input_size = format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 0);
			if (video) {
				// the native shows frames only in a SurfaceView's widget
				if (surface == null || surface.widget == 0)
					throw new IllegalArgumentException("video decoding needs the Surface of a SurfaceView (ATL-301)");
				if (input_size <= 0)
					input_size = Math.max(VIDEO_INPUT_SIZE, format.getInteger(MediaFormat.KEY_WIDTH, 0) * format.getInteger(MediaFormat.KEY_HEIGHT, 0) * 3 / 2);
			} else {
				if (input_size <= 0)
					input_size = AUDIO_INPUT_SIZE;
			}
			input_buffers = allocate(input_size);
			output_buffers = allocate(OUTPUT_SIZE);
			decoder = video ? new VideoDecoder(format, surface) : new AudioDecoder(format);
			this.format = new MediaFormat(format);
			this.format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, input_size);
			this.surface = video;
			decoded = false;
			decoded_format = told_format = null;
			returnAllBuffers();
			state = State.CONFIGURED;
		}
	}

	private static ByteBuffer[] allocate(int size) {
		ByteBuffer[] buffers = new ByteBuffer[BUFFER_COUNT];
		for (int i = 0; i < BUFFER_COUNT; i++)
			buffers[i] = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());
		return buffers;
	}

	private static ByteBuffer csd(MediaFormat format, String key) {
		ByteBuffer buffer = format.getByteBuffer(key);
		return buffer != null ? buffer.duplicate() : null;
	}

	/** Also after a flush, which the callback mode needs. */
	public void start() {
		synchronized (lock) {
			if (state != State.CONFIGURED && state != State.FLUSHED)
				throw new IllegalStateException("start in state " + state);
			state = State.STARTED;
			pump();
		}
	}

	private void returnAllBuffers() {
		generation++;
		queued.clear();
		ready.clear();
		free_inputs.clear();
		free_outputs.clear();
		for (int i = 0; i < BUFFER_COUNT; i++) {
			held_inputs[i] = false;
			held_outputs[i] = null;
			free_inputs.add(i);
			free_outputs.add(i);
		}
		draining = ended = false;
		posted_format = told_format; // a format event not run yet is stale now
	}

	// video output buffers hold a frame until released; dropping it frees it
	private void dropFrames() {
		if (!video)
			return;
		for (Output output : ready)
			dropFrame(output);
		for (Output output : held_outputs)
			dropFrame(output);
	}

	private void dropFrame(Output output) {
		if (output != null && output.frame)
			((VideoDecoder)decoder).release(output.index, false, 0);
	}

	/** Back to the state after construction, but for the callback. */
	public void stop() {
		synchronized (lock) {
			checkNotReleased();
			end();
			state = State.INITIALIZED;
		}
	}

	public void reset() {
		synchronized (lock) {
			stop();
			callback = null;
		}
	}

	public void release() {
		synchronized (lock) {
			end();
			state = State.RELEASED;
		}
	}

	private void end() {
		if (decoder != null) {
			dropFrames();
			decoder.close();
			decoder = null;
			returnAllBuffers();
		}
		error = null;
		format = null;
		input_buffers = output_buffers = null;
		lock.notifyAll(); // a dequeue call that waits throws
	}

	public void flush() {
		synchronized (lock) {
			checkStarted();
			dropFrames();
			decoder.flush();
			returnAllBuffers();
			state = State.FLUSHED;
			lock.notifyAll();
		}
	}

	private void checkNotReleased() {
		if (state == State.RELEASED)
			throw new IllegalStateException("released");
	}

	private void checkStarted() {
		if (state != State.STARTED && state != State.FLUSHED)
			throw new IllegalStateException("not started: " + state);
		if (error != null)
			throw new CodecException(error.getErrorCode(), 0, error.getMessage());
	}

	private void checkDequeues() {
		checkStarted();
		if (callback != null)
			throw new IllegalStateException("the codec has a callback");
	}

	private boolean isIndex(int index) {
		return index >= 0 && index < BUFFER_COUNT;
	}

	// Moves packets into the decoder and frames out of it as far as the buffers allow.
	private void pump() {
		boolean moved = true;
		while (moved && error == null) {
			moved = false;
			while (error == null && sendNext())
				moved = true;
			while (error == null && receiveNext())
				moved = true;
		}
		if (callback != null)
			postBuffers();
		lock.notifyAll();
	}

	private boolean sendNext() {
		Input input = queued.peek();
		if (input == null || draining)
			return false;
		if (!input.sent) {
			if (!video && (input.flags & BUFFER_FLAG_CODEC_CONFIG) != 0) {
				AudioDecoder audio = (AudioDecoder)decoder;
				if (audio.codec.wants(input.data)) {
					// the frames of the packets before it come out first
					if (audio.fed) {
						draining = decoder.drain();
						return draining;
					}
					if (!audio.reconfigure(input.data)) {
						fail("the codec data is not taken");
						return true;
					}
				}
			} else if (input.data.hasRemaining()) {
				int result = decoder.send(input.data, input.time_us);
				if (result == ATLMediaCodec.WAIT)
					return false;
				if (result == ATLMediaCodec.FAILED)
					packetFailed();
			}
			input.sent = true;
		}
		if ((input.flags & BUFFER_FLAG_END_OF_STREAM) != 0) {
			if (!decoder.drain())
				return false;
			draining = true; // input stays queued: the end's time
			return true;
		}
		queued.poll();
		free_inputs.add(input.index);
		return true;
	}

	private boolean receiveNext() {
		Integer index = free_outputs.peek();
		if (index == null || ended)
			return false;
		ByteBuffer buffer = output_buffers[index];
		buffer.clear();
		BufferInfo info = new BufferInfo();
		switch (decoder.receive(buffer, info)) {
			case ATLMediaCodec.OK:
				decoded = true;
				free_outputs.poll();
				ready.add(new Output(index, info, decoded_format, true));
				return true;
			case ATLMediaCodec.FAILED:
				packetFailed();
				return true;
			case ATLMediaCodec.END:
				return receivedAll(index, info);
			default:
				return false;
		}
	}

	private boolean receivedAll(int index, BufferInfo info) {
		Input input = queued.peek();
		if (!input.sent) { // drained for the codec data in input
			draining = false;
			if (!((AudioDecoder)decoder).reconfigure(input.data))
				fail("the codec data is not taken");
			return true;
		}
		queued.poll();
		free_inputs.add(input.index);
		ended = true;
		free_outputs.poll();
		info.set(0, 0, input.time_us, BUFFER_FLAG_END_OF_STREAM);
		ready.add(new Output(index, info, decoded_format, false));
		return true;
	}

	// a stream goes on over a broken packet, but one that starts with it isn't this codec's
	private void packetFailed() {
		if (decoded)
			Log.w(TAG, codec_info.getName() + ": a packet didn't decode");
		else
			fail("the stream doesn't decode");
	}

	private void fail(String message) {
		error = new CodecException(UNKNOWN_ERROR, 0, codec_info.getName() + ": " + message);
		CodecException e = error;
		if (callback != null)
			post(callback -> callback.onError(this, e));
	}

	private void postBuffers() {
		if (error != null)
			return;
		for (Integer index = free_inputs.poll(); index != null; index = free_inputs.poll()) {
			int input = holdInput(index);
			post(callback -> callback.onInputBufferAvailable(this, input));
		}
		while (!ready.isEmpty()) {
			Output output = ready.poll();
			if (output.format != posted_format) {
				posted_format = output.format;
				MediaFormat changed = output.format;
				post(changed, callback -> callback.onOutputFormatChanged(this, new MediaFormat(changed)));
			}
			holdOutput(output);
			int index = output.index;
			BufferInfo info = output.info.dup();
			post(callback -> callback.onOutputBufferAvailable(this, index, info));
		}
	}

	private void post(Event event) {
		post(null, event);
	}

	// told: what told_format is from the event on, if not null
	private void post(MediaFormat told, Event event) {
		int posted = generation;
		handler.post(() -> {
			Callback callback;
			synchronized (lock) {
				if (posted != generation)
					return;
				callback = this.callback;
				if (told != null)
					told_format = told;
			}
			event.send(callback);
		});
	}

	private int holdInput(int index) {
		held_inputs[index] = true;
		input_buffers[index].clear();
		return index;
	}

	private void holdOutput(Output output) {
		held_outputs[output.index] = output;
		output_buffers[output.index].limit(output.info.offset + output.info.size).position(output.info.offset);
	}

	// poll's first answer but INFO_TRY_AGAIN_LATER, which it gives itself after timeout_us; < 0: never
	private int await(long timeout_us, IntSupplier poll) {
		long deadline = System.nanoTime() + Math.min(timeout_us, Long.MAX_VALUE / 4000) * 1000;
		boolean interrupted = false;
		synchronized (lock) {
			try {
				for (;;) {
					int answer = poll.getAsInt();
					long left = deadline - System.nanoTime();
					if (answer != INFO_TRY_AGAIN_LATER || (timeout_us >= 0 && left <= 0))
						return answer;
					try {
						if (timeout_us < 0)
							lock.wait();
						else
							lock.wait(left / 1000000, (int)(left % 1000000));
					} catch (InterruptedException e) {
						interrupted = true; // AOSP's wait takes no interrupt
					}
				}
			} finally {
				if (interrupted)
					Thread.currentThread().interrupt();
			}
		}
	}

	public ByteBuffer[] getInputBuffers() {
		synchronized (lock) {
			checkDequeues();
			return input_buffers;
		}
	}

	public ByteBuffer[] getOutputBuffers() {
		synchronized (lock) {
			checkDequeues();
			return output_buffers;
		}
	}

	public ByteBuffer getInputBuffer(int index) {
		synchronized (lock) {
			checkStarted();
			if (!isIndex(index) || !held_inputs[index])
				return null;
			input_buffers[index].clear();
			return input_buffers[index];
		}
	}

	/** Null for a codec that renders to a Surface, as in AOSP. */
	public ByteBuffer getOutputBuffer(int index) {
		synchronized (lock) {
			checkStarted();
			if (surface || !isIndex(index) || held_outputs[index] == null)
				return null;
			return output_buffers[index];
		}
	}

	/** timeoutUs: how long it waits for a buffer; 0: not, negative: until one comes. */
	public int dequeueInputBuffer(long timeoutUs) {
		return await(timeoutUs, () -> {
			checkDequeues();
			Integer index = free_inputs.poll();
			return index != null ? holdInput(index) : INFO_TRY_AGAIN_LATER;
		});
	}

	public void queueInputBuffer(int index, int offset, int size, long presentationTimeUs, int flags) {
		synchronized (lock) {
			checkStarted();
			if (!isIndex(index) || !held_inputs[index])
				throw new IllegalStateException("input buffer " + index + " is not dequeued");
			ByteBuffer data = input_buffers[index].duplicate();
			if (offset < 0 || size < 0 || size > data.capacity() - offset)
				throw new IllegalArgumentException("input of " + size + " bytes at " + offset + " in " + data.capacity());
			data.clear().position(offset).limit(offset + size);
			held_inputs[index] = false;
			queued.add(new Input(index, data, presentationTimeUs, flags));
			pump();
		}
	}

	/** timeoutUs as dequeueInputBuffer's. */
	public int dequeueOutputBuffer(BufferInfo info, long timeoutUs) {
		return await(timeoutUs, () -> {
			checkDequeues();
			Output output = ready.peek();
			if (output == null)
				return INFO_TRY_AGAIN_LATER;
			if (output.format != told_format) {
				told_format = output.format;
				return INFO_OUTPUT_FORMAT_CHANGED;
			}
			ready.poll();
			holdOutput(output);
			info.set(output.info.offset, output.info.size, output.info.presentationTimeUs, output.info.flags);
			return output.index;
		});
	}

	public void releaseOutputBuffer(int index, boolean render) {
		releaseOutputBuffer(index, render, 0);
	}

	/** renderTimestampNs: System.nanoTime() at which the frame is shown. */
	public void releaseOutputBuffer(int index, long renderTimestampNs) {
		releaseOutputBuffer(index, true, renderTimestampNs);
	}

	private void releaseOutputBuffer(int index, boolean render, long time_ns) {
		synchronized (lock) {
			checkStarted();
			if (!isIndex(index) || held_outputs[index] == null)
				throw new IllegalStateException("output buffer " + index + " is not dequeued");
			if (video && held_outputs[index].frame)
				((VideoDecoder)decoder).release(index, render, time_ns);
			held_outputs[index] = null;
			free_outputs.add(index);
			pump();
		}
	}

	public MediaFormat getInputFormat() {
		synchronized (lock) {
			checkConfigured();
			return new MediaFormat(format);
		}
	}

	/** What the app was told last; before that, what it configured. */
	public MediaFormat getOutputFormat() {
		synchronized (lock) {
			checkConfigured();
			if (told_format != null)
				return new MediaFormat(told_format);
			return video ? new MediaFormat(format) : pcmFormat(format.getInteger(MediaFormat.KEY_SAMPLE_RATE), format.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
		}
	}

	public MediaFormat getOutputFormat(int index) {
		synchronized (lock) {
			checkStarted();
			if (!isIndex(index) || held_outputs[index] == null)
				throw new IllegalArgumentException("output buffer " + index + " is not dequeued");
			MediaFormat format = held_outputs[index].format;
			return format != null ? new MediaFormat(format) : getOutputFormat();
		}
	}

	private void checkConfigured() {
		if (format == null)
			throw new IllegalStateException("not configured: " + state);
	}

	private static MediaFormat pcmFormat(int rate, int channels) {
		MediaFormat output = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_RAW, rate, channels);
		output.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
		return output;
	}

	private final class AudioDecoder implements Decoder {
		final ATLMediaCodec codec;
		boolean fed; // a packet since the last csd or flush
		private int rate, channels;

		AudioDecoder(MediaFormat format) {
			if (!format.containsKey(MediaFormat.KEY_SAMPLE_RATE) || !format.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
				throw new IllegalArgumentException("no " + MediaFormat.KEY_SAMPLE_RATE + " or " + MediaFormat.KEY_CHANNEL_COUNT);
			int rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE), channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
			if (rate <= 0 || channels <= 0)
				throw new IllegalArgumentException("unsupported sample rate " + rate + " or channel count " + channels);
			codec = ATLMediaCodec.open(codec_info.getSupportedTypes()[0], rate, channels, csd(format, "csd-0"), csd(format, "csd-1"), csd(format, "csd-2"));
			if (codec == null)
				throw new IllegalArgumentException(codec_info.getName() + " doesn't take " + format);
		}

		boolean reconfigure(ByteBuffer csd) {
			fed = false;
			return codec.configure(csd);
		}

		@Override
		public int send(ByteBuffer packet, long time_us) {
			int result = codec.send(packet, time_us);
			fed |= result == ATLMediaCodec.OK;
			return result;
		}

		@Override
		public boolean drain() {
			codec.drain();
			return true;
		}

		@Override
		public int receive(ByteBuffer output, BufferInfo info) {
			int result = codec.receive(output);
			if (result != ATLMediaCodec.OK)
				return result;
			if (codec.frame_rate != rate || codec.frame_channels != channels) {
				rate = codec.frame_rate;
				channels = codec.frame_channels;
				decoded_format = pcmFormat(rate, channels);
			}
			info.set(0, codec.frames * channels * 2, codec.pts_us, 0);
			return result;
		}

		@Override
		public void flush() {
			codec.flush();
			fed = false;
		}

		@Override
		public void close() {
			codec.close();
		}
	}

	private final class VideoDecoder implements Decoder {
		private static final int AVERROR_EOF = -('E' | 'O' << 8 | 'F' << 16 | ' ' << 24);
		private final long codec;
		private boolean drained;

		VideoDecoder(MediaFormat format, Surface surface) {
			codec = native_constructor(codec_info.getName());
			if (codec == 0)
				throw new CodecException(UNKNOWN_ERROR, 0, "FFmpeg has no decoder " + codec_info.getName());
			native_configure_video(codec, csd(format, "csd-0"), csd(format, "csd-1"), surface);
			native_start(codec);
		}

		@Override
		public int send(ByteBuffer packet, long time_us) {
			// never FAILED: a live stream joined between key frames starts with packets that don't decode
			return native_queueInputBuffer(codec, packet, time_us) == -OsConstants.EAGAIN ? ATLMediaCodec.WAIT : ATLMediaCodec.OK;
		}

		@Override
		public boolean drain() {
			drained = native_queueInputBuffer(codec, null, 0) != -OsConstants.EAGAIN;
			return drained;
		}

		@Override
		public int receive(ByteBuffer output, BufferInfo info) {
			int result = native_dequeueOutputBuffer(codec, output, info);
			if (drained && result == AVERROR_EOF)
				return ATLMediaCodec.END;
			if (result == -OsConstants.EAGAIN)
				return ATLMediaCodec.WAIT;
			if (result != 0)
				return ATLMediaCodec.FAILED;
			if (decoded_format == null)
				decoded_format = format;
			return ATLMediaCodec.OK;
		}

		void release(int index, boolean render, long time_ns) {
			output_buffers[index].clear();
			native_releaseOutputBuffer(codec, output_buffers[index], render, time_ns);
		}

		@Override
		public void flush() {
			native_flush(codec);
			drained = false;
		}

		@Override
		public void close() {
			native_release(codec);
		}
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

	/* Copyright (C) 2014 The Android Open Source Project */
	public static abstract class Callback {
		public abstract void onInputBufferAvailable(MediaCodec codec, int index);
		public abstract void onOutputBufferAvailable(MediaCodec codec, int index, BufferInfo info);
		public abstract void onError(MediaCodec codec, CodecException e);
		public abstract void onOutputFormatChanged(MediaCodec codec, MediaFormat format);
	}

	/* Copyright (C) 2014 The Android Open Source Project */
	public final static class CodecException extends IllegalStateException {
		public static final int ERROR_INSUFFICIENT_RESOURCE = 1100;
		public static final int ERROR_RECLAIMED = 1101;

		private final static int ACTION_TRANSIENT = 1;
		private final static int ACTION_RECOVERABLE = 2;

		private final String mDiagnosticInfo;
		private final int mErrorCode;
		private final int mActionCode;

		CodecException(int errorCode, int actionCode, String detailMessage) {
			super(detailMessage);
			mErrorCode = errorCode;
			mActionCode = actionCode;
			final String sign = errorCode < 0 ? "neg_" : "";
			mDiagnosticInfo = "android.media.MediaCodec.error_" + sign + Math.abs(errorCode);
		}

		public boolean isTransient() {
			return mActionCode == ACTION_TRANSIENT;
		}

		public boolean isRecoverable() {
			return mActionCode == ACTION_RECOVERABLE;
		}

		public int getErrorCode() {
			return mErrorCode;
		}

		public String getDiagnosticInfo() {
			return mDiagnosticInfo;
		}
	}

	public interface OnFrameRenderedListener {
		public void onFrameRendered(MediaCodec codec, long presentationTimeUs, long nanoTime);
	}

	private native long native_constructor(String name);
	private native void native_release(long codec);
	private native void native_configure_video(long codec, ByteBuffer csd0, ByteBuffer csd1, Surface surface);
	private native void native_start(long codec);
	private native void native_flush(long codec);
	private native int native_queueInputBuffer(long codec, ByteBuffer buffer, long presentationTimeUs);
	private native int native_dequeueOutputBuffer(long codec, ByteBuffer buffer, BufferInfo info);
	private native void native_releaseOutputBuffer(long codec, ByteBuffer buffer, boolean render, long presentationTimeNs);
}

// SPDX-License-Identifier: MIT
package dev.dine.framework.media;

import android.atl.ATLLoadedApp;
import android.atl.ATLTestHooks;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Handler;
import android.os.HandlerThread;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

// On the packets of a 1 s, 440 Hz tone (interpreter/apks/media/make_packets.py). A build without
// decoders (headless) lists none and makes none: there each decoding test checks that and ends.
public class MediaCodecTest extends android.test.InstrumentationTestCase {
	private static final String AAC = MediaFormat.MIMETYPE_AUDIO_AAC, MP3 = MediaFormat.MIMETYPE_AUDIO_MPEG;
	private static final String OPUS = MediaFormat.MIMETYPE_AUDIO_OPUS, FLAC = MediaFormat.MIMETYPE_AUDIO_FLAC;
	private static final int MIN_BUFFER = 16 * 1024;
	private static final int EOS = MediaCodec.BUFFER_FLAG_END_OF_STREAM;
	private static final long PACKET_US = 1000000; // apart in time, so a frame's time names its packet
	private static final long FOREVER = -1;

	private final List<MediaCodec> codecs = new ArrayList<>();

	private static final class Stream {
		final MediaFormat format;
		final byte[] csd;
		final List<byte[]> packets = new ArrayList<>();

		Stream(MediaFormat format, byte[] csd) {
			this.format = format;
			this.csd = csd;
		}
	}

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
		for (MediaCodec codec : codecs)
			codec.release();
		super.tearDown();
	}

	private static boolean decodes() {
		if (MediaCodecList.getCodecCount() > 0)
			return true;
		assertThrows(IOException.class, () -> MediaCodec.createDecoderByType(OPUS));
		return false;
	}

	private Stream stream(String mime, int res) throws IOException {
		try (DataInputStream in = new DataInputStream(getInstrumentation().getContext().getResources().openRawResource(res))) {
			MediaFormat format = MediaFormat.createAudioFormat(mime, in.readInt(), in.readInt());
			byte[] csd = new byte[in.readInt()];
			in.readFully(csd);
			if (csd.length > 0)
				format.setByteBuffer("csd-0", ByteBuffer.wrap(csd));
			Stream stream = new Stream(format, csd);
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

	private MediaCodec configured(Stream stream) throws IOException {
		MediaCodec codec = MediaCodec.createDecoderByType(stream.format.getString(MediaFormat.KEY_MIME));
		codecs.add(codec);
		codec.configure(stream.format, null, null, 0);
		return codec;
	}

	private MediaCodec started(Stream stream) throws IOException {
		MediaCodec codec = configured(stream);
		codec.start();
		return codec;
	}

	private static void queue(MediaCodec codec, byte[] data, long timeUs, int flags) {
		int index = codec.dequeueInputBuffer(0);
		assertTrue("an input buffer", index >= 0);
		fill(codec, index, data, timeUs, flags);
	}

	private static void fill(MediaCodec codec, int index, byte[] data, long timeUs, int flags) {
		codec.getInputBuffer(index).put(data);
		codec.queueInputBuffer(index, 0, data.length, timeUs, flags);
	}

	// what came out, as an app reads it
	static final class Heard {
		final ByteArrayOutputStream pcm = new ByteArrayOutputStream();
		final List<Long> times = new ArrayList<>();
		int formats, buffers, rate, channels;
		boolean ended;
		long end_time;

		void format(MediaFormat format) {
			formats++;
			rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
			channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
			assertEquals("audio/raw", format.getString(MediaFormat.KEY_MIME));
			assertEquals(AudioFormat.ENCODING_PCM_16BIT, format.getInteger(MediaFormat.KEY_PCM_ENCODING));
		}

		void buffer(ByteBuffer buffer, MediaCodec.BufferInfo info) {
			assertFalse("nothing after the end", ended);
			assertEquals("the format comes first", 1, formats);
			assertEquals(info.offset, buffer.position());
			assertEquals(info.size, buffer.remaining());
			assertEquals(ByteOrder.nativeOrder(), buffer.order());
			if (info.size > 0) {
				byte[] bytes = new byte[info.size];
				buffer.get(bytes);
				pcm.write(bytes, 0, bytes.length);
				times.add(info.presentationTimeUs);
				buffers++;
			}
			if ((info.flags & EOS) != 0) {
				ended = true;
				end_time = info.presentationTimeUs;
			}
		}

		// false: nothing within timeoutUs
		boolean take(MediaCodec codec, long timeoutUs) {
			MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
			int index = codec.dequeueOutputBuffer(info, timeoutUs);
			if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
				format(codec.getOutputFormat());
				return true;
			}
			if (index == MediaCodec.INFO_TRY_AGAIN_LATER)
				return false;
			assertTrue("a buffer, not " + index, index >= 0);
			assertEquals(rate, codec.getOutputFormat(index).getInteger(MediaFormat.KEY_SAMPLE_RATE));
			buffer(codec.getOutputBuffer(index), info);
			codec.releaseOutputBuffer(index, false);
			return true;
		}

		int frames() {
			return pcm.size() / 2 / channels;
		}

		// how much of the middle 0.8 s is one 440 Hz sine without a jump: 1 for all
		double tone() {
			ByteBuffer samples = ByteBuffer.wrap(pcm.toByteArray()).order(ByteOrder.nativeOrder());
			int from = rate / 10, n = rate * 8 / 10;
			double re = 0, im = 0, all = 0;
			for (int i = 0; i < n; i++) {
				double x = samples.getShort(2 * channels * (from + i)), turn = 2 * Math.PI * 440 * i / rate;
				re += x * Math.cos(turn);
				im += x * Math.sin(turn);
				all += x * x;
			}
			return all / n > 1000 * 1000 ? 2 * (re * re + im * im) / (n * all) : 0;
		}
	}

	// from packet first on to the end of the stream
	private static Heard play(MediaCodec codec, Stream stream, int first) {
		Heard heard = new Heard();
		playInto(heard, codec, stream, first);
		return heard;
	}

	private static void playInto(Heard heard, MediaCodec codec, Stream stream, int first) {
		int next = first, idle = 0;
		while (!heard.ended) {
			int index = next < stream.packets.size() ? codec.dequeueInputBuffer(0) : -1;
			if (index >= 0) {
				fill(codec, index, stream.packets.get(next), next * PACKET_US, next == stream.packets.size() - 1 ? EOS : 0);
				next++;
			}
			boolean took = heard.take(codec, 0);
			idle = index >= 0 || took ? 0 : idle + 1;
			assertTrue("stuck at packet " + next, idle < 3);
		}
	}

	private void whole(String mime, int res, int rate, int frames) throws Exception {
		Stream stream = stream(mime, res);
		Heard heard = play(started(stream), stream, 0);
		assertEquals(1, heard.formats);
		assertEquals(rate, heard.rate);
		assertEquals(2, heard.channels);
		assertEquals(frames, heard.frames());
		assertTrue("tone " + heard.tone(), heard.tone() > 0.98);
		assertEquals("the end has its packet's time", (stream.packets.size() - 1) * PACKET_US, heard.end_time);
	}

	public void testAac() throws Exception {
		if (decodes())
			whole(AAC, R.raw.packets_aac, 44100, 45 * 1024);
	}

	// its csd names 22050 Hz, and SBR on top
	public void testHeAacPlaysAtTwiceItsRate() throws Exception {
		if (!decodes())
			return;
		whole(AAC, R.raw.packets_he_aac, 44100, 25 * 2048);
		Stream stream = stream(AAC, R.raw.packets_he_aac);
		stream.format.setInteger(MediaFormat.KEY_SAMPLE_RATE, 22050);
		MediaCodec codec = started(stream);
		assertEquals("the app's word before the first frame", 22050, codec.getOutputFormat().getInteger(MediaFormat.KEY_SAMPLE_RATE));
		assertEquals(44100, play(codec, stream, 0).rate);
		assertEquals(44100, codec.getOutputFormat().getInteger(MediaFormat.KEY_SAMPLE_RATE));
		assertEquals(22050, codec.getInputFormat().getInteger(MediaFormat.KEY_SAMPLE_RATE));
	}

	public void testMp3() throws Exception {
		if (decodes())
			whole(MP3, R.raw.packets_mp3, 44100, 40 * 1152);
	}

	// without the 312 frames of its pre-skip
	public void testOpus() throws Exception {
		if (decodes())
			whole(OPUS, R.raw.packets_opus, 48000, 51 * 960 - 312);
	}

	public void testFlacBlocksLargerThanABuffer() throws Exception {
		if (!decodes())
			return;
		whole(FLAC, R.raw.packets_flac, 44100, 44100);
		Stream stream = stream(FLAC, R.raw.packets_flac);
		MediaCodec codec = started(stream);
		int capacity = codec.getOutputBuffers()[0].capacity();
		Heard heard = play(codec, stream, 0);
		assertTrue("a block is larger than a buffer", capacity < 20000 * 4);
		assertEquals(5, heard.buffers); // blocks of 20000, 20000 and 4100 frames
		assertEquals("the second part follows the first", capacity / 4 * 1000000L / 44100, (long)heard.times.get(1));
	}

	private static byte[] nanos(long ns) {
		return ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(ns).array();
	}

	public void testOpusDelaysFromTheFormat() throws Exception {
		if (!decodes())
			return;
		Stream stream = stream(OPUS, R.raw.packets_opus);
		stream.format.setByteBuffer("csd-1", ByteBuffer.wrap(nanos(25000000))); // 1200 frames
		stream.format.setByteBuffer("csd-2", ByteBuffer.wrap(nanos(10000000))); // 480
		Stream whole = stream(OPUS, R.raw.packets_opus);
		whole.csd[10] = whole.csd[11] = 0; // OpusHead's pre-skip
		byte[] all = play(started(whole), whole, 0).pcm.toByteArray();
		assertEquals(51 * 960 * 4, all.length);
		MediaCodec codec = started(stream);
		byte[] heard_first = play(codec, stream, 0).pcm.toByteArray();
		assertTrue("the first 1200 frames are gone", Arrays.equals(Arrays.copyOfRange(all, 1200 * 4, all.length), heard_first));
		codec.flush();
		Heard heard = new Heard();
		heard.format(codec.getOutputFormat());
		playInto(heard, codec, stream, 40);
		assertEquals("a seek drops the preroll", 11 * 960 - 480, heard.frames());
		codec.flush();
		heard = new Heard();
		heard.format(codec.getOutputFormat());
		playInto(heard, codec, stream, 0);
		assertEquals("a seek to 0 the delay", 51 * 960 - 1200, heard.frames());

		for (long ns : new long[] {-25000000, Long.reverseBytes(80000000)}) { // the second as a buffer in the other byte order has it
			Stream wrong = stream(OPUS, R.raw.packets_opus);
			wrong.format.setByteBuffer("csd-1", ByteBuffer.wrap(nanos(ns)));
			assertEquals("no delay from " + ns, 51 * 960, play(started(wrong), wrong, 0).frames());
		}
	}

	public void testTimes() throws Exception {
		if (!decodes())
			return;
		Stream stream = stream(AAC, R.raw.packets_aac);
		Heard heard = play(started(stream), stream, 0);
		assertEquals(stream.packets.size(), heard.times.size());
		for (int i = 0; i < heard.times.size(); i++)
			assertEquals(i * PACKET_US, (long)heard.times.get(i));
	}

	// the codec data as the first buffer, and then other data in the middle of the stream
	public void testCodecDataAsABuffer() throws Exception {
		if (!decodes())
			return;
		Stream stream = stream(AAC, R.raw.packets_aac), he = stream(AAC, R.raw.packets_he_aac);
		MediaFormat bare = MediaFormat.createAudioFormat(AAC, 44100, 2);
		MediaCodec codec = started(new Stream(bare, null));
		queue(codec, stream.csd, 0, MediaCodec.BUFFER_FLAG_CODEC_CONFIG);
		Heard heard = new Heard();
		for (int i = 0; i < 10; i++) {
			queue(codec, stream.packets.get(i), 0, 0);
			while (heard.take(codec, 0))
				;
		}
		assertEquals(10 * 1024, heard.frames());
		for (int i = 10; i < 16; i++) // more than the output buffers hold: the decoder keeps some
			queue(codec, stream.packets.get(i), 0, 0);
		queue(codec, he.csd, 0, MediaCodec.BUFFER_FLAG_CODEC_CONFIG);
		queue(codec, he.packets.get(0), 0, EOS);
		while (heard.take(codec, 0))
			;
		assertTrue(heard.ended);
		assertEquals("no frame of the first stream is lost", 16 * 1024 + 2048, heard.frames());
	}

	public void testTheEndInABufferOfItsOwn() throws Exception {
		if (!decodes())
			return;
		Stream stream = stream(MP3, R.raw.packets_mp3);
		MediaCodec codec = started(stream);
		queue(codec, stream.packets.get(0), 0, 0);
		queue(codec, new byte[0], 77, EOS);
		Heard heard = new Heard();
		while (heard.take(codec, 0))
			;
		assertTrue(heard.ended);
		assertEquals(77, heard.end_time);
		assertEquals(1152, heard.frames());
		codec.flush();
		heard = new Heard();
		heard.format(codec.getOutputFormat());
		playInto(heard, codec, stream, 0);
		assertEquals("plays again after a flush", 40 * 1152, heard.frames());
	}

	public void testFlushDropsWhatWasQueued() throws Exception {
		if (!decodes())
			return;
		Stream stream = stream(AAC, R.raw.packets_aac);
		MediaCodec codec = started(stream);
		MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
		queue(codec, stream.packets.get(0), 0, 0);
		assertEquals(MediaCodec.INFO_OUTPUT_FORMAT_CHANGED, codec.dequeueOutputBuffer(info, 0));
		int held = codec.dequeueOutputBuffer(info, 0);
		assertTrue(held >= 0);
		int input = codec.dequeueInputBuffer(0);
		queue(codec, stream.packets.get(1), PACKET_US, 0);
		codec.flush();
		assertNull("buffers go back to the codec", codec.getOutputBuffer(held));
		assertNull(codec.getInputBuffer(input));
		assertThrows(IllegalStateException.class, () -> codec.releaseOutputBuffer(held, false));
		assertEquals(MediaCodec.INFO_TRY_AGAIN_LATER, codec.dequeueOutputBuffer(info, 0));
		queue(codec, stream.packets.get(5), 5 * PACKET_US, 0);
		assertTrue("no second format", codec.dequeueOutputBuffer(info, 0) >= 0);
		assertEquals(5 * PACKET_US, info.presentationTimeUs);
	}

	public void testAFullCodecTakesNoMore() throws Exception {
		if (!decodes())
			return;
		Stream stream = stream(AAC, R.raw.packets_aac);
		MediaCodec codec = started(stream);
		int sent = 0;
		for (int index = codec.dequeueInputBuffer(0); index >= 0; index = codec.dequeueInputBuffer(0), sent++) {
			assertTrue("an app that takes no output stops", sent < stream.packets.size() - 1);
			fill(codec, index, stream.packets.get(sent), sent * PACKET_US, 0);
		}
		assertEquals("and loses nothing", 45 * 1024, play(codec, stream, sent).frames());
	}

	public void testTimeouts() throws Exception {
		if (!decodes())
			return;
		Stream stream = stream(AAC, R.raw.packets_aac);
		MediaCodec codec = started(stream);
		MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
		long start = System.nanoTime();
		assertEquals(MediaCodec.INFO_TRY_AGAIN_LATER, codec.dequeueOutputBuffer(info, 100000));
		long waited = System.nanoTime() - start;
		assertTrue("waited " + waited, waited >= 100000000L);
		final int input = codec.dequeueInputBuffer(0);
		while (codec.dequeueInputBuffer(0) >= 0)
			;
		start = System.nanoTime();
		assertEquals(MediaCodec.INFO_TRY_AGAIN_LATER, codec.dequeueInputBuffer(50000));
		waited = System.nanoTime() - start;
		assertTrue("waited " + waited, waited >= 50000000L);

		FutureTask<Integer> output = task(() -> codec.dequeueOutputBuffer(new MediaCodec.BufferInfo(), FOREVER));
		FutureTask<Integer> free = task(() -> codec.dequeueInputBuffer(FOREVER));
		Thread.sleep(100);
		assertFalse(output.isDone() || free.isDone());
		fill(codec, input, stream.packets.get(0), 0, 0);
		assertEquals("a packet wakes the output side", MediaCodec.INFO_OUTPUT_FORMAT_CHANGED, (int)output.get(5, TimeUnit.SECONDS));
		assertEquals("and gives its buffer back", input, (int)free.get(5, TimeUnit.SECONDS));

		FutureTask<Long> interrupted = new FutureTask<>(() -> {
			Thread.currentThread().interrupt();
			long since = System.nanoTime();
			assertEquals(MediaCodec.INFO_TRY_AGAIN_LATER, codec.dequeueInputBuffer(100000));
			long took = System.nanoTime() - since;
			assertTrue("its flag stays", Thread.currentThread().isInterrupted());
			assertEquals("a wait without an end finds the next buffer", input, codec.dequeueInputBuffer(FOREVER));
			return took;
		});
		new Thread(interrupted).start();
		Thread.sleep(300);
		fill(codec, input, stream.packets.get(1), 0, 0);
		waited = interrupted.get(5, TimeUnit.SECONDS);
		assertTrue("an interrupt cut the wait to " + waited, waited >= 100000000L);

		FutureTask<Integer> stopped = task(() -> {
			while (codec.dequeueOutputBuffer(new MediaCodec.BufferInfo(), 0) >= 0)
				;
			try {
				return codec.dequeueOutputBuffer(new MediaCodec.BufferInfo(), FOREVER);
			} catch (IllegalStateException e) {
				return 1000;
			}
		});
		Thread.sleep(100);
		assertFalse(stopped.isDone());
		codec.stop();
		assertEquals("a stop ends a wait", 1000, (int)stopped.get(5, TimeUnit.SECONDS));
	}

	private static FutureTask<Integer> task(Callable<Integer> call) {
		FutureTask<Integer> task = new FutureTask<>(call);
		new Thread(task).start();
		return task;
	}

	private static final class Callbacks extends MediaCodec.Callback {
		final LinkedBlockingQueue<Integer> inputs = new LinkedBlockingQueue<>();
		final LinkedBlockingQueue<Object> done = new LinkedBlockingQueue<>();
		final Stream stream; // played by the callbacks; null: inputs gets the buffers
		Heard heard = new Heard();
		Thread on;
		int next;

		Callbacks(Stream stream) {
			this.stream = stream;
		}

		@Override
		public void onInputBufferAvailable(MediaCodec codec, int index) {
			on = Thread.currentThread();
			if (stream == null) {
				inputs.add(index);
			} else if (next < stream.packets.size()) {
				fill(codec, index, stream.packets.get(next), next * PACKET_US, next == stream.packets.size() - 1 ? EOS : 0);
				next++;
			}
		}

		@Override
		public void onOutputBufferAvailable(MediaCodec codec, int index, MediaCodec.BufferInfo info) {
			heard.buffer(codec.getOutputBuffer(index), info);
			codec.releaseOutputBuffer(index, false);
			if (heard.ended)
				done.add("end");
		}

		@Override
		public void onError(MediaCodec codec, MediaCodec.CodecException e) {
			done.add(e);
		}

		@Override
		public void onOutputFormatChanged(MediaCodec codec, MediaFormat format) {
			heard.format(format);
		}
	}

	public void testCallbacks() throws Exception {
		if (!decodes())
			return;
		HandlerThread thread = new HandlerThread("codec");
		thread.start();
		try {
			Stream stream = stream(AAC, R.raw.packets_aac);
			Callbacks callbacks = new Callbacks(stream);
			MediaCodec codec = MediaCodec.createDecoderByType(AAC);
			codecs.add(codec);
			codec.setCallback(callbacks, new Handler(thread.getLooper()));
			codec.configure(stream.format, null, null, 0);
			codec.start();
			assertEquals("end", callbacks.done.poll(5, TimeUnit.SECONDS));
			assertEquals(thread, callbacks.on);
			assertEquals(45 * 1024, callbacks.heard.frames());
			assertTrue(callbacks.heard.tone() > 0.98);
			assertThrows(IllegalStateException.class, () -> codec.dequeueInputBuffer(0));
			assertThrows(IllegalStateException.class, () -> codec.dequeueOutputBuffer(new MediaCodec.BufferInfo(), 0));
			assertThrows(IllegalStateException.class, () -> codec.setCallback(null));

			codec.flush();
			new Handler(thread.getLooper()).post(() -> {
				callbacks.next = 0;
				callbacks.heard = new Heard();
				callbacks.heard.format(codec.getOutputFormat());
			});
			assertNull("nothing between a flush and the start", callbacks.done.poll(200, TimeUnit.MILLISECONDS));
			codec.start();
			assertEquals("end", callbacks.done.poll(5, TimeUnit.SECONDS));
			assertEquals(45 * 1024, callbacks.heard.frames());
		} finally {
			thread.quit();
		}
	}

	// events posted before a flush never arrive
	public void testAFlushDropsPostedCallbacks() throws Exception {
		if (!decodes())
			return;
		HandlerThread thread = new HandlerThread("codec");
		thread.start();
		try {
			Handler handler = new Handler(thread.getLooper());
			Stream stream = stream(AAC, R.raw.packets_aac);
			Callbacks callbacks = new Callbacks(null);
			MediaCodec codec = MediaCodec.createDecoderByType(AAC);
			codecs.add(codec);
			codec.setCallback(callbacks, handler);
			codec.configure(stream.format, null, null, 0);
			CountDownLatch blocked = new CountDownLatch(1);
			handler.post(() -> {
				try {
					blocked.await();
				} catch (InterruptedException e) {
				}
			});
			codec.start();
			codec.flush();
			blocked.countDown();
			assertNull(callbacks.inputs.poll(200, TimeUnit.MILLISECONDS));
			codec.start();
			Integer index = callbacks.inputs.poll(5, TimeUnit.SECONDS);
			assertNotNull(index);
			fill(codec, index, new byte[] {1, 2, 3}, 0, 0);
			Object error = callbacks.done.poll(5, TimeUnit.SECONDS);
			assertTrue("not " + error, error instanceof MediaCodec.CodecException);
		} finally {
			thread.quit();
		}
	}

	// a flush takes the format's event with it: the next buffer still has the format before it
	public void testAFlushKeepsAnUnheardFormat() throws Exception {
		if (!decodes())
			return;
		HandlerThread thread = new HandlerThread("codec");
		thread.start();
		try {
			Handler handler = new Handler(thread.getLooper());
			Stream stream = stream(AAC, R.raw.packets_aac);
			Callbacks callbacks = new Callbacks(null);
			MediaCodec codec = MediaCodec.createDecoderByType(AAC);
			codecs.add(codec);
			codec.setCallback(callbacks, handler);
			stream.format.setInteger(MediaFormat.KEY_SAMPLE_RATE, 22050);
			codec.configure(stream.format, null, null, 0);
			codec.start();
			Integer first = callbacks.inputs.poll(5, TimeUnit.SECONDS);
			assertNotNull(first);
			CountDownLatch blocked = new CountDownLatch(1);
			handler.post(() -> {
				try {
					blocked.await();
				} catch (InterruptedException e) {
				}
			});
			fill(codec, first, stream.packets.get(0), 0, 0);
			assertEquals("not told yet", 22050, codec.getOutputFormat().getInteger(MediaFormat.KEY_SAMPLE_RATE));
			codec.flush();
			callbacks.inputs.clear();
			blocked.countDown();
			codec.start();
			Integer index = callbacks.inputs.poll(5, TimeUnit.SECONDS);
			assertNotNull(index);
			fill(codec, index, stream.packets.get(1), PACKET_US, EOS);
			assertEquals("end", callbacks.done.poll(5, TimeUnit.SECONDS));
			assertEquals(1, callbacks.heard.formats);
			assertEquals(1024, callbacks.heard.frames());
			assertEquals(44100, codec.getOutputFormat().getInteger(MediaFormat.KEY_SAMPLE_RATE));
		} finally {
			thread.quit();
		}
	}

	public void testBrokenPackets() throws Exception {
		if (!decodes())
			return;
		Stream stream = stream(AAC, R.raw.packets_aac);
		byte[] junk = new byte[200];
		Arrays.fill(junk, (byte)0xff);
		MediaCodec codec = started(stream);
		queue(codec, stream.packets.get(0), 0, 0);
		queue(codec, junk, 0, 0);
		queue(codec, stream.packets.get(1), 0, EOS);
		Heard heard = new Heard();
		while (heard.take(codec, 0))
			;
		assertTrue(heard.ended);
		assertEquals("a broken packet in a stream is skipped", 2 * 1024, heard.frames());

		MediaCodec other = started(stream);
		queue(other, junk, 0, 0);
		assertThrows(MediaCodec.CodecException.class, () -> other.dequeueOutputBuffer(new MediaCodec.BufferInfo(), 0));
		assertThrows(MediaCodec.CodecException.class, () -> other.dequeueInputBuffer(0));
		other.stop();
		other.configure(stream.format, null, null, 0);
		other.start();
		assertEquals("a stop ends the error", 45 * 1024, play(other, stream, 0).frames());
	}

	public void testStates() throws Exception {
		if (!decodes())
			return;
		Stream stream = stream(AAC, R.raw.packets_aac);
		MediaCodec codec = MediaCodec.createDecoderByType(AAC);
		codecs.add(codec);
		assertThrows(IllegalStateException.class, codec::start);
		assertThrows(IllegalStateException.class, codec::flush);
		assertThrows(IllegalStateException.class, codec::getOutputFormat);
		assertThrows(IllegalArgumentException.class, () -> codec.configure(stream.format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE));
		MediaFormat rateless = new MediaFormat();
		rateless.setString(MediaFormat.KEY_MIME, AAC);
		assertThrows(IllegalArgumentException.class, () -> codec.configure(rateless, null, null, 0));
		codec.configure(stream.format, null, null, 0);
		assertThrows(IllegalStateException.class, () -> codec.configure(stream.format, null, null, 0));
		assertThrows(IllegalStateException.class, () -> codec.dequeueInputBuffer(0));
		codec.start();
		assertThrows(IllegalStateException.class, codec::start);
		assertThrows(IllegalStateException.class, () -> codec.queueInputBuffer(0, 0, 0, 0, 0));
		int index = codec.dequeueInputBuffer(0);
		int capacity = codec.getInputBuffer(index).capacity();
		assertThrows(IllegalArgumentException.class, () -> codec.queueInputBuffer(index, 1, capacity, 0, 0));
		codec.stop();
		codec.configure(stream.format, null, null, 0);
		codec.start();
		assertEquals("used again after a stop", 45 * 1024, play(codec, stream, 0).frames());
		codec.release();
		codec.release();
		assertThrows(IllegalStateException.class, () -> codec.configure(stream.format, null, null, 0));
		assertThrows(IllegalStateException.class, codec::getName);
	}

	public void testAnAppsEndClosesItsDecoders() throws Exception {
		if (!decodes())
			return;
		int before = ATLTestHooks.openMediaCodecs();
		Stream stream = stream(AAC, R.raw.packets_aac);
		ATLLoadedApp other = ATLTestHooks.newApp(ATLLoadedApp.ofCurrentThread().pkg);
		FutureTask<MediaCodec> made = new FutureTask<>(() -> started(stream));
		new Thread(other.group, made).start();
		MediaCodec theirs = made.get(5, TimeUnit.SECONDS);
		MediaCodec ours = started(stream);
		assertEquals(before + 2, ATLTestHooks.openMediaCodecs());
		FutureTask<Integer> waiting = task(() -> theirs.dequeueOutputBuffer(new MediaCodec.BufferInfo(), FOREVER));
		Thread.sleep(100);
		assertFalse(waiting.isDone());
		ATLTestHooks.endApp(other);
		try {
			waiting.get(5, TimeUnit.SECONDS);
			fail("a buffer of a closed decoder");
		} catch (ExecutionException e) {
			assertEquals("the wait ends", MediaCodec.CodecException.class, e.getCause().getClass());
		}
		assertEquals("theirs is closed", before + 1, ATLTestHooks.openMediaCodecs());
		assertThrows(MediaCodec.CodecException.class, () -> theirs.dequeueInputBuffer(0));
		theirs.release();
		assertEquals(45 * 1024, play(ours, stream, 0).frames());
		FutureTask<Void> late = new FutureTask<>(() -> {
			assertThrows(IllegalArgumentException.class, () -> started(stream));
			return null;
		});
		new Thread(other.group, late).start();
		late.get(5, TimeUnit.SECONDS);
		assertEquals("an ended app opens none", before + 1, ATLTestHooks.openMediaCodecs());
		ours.release();
		assertEquals(before, ATLTestHooks.openMediaCodecs());
	}

	public void testTheList() throws Exception {
		MediaCodecInfo[] infos = new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos();
		assertEquals(infos.length, MediaCodecList.getCodecCount());
		assertEquals(infos.length, new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos().length);
		assertNull(new MediaCodecList(MediaCodecList.ALL_CODECS).findEncoderForFormat(MediaFormat.createAudioFormat(AAC, 44100, 2)));
		assertThrows(IOException.class, () -> MediaCodec.createDecoderByType("audio/no-such"));
		assertThrows(IllegalArgumentException.class, () -> MediaCodecList.getCodecInfoAt(infos.length));
		if (!decodes()) {
			assertNull(new MediaCodecList(MediaCodecList.ALL_CODECS).findDecoderForFormat(MediaFormat.createAudioFormat(AAC, 44100, 2)));
			return;
		}
		for (String mime : new String[] {AAC, MP3, OPUS, FLAC}) {
			String name = new MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(MediaFormat.createAudioFormat(mime, 48000, 2));
			assertNotNull(mime, name);
			MediaCodec codec = MediaCodec.createByCodecName(name);
			codecs.add(codec);
			assertEquals(name, codec.getName());
			MediaCodecInfo info = codec.getCodecInfo();
			assertFalse(info.isEncoder());
			assertTrue(info.isSoftwareOnly());
			assertEquals(1, info.getSupportedTypes().length);
			assertEquals(mime, info.getSupportedTypes()[0]);
			assertNotNull(info.getCapabilitiesForType(mime).getAudioCapabilities());
		}
		MediaCodecInfo.CodecCapabilities aac = MediaCodec.createDecoderByType("AUDIO/MP4A-LATM").getCodecInfo().getCapabilitiesForType(AAC);
		assertEquals(8, aac.getAudioCapabilities().getMaxInputChannelCount());
		assertTrue(aac.getAudioCapabilities().isSampleRateSupported(44100));
		assertFalse(aac.getAudioCapabilities().isSampleRateSupported(44000));
		assertEquals(3, aac.profileLevels.length);
		assertNull("a rate no decoder takes", new MediaCodecList(MediaCodecList.ALL_CODECS).findDecoderForFormat(MediaFormat.createAudioFormat(MP3, 96000, 2)));
		for (MediaCodecInfo info : infos)
			if (info.getSupportedTypes()[0].equals(MediaFormat.MIMETYPE_VIDEO_AVC)) {
				MediaCodecInfo.VideoCapabilities video = info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).getVideoCapabilities();
				assertTrue(video.isSizeSupported(1920, 1080));
				assertFalse(video.isSizeSupported(8192, 4320));
			}
	}

	// apps copy a whole decoded packet into one buffer
	public void testOpusBuffersHoldSixteenKiB() throws Exception {
		if (!decodes())
			return;
		MediaCodec codec = started(new Stream(MediaFormat.createAudioFormat(OPUS, 48000, 2), null));
		int input = codec.dequeueInputBuffer(0);
		assertTrue(input >= 0);
		assertTrue(codec.getInputBuffer(input).capacity() >= MIN_BUFFER);
		for (ByteBuffer output : codec.getOutputBuffers())
			assertTrue(output.capacity() >= MIN_BUFFER);
	}

	// apps on getInputBuffers() put() into the buffer without clearing it first
	public void testADequeuedInputBufferIsCleared() throws Exception {
		if (!decodes())
			return;
		MediaCodec codec = started(new Stream(MediaFormat.createAudioFormat(OPUS, 48000, 2), null));
		int first = codec.dequeueInputBuffer(0);
		assertTrue(first >= 0);
		codec.getInputBuffers()[first].put(new byte[10]);
		codec.queueInputBuffer(first, 0, 0, 0, 0);
		for (int n = 0; n < 64; n++) {
			int index = codec.dequeueInputBuffer(0);
			assertTrue(index >= 0);
			if (index == first) {
				ByteBuffer buffer = codec.getInputBuffers()[index];
				assertEquals(0, buffer.position());
				assertEquals(buffer.capacity(), buffer.limit());
				return;
			}
			codec.queueInputBuffer(index, 0, 0, 0, 0);
		}
		fail("input buffer " + first + " never came back");
	}

	public void testAnUnknownNameIsAnIllegalArgument() {
		assertThrows(IllegalArgumentException.class, () -> MediaCodec.createByCodecName("no.such.codec"));
	}
}

package dev.dine.framework.media;

import android.media.MediaCodec;
import android.media.MediaFormat;
import java.nio.ByteBuffer;

public class MediaCodecTest extends android.test.InstrumentationTestCase {
	private static final int MIN_BUFFER = 16 * 1024;

	// apps copy a whole decoded packet into one buffer
	public void testOpusBuffersHoldSixteenKiB() throws Exception {
		MediaCodec codec = MediaCodec.createDecoderByType("audio/opus");
		try {
			codec.configure(MediaFormat.createAudioFormat("audio/opus", 48000, 2), null, null, 0);
			codec.start();
			int input = codec.dequeueInputBuffer(0);
			assertTrue(input >= 0);
			assertTrue(codec.getInputBuffer(input).capacity() >= MIN_BUFFER);
			for (ByteBuffer output : codec.getOutputBuffers())
				assertTrue(output.capacity() >= MIN_BUFFER);
		} finally {
			codec.release();
		}
	}

	// apps on getInputBuffers() put() into the buffer without clearing it first
	public void testADequeuedInputBufferIsCleared() throws Exception {
		MediaCodec codec = MediaCodec.createDecoderByType("audio/opus");
		try {
			codec.configure(MediaFormat.createAudioFormat("audio/opus", 48000, 2), null, null, 0);
			codec.start();
			int first = codec.dequeueInputBuffer(0);
			assertTrue(first >= 0);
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
		} finally {
			codec.release();
		}
	}

	public void testAnUnknownNameIsAnIllegalArgument() throws Exception {
		try {
			MediaCodec.createByCodecName("no.such.codec");
			fail();
		} catch (IllegalArgumentException e) {
		}
	}
}

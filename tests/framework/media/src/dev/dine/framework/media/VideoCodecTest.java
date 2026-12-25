// SPDX-License-Identifier: MIT
package dev.dine.framework.media;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.SystemClock;
import android.view.View;
import android.view.SurfaceView;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// On clip.h264: ten frames of 160x120, one slice each, made by
// ffmpeg -f lavfi -i testsrc=size=160x120:rate=10:duration=1 -c:v libx264 -pix_fmt yuv420p -bsf:v h264_mp4toannexb
// A build without video decoders (all but gtk)
// has none to make: there each test checks that and ends.
public class VideoCodecTest extends android.test.InstrumentationTestCase {
	private static final String AVC = MediaFormat.MIMETYPE_VIDEO_AVC;
	private static final int EOS = MediaCodec.BUFFER_FLAG_END_OF_STREAM;
	private static final long PACKET_US = 1000;
	private static final int BUFFERS = 4;

	private MediaCodec codec;
	private SurfaceView view;
	private byte[] sps, pps;
	private final List<byte[]> packets = new ArrayList<>();
	private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

	@Override
	protected void tearDown() throws Exception {
		if (codec != null)
			codec.release();
		super.tearDown();
	}

	private boolean decodes() {
		MediaFormat format = MediaFormat.createVideoFormat(AVC, 160, 120);
		if (new MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(format) != null)
			return true;
		try {
			MediaCodec.createDecoderByType(AVC);
		} catch (IOException e) {
			return false;
		}
		fail("a decoder that isn't listed");
		return false;
	}

	// the parameter sets apart; a packet ends with its slice
	private void readClip() throws IOException {
		ByteArrayOutputStream all = new ByteArrayOutputStream();
		try (InputStream in = getInstrumentation().getContext().getResources().openRawResource(R.raw.clip)) {
			byte[] some = new byte[8192];
			for (int n; (n = in.read(some)) > 0;)
				all.write(some, 0, n);
		}
		byte[] clip = all.toByteArray();
		int packet = 0;
		for (int at = 0; at < clip.length;) {
			int next = at + 4;
			while (next < clip.length && !(next + 3 < clip.length && clip[next] == 0 && clip[next + 1] == 0 && (clip[next + 2] == 1 || clip[next + 2] == 0 && clip[next + 3] == 1)))
				next++;
			int type = clip[clip[at + 2] == 1 ? at + 3 : at + 4] & 0x1f;
			if (type == 7)
				sps = Arrays.copyOfRange(clip, at, next);
			else if (type == 8)
				pps = Arrays.copyOfRange(clip, at, next);
			if (type == 7 || type == 8)
				packet = next;
			if (type == 1 || type == 5) {
				packets.add(Arrays.copyOfRange(clip, packet, next));
				packet = next;
			}
			at = next;
		}
		assertEquals(10, packets.size());
	}

	private void start() throws Exception {
		readClip();
		getInstrumentation().runOnMainSync(() -> view = new SurfaceView(getInstrumentation().getContext()));
		MediaFormat format = MediaFormat.createVideoFormat(AVC, 160, 120);
		format.setByteBuffer("csd-0", ByteBuffer.wrap(sps));
		format.setByteBuffer("csd-1", ByteBuffer.wrap(pps));
		codec = MediaCodec.createDecoderByType(AVC);
		codec.configure(format, view.getHolder().getSurface(), null, 0);
		codec.start();
	}

	private boolean queue(byte[] packet, long timeUs, int flags) {
		int index = codec.dequeueInputBuffer(0);
		if (index < 0)
			return false;
		codec.getInputBuffer(index).put(packet);
		codec.queueInputBuffer(index, 0, packet.length, timeUs, flags);
		return true;
	}

	private int take() {
		int index = codec.dequeueOutputBuffer(info, 0);
		return index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED ? codec.dequeueOutputBuffer(info, 0) : index;
	}

	// what the view's finalizer does; the frames' references then hold the widget alone
	private void freeWidget() throws Exception {
		Method destructor = View.class.getDeclaredMethod("native_destructor", long.class);
		destructor.setAccessible(true);
		destructor.invoke(view, view.widget);
		view.widget = 0;
	}

	// GTK reports a dead widget there and goes on; the harness makes stderr a file
	private static int criticals() throws IOException {
		File stderr = new File("/proc/self/fd/2").getCanonicalFile();
		if (!stderr.isFile())
			return 0;
		return new String(Files.readAllBytes(stderr.toPath()), StandardCharsets.UTF_8).split("-CRITICAL \\*\\*", -1).length - 1;
	}

	public void testAReleaseWithFramesScheduled() throws Exception {
		if (!decodes())
			return;
		start();
		int criticals = criticals();
		long due = System.nanoTime() + 1000 * 1000000L;
		List<Long> times = new ArrayList<>();
		int next = 0;
		boolean ended = false;
		for (int turn = 0; turn < 100 && !ended; turn++) {
			if (next < packets.size() && queue(packets.get(next), next * PACKET_US, next == packets.size() - 1 ? EOS : 0))
				next++;
			int index = take();
			if (index < 0)
				continue;
			ended = (info.flags & EOS) != 0;
			if (info.size > 0) {
				// half of them at once, the rest after the codec is gone
				codec.releaseOutputBuffer(index, times.size() < 5 ? 0 : due + times.size() * 20 * 1000000L);
				times.add(info.presentationTimeUs);
			} else {
				codec.releaseOutputBuffer(index, false);
			}
		}
		codec.release();
		freeWidget();
		assertTrue("the end came", ended);
		assertEquals("the end has its packet's time", 9 * PACKET_US, info.presentationTimeUs);
		assertEquals(10, times.size());
		assertTrue("released before the frames are due", System.nanoTime() < due);
		SystemClock.sleep((due - System.nanoTime()) / 1000000 + 400);
		getInstrumentation().runOnMainSync(() -> {});
		assertEquals("GTK's criticals", criticals, criticals());
	}

	public void testBrokenPacketsBehindFullOutputs() throws Exception {
		if (!decodes())
			return;
		start();
		byte[] junk = new byte[200];
		Arrays.fill(junk, (byte)0xff);
		int[] held = new int[BUFFERS];
		int taken = 0, next = 0;
		while (taken < BUFFERS) {
			assertTrue("an input buffer", queue(packets.get(next), next * PACKET_US, 0));
			next++;
			for (int index = taken < BUFFERS ? take() : -1; index >= 0; index = taken < BUFFERS ? take() : -1)
				held[taken++] = index;
		}
		assertTrue("one more, whose frame the decoder keeps", queue(packets.get(next), next * PACKET_US, 0));
		int broken = 0;
		while (broken < 10 && queue(junk, 0, 0))
			broken++;
		assertEquals("the decoder holds one, the input buffers the rest", 1 + BUFFERS, broken);
		for (int i = 0; i < 2; i++) {
			codec.releaseOutputBuffer(held[i], false);
			take();
		}
		for (int i = 0; i < BUFFERS; i++)
			assertTrue("input buffer " + i + " is back", codec.dequeueInputBuffer(0) >= 0);
	}

	public void testADecoderFFmpegDoesNotHave() throws Exception {
		if (!decodes())
			return;
		codec = MediaCodec.createDecoderByType(AVC);
		getInstrumentation().runOnMainSync(() -> view = new SurfaceView(getInstrumentation().getContext()));
		MediaCodecInfo listing = codec.getCodecInfo();
		Field name = MediaCodecInfo.class.getDeclaredField("mName");
		name.setAccessible(true);
		Object listed_name = name.get(listing);
		name.set(listing, "no_such_decoder");
		try {
			codec.configure(MediaFormat.createVideoFormat(AVC, 160, 120), view.getHolder().getSurface(), null, 0);
			fail("configured");
		} catch (MediaCodec.CodecException e) {
			// as wanted
		} finally {
			name.set(listing, listed_name);
		}
	}
}

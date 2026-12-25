// SPDX-License-Identifier: MIT
package dev.dine.framework.media;

import android.atl.ATLPermissions;
import android.atl.ATLTestHooks;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

// On the test microphone, at the stepped sink's 48000 Hz and 256 frames per buffer: a record's least
// buffer is 512 frames (AudioRecord::getMinFrameCount, twice the device's).
public class AudioRecordTest extends android.test.InstrumentationTestCase {
	private static final String PKG = "dev.dine.framework.media";
	private static final String MICROPHONE = "android.permission.RECORD_AUDIO";
	private static final int RATE = 48000;
	private final List<AudioRecord> records = new ArrayList<>();

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ATLTestHooks.takeAccess();
		try {
			ATLTestHooks.setAccess(ATLPermissions.KIND_MICROPHONE, ATLPermissions.ACCESS_GRANTED);
			ATLTestHooks.setPermissionFlags(PKG, MICROPHONE, ATLPermissions.GRANTED);
			ATLTestHooks.takeMediaSink();
		} catch (Throwable t) {
			ATLTestHooks.releaseAccess(); // JUnit 3 skips tearDown after a failed setUp
			throw t;
		}
	}

	@Override
	protected void tearDown() throws Exception {
		try {
			for (AudioRecord record : records)
				record.release();
			ATLTestHooks.releaseMediaSink();
			ATLTestHooks.resetPermissions(PKG);
		} finally {
			ATLTestHooks.releaseAccess();
		}
		super.tearDown();
	}

	private AudioRecord record(int mask, int encoding, int bytes) {
		AudioRecord record = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE, mask, encoding, bytes);
		records.add(record);
		return record;
	}

	private AudioRecord recording(int mask, int encoding, int bytes) {
		AudioRecord record = record(mask, encoding, bytes);
		assertEquals(AudioRecord.STATE_INITIALIZED, record.getState());
		record.startRecording();
		return record;
	}

	public void testMinBufferSize() {
		assertEquals(512 * 2, AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT));
		assertEquals(512 * 2 * 4, AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_FLOAT));
		// 2 * ceil(256 * 44100 / 48000)
		assertEquals(472, AudioRecord.getMinBufferSize(44100, AudioFormat.CHANNEL_CONFIGURATION_MONO, AudioFormat.ENCODING_PCM_8BIT));
		assertEquals(AudioRecord.ERROR_BAD_VALUE, AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_LEFT, AudioFormat.ENCODING_PCM_16BIT));
		assertEquals(AudioRecord.ERROR_BAD_VALUE, AudioRecord.getMinBufferSize(0, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT));
		assertEquals(AudioRecord.ERROR_BAD_VALUE, AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_DEFAULT));
	}

	public void testRecordsWhatTheMicrophoneCaptures() {
		int before = ATLTestHooks.mediaSession();
		AudioRecord record = record(AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT, 4096);
		assertEquals(AudioRecord.STATE_INITIALIZED, record.getState());
		assertEquals(AudioRecord.RECORDSTATE_STOPPED, record.getRecordingState());
		assertEquals(1024, record.getBufferSizeInFrames());
		ATLTestHooks.feedMicrophone(new short[] {9, 9});
		record.startRecording();
		assertEquals(AudioRecord.RECORDSTATE_RECORDING, record.getRecordingState());
		int recording = ATLTestHooks.mediaSession();
		assertTrue("the session records: " + before + " then " + recording, recording >= 4 && (before < 0 || recording == before + 4));
		ATLTestHooks.feedMicrophone(new short[] {1, -2, 3, -4});
		short[] got = new short[6];
		assertEquals("whole frames, the earlier feed not captured", 4, record.read(got, 1, 5));
		assertEquals("[0, 1, -2, 3, -4, 0]", java.util.Arrays.toString(got));
		assertEquals(0, record.read(got, 0, 6, AudioRecord.READ_NON_BLOCKING));
		record.stop();
		assertEquals(AudioRecord.RECORDSTATE_STOPPED, record.getRecordingState());
		assertEquals(recording - 4, ATLTestHooks.mediaSession());
	}

	public void testABlockingReadReturnsAtTheStop() throws Exception {
		final AudioRecord record = recording(AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 2048);
		final short[] got = new short[100];
		final int[] read = new int[1];
		Thread reader = new Thread(() -> read[0] = record.read(got, 0, got.length));
		reader.start();
		Thread.sleep(50);
		ATLTestHooks.feedMicrophone(new short[] {7, 8});
		Thread.sleep(50);
		assertTrue(reader.isAlive());
		record.stop();
		reader.join(5000);
		assertFalse(reader.isAlive());
		assertEquals(2, read[0]);
		assertEquals(8, got[1]);
	}

	public void testEightBitsAndFloats() {
		AudioRecord bytes = recording(AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_8BIT, 1024);
		AudioRecord floats = recording(AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, 4096);
		ATLTestHooks.feedMicrophone(new short[] {0, 16384, -32768});
		byte[] b = new byte[3];
		assertEquals(3, bytes.read(b, 0, 3));
		assertEquals("[-128, -64, 0]", java.util.Arrays.toString(b));
		float[] f = new float[3];
		assertEquals(AudioRecord.ERROR_INVALID_OPERATION, floats.read(new short[3], 0, 3));
		assertEquals(AudioRecord.ERROR_INVALID_OPERATION, bytes.read(f, 0, 3, AudioRecord.READ_BLOCKING));
		assertEquals(3, floats.read(f, 0, 3, AudioRecord.READ_NON_BLOCKING));
		assertEquals(0.5f, f[1]);
		assertEquals(-1f, f[2]);
	}

	public void testByteBuffers() {
		AudioRecord record = recording(AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 1024);
		ATLTestHooks.feedMicrophone(new short[] {0x0102, 0x0304, 0x0506});
		ByteBuffer direct = ByteBuffer.allocateDirect(4);
		assertEquals("as far as its capacity", 4, record.read(direct, 6));
		assertEquals(0x0102, direct.order(java.nio.ByteOrder.nativeOrder()).getShort(0));
		assertEquals(AudioRecord.ERROR_BAD_VALUE, record.read(ByteBuffer.allocate(4), 4));
		assertEquals(2, record.read(new byte[3], 0, 3));
	}

	public void testBadArguments() {
		AudioRecord record = recording(AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 1024);
		assertEquals(AudioRecord.ERROR_BAD_VALUE, record.read(new short[4], 0, 4, 7));
		assertEquals(AudioRecord.ERROR_BAD_VALUE, record.read(new short[4], 2, 4));
		assertEquals(AudioRecord.ERROR_BAD_VALUE, record.read(new byte[4], -1, 2));
		assertEquals(AudioRecord.ERROR_BAD_VALUE, record.read((ByteBuffer)null, 2));
		for (int[] args : new int[][] {{MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 1023},
		                               {11, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 1024},
		                               {MediaRecorder.AudioSource.MIC, 3000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 1024},
		                               {MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_LEFT, AudioFormat.ENCODING_PCM_16BIT, 1024},
		                               {MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_AC3, 1024}}) {
			try {
				new AudioRecord(args[0], args[1], args[2], args[3], args[4]);
				fail("no IllegalArgumentException for " + java.util.Arrays.toString(args));
			} catch (IllegalArgumentException expected) {
			}
		}
	}

	public void testTheBuildersDefaults() {
		AudioRecord record = new AudioRecord.Builder().build();
		records.add(record);
		assertEquals(MediaRecorder.AudioSource.DEFAULT, record.getAudioSource());
		assertEquals(AudioFormat.ENCODING_PCM_16BIT, record.getAudioFormat());
		assertEquals(AudioFormat.CHANNEL_IN_MONO, record.getChannelConfiguration());
		assertEquals(RATE, record.getSampleRate());
		assertEquals(512, record.getBufferSizeInFrames());
		assertTrue(record.getAudioSessionId() > 0);
		try {
			new AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.HOTWORD);
			fail("HOTWORD is no public source");
		} catch (IllegalArgumentException expected) {
		}
		try {
			new AudioRecord.Builder().setBufferSizeInBytes(0);
			fail("no IllegalArgumentException for a buffer of 0");
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testNoPermissionNoRecord() {
		ATLTestHooks.setPermissionFlags(PKG, MICROPHONE, PackageManager.FLAG_PERMISSION_USER_SET);
		AudioRecord record = record(AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 1024);
		assertEquals(AudioRecord.STATE_UNINITIALIZED, record.getState());
		assertEquals(AudioRecord.ERROR_INVALID_OPERATION, record.read(new short[2], 0, 2));
		try {
			record.getBufferSizeInFrames();
			fail("no IllegalStateException from getBufferSizeInFrames");
		} catch (IllegalStateException expected) {
		}
		try {
			record.startRecording();
			fail("no IllegalStateException");
		} catch (IllegalStateException expected) {
		}
		try {
			new AudioRecord.Builder().build();
			fail("no UnsupportedOperationException");
		} catch (UnsupportedOperationException expected) {
		}
	}

	// AudioPolicyService::startInput checks again: a record made before the denial doesn't start
	public void testTheStartChecksThePermission() {
		AudioRecord record = record(AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 1024);
		int before = ATLTestHooks.mediaSession();
		ATLTestHooks.setPermissionFlags(PKG, MICROPHONE, PackageManager.FLAG_PERMISSION_USER_SET);
		record.startRecording();
		assertEquals(AudioRecord.RECORDSTATE_STOPPED, record.getRecordingState());
		assertEquals(before, ATLTestHooks.mediaSession());
		ATLTestHooks.feedMicrophone(new short[] {1});
		assertEquals("a stopped record's read doesn't wait", 0, record.read(new short[1], 0, 1));
	}

	public void testADeniedHostNoRecord() {
		ATLTestHooks.setAccess(ATLPermissions.KIND_MICROPHONE, ATLPermissions.ACCESS_DENIED);
		assertEquals(AudioRecord.STATE_UNINITIALIZED, record(AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 1024).getState());
	}

	public void testReleaseEndsTheRecording() {
		AudioRecord record = recording(AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 1024);
		int recording = ATLTestHooks.mediaSession();
		record.release();
		assertEquals(AudioRecord.STATE_UNINITIALIZED, record.getState());
		try {
			record.getBufferSizeInFrames();
			fail("no IllegalStateException after the release");
		} catch (IllegalStateException expected) {
		}
		assertEquals(recording - 4, ATLTestHooks.mediaSession());
		assertEquals(AudioRecord.ERROR_INVALID_OPERATION, record.read(new short[2], 0, 2));
	}

	// the release comes between the start's look at the state and its turn on the lock
	public void testAReleaseBeforeTheStartsTurn() throws Exception {
		AudioRecord record = record(AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 1024);
		java.lang.reflect.Field field = AudioRecord.class.getDeclaredField("mRecordingStateLock");
		field.setAccessible(true);
		int sets = ATLTestHooks.mediaSessionSets();
		Throwable[] thrown = new Throwable[1];
		Thread starter = new Thread(() -> {
			try {
				record.startRecording();
			} catch (Throwable t) {
				thrown[0] = t;
			}
		});
		synchronized (field.get(record)) {
			starter.start();
			for (int i = 0; i < 500 && starter.getState() != Thread.State.BLOCKED; i++)
				Thread.sleep(10);
			assertEquals(Thread.State.BLOCKED, starter.getState());
			record.release();
		}
		starter.join();
		assertEquals("no recording begins", sets, ATLTestHooks.mediaSessionSets());
		assertTrue("the start throws: " + thrown[0], thrown[0] instanceof IllegalStateException);
		assertEquals(AudioRecord.RECORDSTATE_STOPPED, record.getRecordingState());
	}

	public void testTwoRecordsShareTheSession() {
		AudioRecord first = recording(AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 1024);
		AudioRecord second = recording(AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 1024);
		int recording = ATLTestHooks.mediaSession();
		first.stop();
		assertEquals("one records still", recording, ATLTestHooks.mediaSession());
		ATLTestHooks.feedMicrophone(new short[] {5});
		short[] got = new short[1];
		assertEquals(0, first.read(got, 0, 1));
		assertEquals(1, second.read(got, 0, 1));
		second.stop();
		assertEquals(recording - 4, ATLTestHooks.mediaSession());
	}
}

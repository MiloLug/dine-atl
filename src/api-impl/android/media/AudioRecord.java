/*
 * Portions Copyright (C) 2008 The Android Open Source Project, from
 * media/java/android/media/AudioRecord.java and frameworks/av media/libaudioclient/AudioRecord.cpp at
 * android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md.
 */
package android.media;

import android.Manifest;
import android.atl.ATLAudioFocus;
import android.atl.ATLLoadedApp;
import android.atl.ATLPermissions;
import android.content.pm.PackageManager;
import android.util.Log;
import java.nio.ByteBuffer;

public class AudioRecord {
	private static final String TAG = "android.media.AudioRecord";

	/* Copyright (C) 2008 The Android Open Source Project */
	public static final int STATE_UNINITIALIZED = 0;
	public static final int STATE_INITIALIZED = 1;
	public static final int RECORDSTATE_STOPPED = 1;
	public static final int RECORDSTATE_RECORDING = 3;
	public static final int SUCCESS = 0;
	public static final int ERROR = -1;
	public static final int ERROR_BAD_VALUE = -2;
	public static final int ERROR_INVALID_OPERATION = -3;
	public static final int ERROR_DEAD_OBJECT = -6;
	public static final int READ_BLOCKING = 0;
	public static final int READ_NON_BLOCKING = 1;

	private int mSampleRate;
	private int mChannelCount;
	private int mChannelMask;
	private int mChannelIndexMask;
	private int mAudioFormat;
	private int mRecordSource;
	private int mRequestedFrames;
	private int mFrames;
	private int mSessionId = AudioManager.AUDIO_SESSION_ID_GENERATE;
	private volatile int mState = STATE_UNINITIALIZED;

	private final ATLLoadedApp mApp = ATLLoadedApp.ofCurrentThread();
	/** ATLAudioFocus keeps it while this records: a leading back to the record would keep that too. */
	private final Object mToken = new Object();
	private final Object mRecordingStateLock = new Object();
	// guarded by mRecordingStateLock
	private long mRecord;
	private int mRecordingState = RECORDSTATE_STOPPED;

	/* Copyright (C) 2008 The Android Open Source Project */
	public AudioRecord(int audioSource, int sampleRateInHz, int channelConfig, int audioFormat,
			int bufferSizeInBytes)
	throws IllegalArgumentException {
		this((new AudioAttributes.Builder())
					.setInternalCapturePreset(audioSource)
					.build(),
				(new AudioFormat.Builder())
					.setChannelMask(getChannelMaskFromLegacyConfig(channelConfig,
										true))
					.setEncoding(audioFormat)
					.setSampleRate(sampleRateInHz)
					.build(),
				bufferSizeInBytes,
				AudioManager.AUDIO_SESSION_ID_GENERATE);
	}

	public AudioRecord(AudioAttributes attributes, AudioFormat format, int bufferSizeInBytes,
			int sessionId) throws IllegalArgumentException {
		if (attributes == null) {
			throw new IllegalArgumentException("Illegal null AudioAttributes");
		}
		if (format == null) {
			throw new IllegalArgumentException("Illegal null AudioFormat");
		}

		int rate = format.getSampleRate();
		if (rate == AudioFormat.SAMPLE_RATE_UNSPECIFIED) {
			rate = 0;
		}

		int encoding = AudioFormat.ENCODING_DEFAULT;
		if ((format.getPropertySetMask() & AudioFormat.AUDIO_FORMAT_HAS_PROPERTY_ENCODING) != 0) {
			encoding = format.getEncoding();
		}

		audioParamCheck(attributes.getCapturePreset(), rate, encoding);

		if ((format.getPropertySetMask()
				& AudioFormat.AUDIO_FORMAT_HAS_PROPERTY_CHANNEL_INDEX_MASK) != 0) {
			mChannelIndexMask = format.getChannelIndexMask();
			mChannelCount = format.getChannelCount();
		}
		if ((format.getPropertySetMask()
				& AudioFormat.AUDIO_FORMAT_HAS_PROPERTY_CHANNEL_MASK) != 0) {
			mChannelMask = getChannelMaskFromLegacyConfig(format.getChannelMask(), false);
			mChannelCount = format.getChannelCount();
		} else if (mChannelIndexMask == 0) {
			mChannelMask = getChannelMaskFromLegacyConfig(AudioFormat.CHANNEL_IN_DEFAULT, false);
			mChannelCount = AudioFormat.channelCountFromInChannelMask(mChannelMask);
		}

		audioBuffSizeCheck(bufferSizeInBytes);

		if (mSampleRate == AudioFormat.SAMPLE_RATE_UNSPECIFIED)
			mSampleRate = AudioManager.nativeOutputRate();
		int minFrames = minFrameCount(mSampleRate);
		if (minFrames > 0 && permitted()) {
			mFrames = Math.max(mRequestedFrames, minFrames);
			mRecord = native_open(mSampleRate, mChannelCount, mAudioFormat, mFrames);
		}
		if (mRecord == 0) {
			Log.e(TAG, "no record of " + mSampleRate + " Hz, " + mChannelCount + " channels: no permission or no microphone");
			return;
		}
		mSessionId = sessionId != AudioManager.AUDIO_SESSION_ID_GENERATE ? sessionId : AudioManager.newSessionId();
		mState = STATE_INITIALIZED;
	}

	private boolean permitted() {
		return mApp != null && ATLPermissions.check(Manifest.permission.RECORD_AUDIO, mApp.pkg) == PackageManager.PERMISSION_GRANTED;
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	private static int getChannelMaskFromLegacyConfig(int inChannelConfig,
			boolean allowLegacyConfig) {
		int mask;
		switch (inChannelConfig) {
		case AudioFormat.CHANNEL_IN_DEFAULT:
		case AudioFormat.CHANNEL_IN_MONO:
		case AudioFormat.CHANNEL_CONFIGURATION_MONO:
			mask = AudioFormat.CHANNEL_IN_MONO;
			break;
		case AudioFormat.CHANNEL_IN_STEREO:
		case AudioFormat.CHANNEL_CONFIGURATION_STEREO:
			mask = AudioFormat.CHANNEL_IN_STEREO;
			break;
		case (AudioFormat.CHANNEL_IN_FRONT | AudioFormat.CHANNEL_IN_BACK):
			mask = inChannelConfig;
			break;
		default:
			throw new IllegalArgumentException("Unsupported channel configuration.");
		}

		if (!allowLegacyConfig && ((inChannelConfig == AudioFormat.CHANNEL_CONFIGURATION_MONO)
				|| (inChannelConfig == AudioFormat.CHANNEL_CONFIGURATION_STEREO))) {
			// only happens with the constructor that uses AudioAttributes and AudioFormat
			throw new IllegalArgumentException("Unsupported deprecated configuration.");
		}

		return mask;
	}

	private void audioParamCheck(int audioSource, int sampleRateInHz, int audioFormat)
			throws IllegalArgumentException {
		if ( (audioSource < MediaRecorder.AudioSource.DEFAULT) ||
			 ((audioSource > MediaRecorder.getAudioSourceMax()) &&
			  (audioSource != MediaRecorder.AudioSource.RADIO_TUNER) &&
			  (audioSource != MediaRecorder.AudioSource.ECHO_REFERENCE) &&
			  (audioSource != MediaRecorder.AudioSource.HOTWORD)) )  {
			throw new IllegalArgumentException("Invalid audio source " + audioSource);
		}
		mRecordSource = audioSource;

		if ((sampleRateInHz < AudioFormat.SAMPLE_RATE_HZ_MIN ||
				sampleRateInHz > AudioFormat.SAMPLE_RATE_HZ_MAX) &&
				sampleRateInHz != AudioFormat.SAMPLE_RATE_UNSPECIFIED) {
			throw new IllegalArgumentException(sampleRateInHz
					+ "Hz is not a supported sample rate.");
		}
		mSampleRate = sampleRateInHz;

		switch (audioFormat) {
		case AudioFormat.ENCODING_DEFAULT:
			mAudioFormat = AudioFormat.ENCODING_PCM_16BIT;
			break;
		case AudioFormat.ENCODING_PCM_FLOAT:
		case AudioFormat.ENCODING_PCM_16BIT:
		case AudioFormat.ENCODING_PCM_8BIT:
			mAudioFormat = audioFormat;
			break;
		default:
			throw new IllegalArgumentException("Unsupported sample encoding " + audioFormat
					+ ". Should be ENCODING_PCM_8BIT, ENCODING_PCM_16BIT, or ENCODING_PCM_FLOAT.");
		}
	}

	private void audioBuffSizeCheck(int audioBufferSize) throws IllegalArgumentException {
		int frameSizeInBytes = mChannelCount
			* (AudioFormat.getBytesPerSample(mAudioFormat));
		if ((audioBufferSize % frameSizeInBytes != 0) || (audioBufferSize < 1)) {
			throw new IllegalArgumentException("Invalid audio buffer size " + audioBufferSize
					+ " (frame size " + frameSizeInBytes + ")");
		}

		mRequestedFrames = audioBufferSize / frameSizeInBytes;
	}

	public static int getMinBufferSize(int sampleRateInHz, int channelConfig, int audioFormat) {
		int channelCount = 0;
		switch (channelConfig) {
		case AudioFormat.CHANNEL_IN_DEFAULT:
		case AudioFormat.CHANNEL_IN_MONO:
		case AudioFormat.CHANNEL_CONFIGURATION_MONO:
			channelCount = 1;
			break;
		case AudioFormat.CHANNEL_IN_STEREO:
		case AudioFormat.CHANNEL_CONFIGURATION_STEREO:
		case (AudioFormat.CHANNEL_IN_FRONT | AudioFormat.CHANNEL_IN_BACK):
			channelCount = 2;
			break;
		case AudioFormat.CHANNEL_INVALID:
		default:
			Log.e(TAG, "getMinBufferSize(): Invalid channel configuration.");
			return ERROR_BAD_VALUE;
		}

		if (audioFormat != AudioFormat.ENCODING_PCM_8BIT && audioFormat != AudioFormat.ENCODING_PCM_16BIT
				&& audioFormat != AudioFormat.ENCODING_PCM_FLOAT) {
			return ERROR_BAD_VALUE;
		}
		if (sampleRateInHz < AudioFormat.SAMPLE_RATE_HZ_MIN || sampleRateInHz > AudioFormat.SAMPLE_RATE_HZ_MAX) {
			return ERROR_BAD_VALUE;
		}
		int frames = minFrameCount(sampleRateInHz);
		return frames > 0 ? frames * channelCount * AudioFormat.getBytesPerSample(audioFormat) : ERROR;
	}

	// AudioRecord::getMinFrameCount: twice what one buffer of the device takes; 0 with no device
	private static int minFrameCount(int sampleRate) {
		int deviceRate = AudioManager.nativeOutputRate();
		int deviceFrames = AudioManager.nativeOutputFramesPerBuffer();
		if (deviceRate <= 0 || deviceFrames <= 0)
			return 0;
		return 2 * (int)(((long)deviceFrames * sampleRate + deviceRate - 1) / deviceRate);
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	public static class Builder {
		private AudioAttributes mAttributes;
		private AudioFormat mFormat;
		private int mBufferSizeInBytes;
		private int mSessionId = AudioManager.AUDIO_SESSION_ID_GENERATE;

		public Builder() {
		}

		public Builder setAudioSource(int source) throws IllegalArgumentException {
			if ( (source < MediaRecorder.AudioSource.DEFAULT) ||
					(source > MediaRecorder.getAudioSourceMax()) ) {
				throw new IllegalArgumentException("Invalid audio source " + source);
			}
			mAttributes = new AudioAttributes.Builder()
					.setInternalCapturePreset(source)
					.build();
			return this;
		}

		public Builder setAudioAttributes(AudioAttributes attributes)
				throws IllegalArgumentException {
			if (attributes == null) {
				throw new IllegalArgumentException("Illegal null AudioAttributes argument");
			}
			if (attributes.getCapturePreset() == MediaRecorder.AudioSource.AUDIO_SOURCE_INVALID) {
				throw new IllegalArgumentException(
						"No valid capture preset in AudioAttributes argument");
			}
			// keep reference, we only copy the data when building
			mAttributes = attributes;
			return this;
		}

		public Builder setAudioFormat(AudioFormat format) throws IllegalArgumentException {
			if (format == null) {
				throw new IllegalArgumentException("Illegal null AudioFormat argument");
			}
			// keep reference, we only copy the data when building
			mFormat = format;
			return this;
		}

		public Builder setBufferSizeInBytes(int bufferSizeInBytes) throws IllegalArgumentException {
			if (bufferSizeInBytes <= 0) {
				throw new IllegalArgumentException("Invalid buffer size " + bufferSizeInBytes);
			}
			mBufferSizeInBytes = bufferSizeInBytes;
			return this;
		}

		public Builder setSessionId(int sessionId) throws IllegalArgumentException {
			if (sessionId < 0) {
				throw new IllegalArgumentException("Invalid session ID " + sessionId);
			}
			mSessionId = sessionId;
			return this;
		}

		public AudioRecord build() throws UnsupportedOperationException {
			if (mFormat == null) {
				mFormat = new AudioFormat.Builder()
						.setEncoding(AudioFormat.ENCODING_PCM_16BIT)
						.setChannelMask(AudioFormat.CHANNEL_IN_MONO)
						.build();
			} else {
				if (mFormat.getEncoding() == AudioFormat.ENCODING_INVALID) {
					mFormat = new AudioFormat.Builder(mFormat)
							.setEncoding(AudioFormat.ENCODING_PCM_16BIT)
							.build();
				}
				if (mFormat.getChannelMask() == AudioFormat.CHANNEL_INVALID
						&& mFormat.getChannelIndexMask() == AudioFormat.CHANNEL_INVALID) {
					mFormat = new AudioFormat.Builder(mFormat)
							.setChannelMask(AudioFormat.CHANNEL_IN_MONO)
							.build();
				}
			}
			if (mAttributes == null) {
				mAttributes = new AudioAttributes.Builder()
						.setInternalCapturePreset(MediaRecorder.AudioSource.DEFAULT)
						.build();
			}
			try {
				// If the buffer size is not specified,
				// use a single frame for the buffer size and let the
				// native code figure out the minimum buffer size.
				if (mBufferSizeInBytes == 0) {
					mBufferSizeInBytes = mFormat.getChannelCount()
							* AudioFormat.getBytesPerSample(mFormat.getEncoding());
				}
				final AudioRecord record = new AudioRecord(
						mAttributes, mFormat, mBufferSizeInBytes, mSessionId);
				if (record.getState() == STATE_UNINITIALIZED) {
					// release is not necessary
					throw new UnsupportedOperationException("Cannot create AudioRecord");
				}
				return record;
			} catch (IllegalArgumentException e) {
				throw new UnsupportedOperationException(e.getMessage());
			}
		}
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	public int getSampleRate() {
		return mSampleRate;
	}

	public int getAudioSource() {
		return mRecordSource;
	}

	public int getAudioFormat() {
		return mAudioFormat;
	}

	public int getChannelConfiguration() {
		return mChannelMask;
	}

	public AudioFormat getFormat() {
		AudioFormat.Builder builder = new AudioFormat.Builder()
			.setSampleRate(mSampleRate)
			.setEncoding(mAudioFormat);
		if (mChannelMask != AudioFormat.CHANNEL_INVALID) {
			builder.setChannelMask(mChannelMask);
		}
		if (mChannelIndexMask != AudioFormat.CHANNEL_INVALID) {
			builder.setChannelIndexMask(mChannelIndexMask);
		}
		return builder.build();
	}

	public int getChannelCount() {
		return mChannelCount;
	}

	public int getState() {
		return mState;
	}

	public int getAudioSessionId() {
		return mSessionId;
	}

	public int getRecordingState() {
		synchronized (mRecordingStateLock) {
			return mRecordingState;
		}
	}

	public int getBufferSizeInFrames() {
		if (mState != STATE_INITIALIZED)
			throw new IllegalStateException("Unable to retrieve AudioRecord pointer for getBufferSizeInFrames()");
		return mFrames;
	}

	/** Stays stopped, with nothing thrown, when the app lost its permission meanwhile. */
	public void startRecording() throws IllegalStateException {
		if (mState != STATE_INITIALIZED) {
			throw new IllegalStateException("startRecording() called on an uninitialized AudioRecord.");
		}
		synchronized (mRecordingStateLock) {
			if (mRecord == 0)
				throw new IllegalStateException("startRecording() called on a released AudioRecord.");
			if (mRecordingState == RECORDSTATE_RECORDING || !permitted())
				return;
			// the session first: iOS captures under one that records only
			ATLAudioFocus.recording(mApp, mToken, true);
			native_start(mRecord);
			mRecordingState = RECORDSTATE_RECORDING;
		}
	}

	public void stop() throws IllegalStateException {
		if (mState != STATE_INITIALIZED) {
			throw new IllegalStateException("stop() called on an uninitialized AudioRecord.");
		}
		synchronized (mRecordingStateLock) {
			end();
		}
	}

	/** Under mRecordingStateLock. */
	private void end() {
		if (mRecordingState != RECORDSTATE_RECORDING)
			return;
		native_stop(mRecord);
		mRecordingState = RECORDSTATE_STOPPED;
		ATLAudioFocus.recording(mApp, mToken, false);
	}

	public void release() {
		// a subclass's stop too
		try {
			stop();
		} catch (IllegalStateException ise) {
		}
		releaseRecord();
	}

	private void releaseRecord() {
		synchronized (mRecordingStateLock) {
			end();
			if (mRecord != 0)
				native_release(mRecord);
			mRecord = 0;
			mState = STATE_UNINITIALIZED;
		}
	}

	@Override
	protected void finalize() throws Throwable {
		releaseRecord();
	}

	/** A reference for a read, which waits outside the lock; 0 once released. */
	private long hold() {
		synchronized (mRecordingStateLock) {
			if (mRecord != 0)
				native_hold(mRecord);
			return mRecord;
		}
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	public int read(byte[] audioData, int offsetInBytes, int sizeInBytes) {
		return read(audioData, offsetInBytes, sizeInBytes, READ_BLOCKING);
	}

	public int read(byte[] audioData, int offsetInBytes, int sizeInBytes,
			int readMode) {
		if (mState != STATE_INITIALIZED  || mAudioFormat == AudioFormat.ENCODING_PCM_FLOAT) {
			return ERROR_INVALID_OPERATION;
		}

		if ((readMode != READ_BLOCKING) && (readMode != READ_NON_BLOCKING)) {
			Log.e(TAG, "AudioRecord.read() called with invalid blocking mode");
			return ERROR_BAD_VALUE;
		}

		if ( (audioData == null) || (offsetInBytes < 0 ) || (sizeInBytes < 0)
				|| (offsetInBytes + sizeInBytes < 0)  // detect integer overflow
				|| (offsetInBytes + sizeInBytes > audioData.length)) {
			return ERROR_BAD_VALUE;
		}

		long record = hold();
		if (record == 0)
			return ERROR_INVALID_OPERATION;
		try {
			return native_read_byte(record, audioData, offsetInBytes, sizeInBytes, mChannelCount, mAudioFormat, readMode == READ_BLOCKING);
		} finally {
			native_drop(record);
		}
	}

	public int read(short[] audioData, int offsetInShorts, int sizeInShorts) {
		return read(audioData, offsetInShorts, sizeInShorts, READ_BLOCKING);
	}

	public int read(short[] audioData, int offsetInShorts, int sizeInShorts,
			int readMode) {
		if (mState != STATE_INITIALIZED || mAudioFormat == AudioFormat.ENCODING_PCM_FLOAT) {
			return ERROR_INVALID_OPERATION;
		}

		if ((readMode != READ_BLOCKING) && (readMode != READ_NON_BLOCKING)) {
			Log.e(TAG, "AudioRecord.read() called with invalid blocking mode");
			return ERROR_BAD_VALUE;
		}

		if ( (audioData == null) || (offsetInShorts < 0 ) || (sizeInShorts < 0)
				|| (offsetInShorts + sizeInShorts < 0)  // detect integer overflow
				|| (offsetInShorts + sizeInShorts > audioData.length)) {
			return ERROR_BAD_VALUE;
		}

		long record = hold();
		if (record == 0)
			return ERROR_INVALID_OPERATION;
		try {
			return native_read_short(record, audioData, offsetInShorts, sizeInShorts, mChannelCount, mAudioFormat, readMode == READ_BLOCKING);
		} finally {
			native_drop(record);
		}
	}

	public int read(float[] audioData, int offsetInFloats, int sizeInFloats,
			int readMode) {
		if (mState == STATE_UNINITIALIZED) {
			Log.e(TAG, "AudioRecord.read() called in invalid state STATE_UNINITIALIZED");
			return ERROR_INVALID_OPERATION;
		}

		if (mAudioFormat != AudioFormat.ENCODING_PCM_FLOAT) {
			Log.e(TAG, "AudioRecord.read(float[] ...) requires format ENCODING_PCM_FLOAT");
			return ERROR_INVALID_OPERATION;
		}

		if ((readMode != READ_BLOCKING) && (readMode != READ_NON_BLOCKING)) {
			Log.e(TAG, "AudioRecord.read() called with invalid blocking mode");
			return ERROR_BAD_VALUE;
		}

		if ((audioData == null) || (offsetInFloats < 0) || (sizeInFloats < 0)
				|| (offsetInFloats + sizeInFloats < 0)  // detect integer overflow
				|| (offsetInFloats + sizeInFloats > audioData.length)) {
			return ERROR_BAD_VALUE;
		}

		long record = hold();
		if (record == 0)
			return ERROR_INVALID_OPERATION;
		try {
			return native_read_float(record, audioData, offsetInFloats, sizeInFloats, mChannelCount, readMode == READ_BLOCKING);
		} finally {
			native_drop(record);
		}
	}

	public int read(ByteBuffer audioBuffer, int sizeInBytes) {
		return read(audioBuffer, sizeInBytes, READ_BLOCKING);
	}

	public int read(ByteBuffer audioBuffer, int sizeInBytes, int readMode) {
		if (mState != STATE_INITIALIZED) {
			return ERROR_INVALID_OPERATION;
		}

		if ((readMode != READ_BLOCKING) && (readMode != READ_NON_BLOCKING)) {
			Log.e(TAG, "AudioRecord.read() called with invalid blocking mode");
			return ERROR_BAD_VALUE;
		}

		if ( (audioBuffer == null) || (sizeInBytes < 0) ) {
			return ERROR_BAD_VALUE;
		}

		long record = hold();
		if (record == 0)
			return ERROR_INVALID_OPERATION;
		try {
			return native_read_direct(record, audioBuffer, sizeInBytes, mChannelCount, mAudioFormat, readMode == READ_BLOCKING);
		} finally {
			native_drop(record);
		}
	}

	private static native long native_open(int rate, int channels, int encoding, int frames);
	private static native void native_hold(long record);
	private static native void native_drop(long record);
	private static native void native_release(long record);
	private static native void native_start(long record);
	private static native void native_stop(long record);
	private static native int native_read_byte(long record, byte[] data, int offset, int size, int channels, int encoding, boolean blocking);
	private static native int native_read_short(long record, short[] data, int offset, int size, int channels, int encoding, boolean blocking);
	private static native int native_read_float(long record, float[] data, int offset, int size, int channels, boolean blocking);
	private static native int native_read_direct(long record, ByteBuffer data, int size, int channels, int encoding, boolean blocking);
}

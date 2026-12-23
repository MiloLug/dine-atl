/*
 * Portions Copyright (C) 2008 The Android Open Source Project, from frameworks/base
 * media/java/android/media/AudioRecord.java and core/jni/android_media_AudioRecord.cpp, and
 * frameworks/av media/libaudioclient/AudioRecord.cpp at android-security-10.0.0_r75, Apache
 * License 2.0; see doc/AOSP.md.
 */
package android.media;

import android.Manifest;
import android.annotation.NonNull;
import android.atl.ATLAudioFocus;
import android.atl.ATLLoadedApp;
import android.content.pm.PackageManager;
import android.util.Log;
import java.nio.ByteBuffer;

/* AOSP's AudioRecord over media_service.h, which captures. The constructor checks RECORD_AUDIO,
 * as AudioFlinger's recordingAllowed, so no app reaches the slot's input without it. */
public class AudioRecord {
	private static final String TAG = "android.media.AudioRecord";

	public static final int STATE_UNINITIALIZED = 0;
	public static final int STATE_INITIALIZED = 1;

	public static final int RECORDSTATE_STOPPED = 1;
	public static final int RECORDSTATE_RECORDING = 3;

	public static final int SUCCESS = 0;
	public static final int ERROR = -1;
	public static final int ERROR_BAD_VALUE = -2;
	public static final int ERROR_INVALID_OPERATION = -3;
	public static final int ERROR_DEAD_OBJECT = -6;

	public final static int READ_BLOCKING = 0;
	public final static int READ_NON_BLOCKING = 1;

	// android_media_AudioRecord.cpp's AUDIORECORD_ERROR_SETUP_NATIVEINITFAILED
	private static final int ERROR_SETUP_NATIVEINITFAILED = -20;

	// the native recorder; a read, which may wait, holds it and runs without mLock
	private final Object mLock = new Object();
	private long mNativeRecorder;
	private final ATLLoadedApp mApp = ATLLoadedApp.ofCurrentThread(); // media_service's, the constructing thread's
	// ATLAudioFocus's mark of this record while it records; not the record, which it would keep from finalizing
	private final Object mRecording = new Object();

	private int mSampleRate;
	private int mChannelCount;
	private int mChannelMask;
	private int mChannelIndexMask;
	private int mAudioFormat;
	private int mRecordSource;
	private int mState = STATE_UNINITIALIZED;
	private int mRecordingState = RECORDSTATE_STOPPED;
	private final Object mRecordingStateLock = new Object();
	private int mNativeBufferSizeInBytes = 0;
	private int mBufferFrames;
	private int mSessionId = AudioManager.AUDIO_SESSION_ID_GENERATE;
	private AudioAttributes mAudioAttributes;

	public AudioRecord(int audioSource, int sampleRateInHz, int channelConfig, int audioFormat,
	                   int bufferSizeInBytes) throws IllegalArgumentException {
		this((new AudioAttributes.Builder()).setInternalCapturePreset(audioSource).build(),
		     (new AudioFormat.Builder()).setChannelMask(getChannelMaskFromLegacyConfig(channelConfig, true)).setEncoding(audioFormat).setSampleRate(sampleRateInHz).build(),
		     bufferSizeInBytes, AudioManager.AUDIO_SESSION_ID_GENERATE);
	}

	/** @hide */
	public AudioRecord(AudioAttributes attributes, AudioFormat format, int bufferSizeInBytes,
	                   int sessionId) throws IllegalArgumentException {
		mRecordingState = RECORDSTATE_STOPPED;

		if (attributes == null) {
			throw new IllegalArgumentException("Illegal null AudioAttributes");
		}
		if (format == null) {
			throw new IllegalArgumentException("Illegal null AudioFormat");
		}
		mAudioAttributes = attributes;

		int rate = format.getSampleRate();
		if (rate == AudioFormat.SAMPLE_RATE_UNSPECIFIED) {
			rate = 0;
		}

		int encoding = AudioFormat.ENCODING_DEFAULT;
		if ((format.getPropertySetMask() & AudioFormat.AUDIO_FORMAT_HAS_PROPERTY_ENCODING) != 0) {
			encoding = format.getEncoding();
		}

		audioParamCheck(attributes.getCapturePreset(), rate, encoding);

		if ((format.getPropertySetMask() & AudioFormat.AUDIO_FORMAT_HAS_PROPERTY_CHANNEL_INDEX_MASK) != 0) {
			mChannelIndexMask = format.getChannelIndexMask();
			mChannelCount = format.getChannelCount();
		}
		if ((format.getPropertySetMask() & AudioFormat.AUDIO_FORMAT_HAS_PROPERTY_CHANNEL_MASK) != 0) {
			mChannelMask = getChannelMaskFromLegacyConfig(format.getChannelMask(), false);
			mChannelCount = format.getChannelCount();
		} else if (mChannelIndexMask == 0) {
			mChannelMask = getChannelMaskFromLegacyConfig(AudioFormat.CHANNEL_IN_DEFAULT, false);
			mChannelCount = AudioFormat.channelCountFromInChannelMask(mChannelMask);
		}

		audioBuffSizeCheck(bufferSizeInBytes);

		if (!nativeSetup()) {
			Log.e(TAG, "Error code " + ERROR_SETUP_NATIVEINITFAILED + " when initializing native AudioRecord object.");
			return; // with mState == STATE_UNINITIALIZED
		}
		mSessionId = sessionId != AudioManager.AUDIO_SESSION_ID_GENERATE ? sessionId : AudioManager.newSessionId();
		mState = STATE_INITIALIZED;
	}

	// android_media_AudioRecord_setup's part, with AudioFlinger's permission check: the rate, and
	// the buffer the server makes, at least AudioRecord::getMinFrameCount's
	private boolean nativeSetup() {
		if (mApp == null || mApp.checkPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
			Log.e(TAG, "Request requires " + Manifest.permission.RECORD_AUDIO);
			return false;
		}
		if (mSampleRate == 0)
			mSampleRate = AudioManager.nativeOutputRate();
		int frames = Math.max(mNativeBufferSizeInBytes / frameBytes(), minFrameCount(mSampleRate));
		long recorder = native_open(mSampleRate, mChannelCount, mAudioFormat, frames);
		if (recorder == 0)
			return false;
		mNativeRecorder = recorder;
		mBufferFrames = frames;
		return true;
	}

	private int frameBytes() {
		return mChannelCount * AudioFormat.getBytesPerSample(mAudioFormat);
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
			if ((source < MediaRecorder.AudioSource.DEFAULT) || (source > MediaRecorder.getAudioSourceMax())) {
				throw new IllegalArgumentException("Invalid audio source " + source);
			}
			mAttributes = new AudioAttributes.Builder().setInternalCapturePreset(source).build();
			return this;
		}

		/** @hide */
		public Builder setAudioAttributes(@NonNull AudioAttributes attributes) throws IllegalArgumentException {
			if (attributes == null) {
				throw new IllegalArgumentException("Illegal null AudioAttributes argument");
			}
			if (attributes.getCapturePreset() == MediaRecorder.AudioSource.AUDIO_SOURCE_INVALID) {
				throw new IllegalArgumentException("No valid capture preset in AudioAttributes argument");
			}
			mAttributes = attributes;
			return this;
		}

		public Builder setAudioFormat(@NonNull AudioFormat format) throws IllegalArgumentException {
			if (format == null) {
				throw new IllegalArgumentException("Illegal null AudioFormat argument");
			}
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

		/** @hide */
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
				if (mFormat.getChannelMask() == AudioFormat.CHANNEL_INVALID && mFormat.getChannelIndexMask() == AudioFormat.CHANNEL_INVALID) {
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
				// one frame: the native side makes the least it can
				if (mBufferSizeInBytes == 0) {
					mBufferSizeInBytes = mFormat.getChannelCount() * mFormat.getBytesPerSample(mFormat.getEncoding());
				}
				final AudioRecord record = new AudioRecord(mAttributes, mFormat, mBufferSizeInBytes, mSessionId);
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
	private static int getChannelMaskFromLegacyConfig(int inChannelConfig, boolean allowLegacyConfig) {
		int mask;
		switch (inChannelConfig) {
			case AudioFormat.CHANNEL_IN_DEFAULT: // AudioFormat.CHANNEL_CONFIGURATION_DEFAULT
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

		if (!allowLegacyConfig && ((inChannelConfig == AudioFormat.CHANNEL_CONFIGURATION_MONO) || (inChannelConfig == AudioFormat.CHANNEL_CONFIGURATION_STEREO))) {
			// only happens with the constructor that uses AudioAttributes and AudioFormat
			throw new IllegalArgumentException("Unsupported deprecated configuration.");
		}

		return mask;
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	private void audioParamCheck(int audioSource, int sampleRateInHz, int audioFormat) throws IllegalArgumentException {
		if ((audioSource < MediaRecorder.AudioSource.DEFAULT) ||
		    ((audioSource > MediaRecorder.getAudioSourceMax()) &&
		     (audioSource != MediaRecorder.AudioSource.RADIO_TUNER) &&
		     (audioSource != MediaRecorder.AudioSource.ECHO_REFERENCE) &&
		     (audioSource != MediaRecorder.AudioSource.HOTWORD))) {
			throw new IllegalArgumentException("Invalid audio source " + audioSource);
		}
		mRecordSource = audioSource;

		if ((sampleRateInHz < AudioFormat.SAMPLE_RATE_HZ_MIN || sampleRateInHz > AudioFormat.SAMPLE_RATE_HZ_MAX) &&
		    sampleRateInHz != AudioFormat.SAMPLE_RATE_UNSPECIFIED) {
			throw new IllegalArgumentException(sampleRateInHz + "Hz is not a supported sample rate.");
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
				throw new IllegalArgumentException("Unsupported sample encoding " + audioFormat + ". Should be ENCODING_PCM_8BIT, ENCODING_PCM_16BIT, or ENCODING_PCM_FLOAT.");
		}
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	private void audioBuffSizeCheck(int audioBufferSize) throws IllegalArgumentException {
		int frameSizeInBytes = frameBytes();
		if ((audioBufferSize % frameSizeInBytes != 0) || (audioBufferSize < 1)) {
			throw new IllegalArgumentException("Invalid audio buffer size " + audioBufferSize + " (frame size " + frameSizeInBytes + ")");
		}
		mNativeBufferSizeInBytes = audioBufferSize;
	}

	public void release() {
		long recorder;
		// a start comes wholly before, and is stopped, or finds no recorder
		synchronized (mRecordingStateLock) {
			try {
				stop();
			} catch (IllegalStateException ise) {
				// don't raise an exception, we're releasing the resources.
			}
			synchronized (mLock) {
				recorder = mNativeRecorder;
				mNativeRecorder = 0;
				mState = STATE_UNINITIALIZED;
			}
		}
		if (recorder != 0)
			native_release(recorder);
	}

	@Override
	protected void finalize() throws Throwable {
		try {
			release();
		} finally {
			super.finalize();
		}
	}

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

	public @NonNull AudioFormat getFormat() {
		AudioFormat.Builder builder = new AudioFormat.Builder()
		                                  .setSampleRate(mSampleRate)
		                                  .setEncoding(mAudioFormat);
		if (mChannelMask != AudioFormat.CHANNEL_INVALID) {
			builder.setChannelMask(mChannelMask);
		}
		if (mChannelIndexMask != AudioFormat.CHANNEL_INVALID /* 0 */) {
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

	public int getRecordingState() {
		synchronized (mRecordingStateLock) {
			return mRecordingState;
		}
	}

	public int getBufferSizeInFrames() {
		synchronized (mLock) {
			if (mNativeRecorder == 0)
				throw new IllegalStateException("Unable to retrieve AudioRecord pointer for frameCount()");
			return mBufferFrames;
		}
	}

	public int getAudioSessionId() {
		return mSessionId;
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	static public int getMinBufferSize(int sampleRateInHz, int channelConfig, int audioFormat) {
		int channelCount = 0;
		switch (channelConfig) {
			case AudioFormat.CHANNEL_IN_DEFAULT: // AudioFormat.CHANNEL_CONFIGURATION_DEFAULT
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
		// AudioSystem::getInputBufferSize's refusals: no input at that rate or in that format
		if (sampleRateInHz < AudioFormat.SAMPLE_RATE_HZ_MIN || sampleRateInHz > AudioFormat.SAMPLE_RATE_HZ_MAX)
			return ERROR_BAD_VALUE;
		switch (audioFormat) {
			case AudioFormat.ENCODING_PCM_8BIT:
			case AudioFormat.ENCODING_PCM_16BIT:
			case AudioFormat.ENCODING_PCM_FLOAT:
				break;
			default:
				return ERROR_BAD_VALUE;
		}
		return minFrameCount(sampleRateInHz) * channelCount * AudioFormat.getBytesPerSample(audioFormat);
	}

	// AudioRecord::getMinFrameCount: twice the device's buffer, which the slot gives for its output
	private static int minFrameCount(int sampleRate) {
		long rate = AudioManager.nativeOutputRate();
		long frames = AudioManager.nativeOutputFramesPerBuffer();
		return (int)(2 * ((frames * sampleRate + rate - 1) / rate));
	}

	public void startRecording() throws IllegalStateException {
		if (mState != STATE_INITIALIZED) {
			throw new IllegalStateException("startRecording() called on an uninitialized AudioRecord.");
		}
		synchronized (mRecordingStateLock) {
			if (mNativeRecorder == 0)
				throw new IllegalStateException("startRecording() called on a released AudioRecord.");
			// AudioPolicyService::startInput's recordingAllowed: the start fails, the record stays stopped
			if (mApp == null || mApp.checkPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
				Log.e(TAG, "startRecording() requires " + Manifest.permission.RECORD_AUDIO);
				return;
			}
			// the session records before the input starts: iOS's capture needs its category
			ATLAudioFocus.recording(mApp, mRecording, true);
			native_start(mNativeRecorder);
			mRecordingState = RECORDSTATE_RECORDING;
		}
	}

	public void stop() throws IllegalStateException {
		if (mState != STATE_INITIALIZED) {
			throw new IllegalStateException("stop() called on an uninitialized AudioRecord.");
		}
		synchronized (mRecordingStateLock) {
			synchronized (mLock) {
				if (mNativeRecorder != 0)
					native_stop(mNativeRecorder);
			}
			ATLAudioFocus.recording(mApp, mRecording, false);
			mRecordingState = RECORDSTATE_STOPPED;
		}
	}

	public int read(@NonNull byte[] audioData, int offsetInBytes, int sizeInBytes) {
		return read(audioData, offsetInBytes, sizeInBytes, READ_BLOCKING);
	}

	public int read(@NonNull byte[] audioData, int offsetInBytes, int sizeInBytes, int readMode) {
		if (mState != STATE_INITIALIZED || mAudioFormat == AudioFormat.ENCODING_PCM_FLOAT) {
			return ERROR_INVALID_OPERATION;
		}
		if ((readMode != READ_BLOCKING) && (readMode != READ_NON_BLOCKING)) {
			Log.e(TAG, "AudioRecord.read() called with invalid blocking mode");
			return ERROR_BAD_VALUE;
		}
		if ((audioData == null) || (offsetInBytes < 0) || (sizeInBytes < 0) || (offsetInBytes + sizeInBytes < 0) // detect integer overflow
		    || (offsetInBytes + sizeInBytes > audioData.length)) {
			return ERROR_BAD_VALUE;
		}
		long recorder = hold();
		if (recorder == 0)
			return ERROR_INVALID_OPERATION;
		try {
			return native_read_byte(recorder, audioData, offsetInBytes, sizeInBytes, mChannelCount, mAudioFormat, readMode == READ_BLOCKING);
		} finally {
			native_drop(recorder);
		}
	}

	public int read(@NonNull short[] audioData, int offsetInShorts, int sizeInShorts) {
		return read(audioData, offsetInShorts, sizeInShorts, READ_BLOCKING);
	}

	public int read(@NonNull short[] audioData, int offsetInShorts, int sizeInShorts, int readMode) {
		if (mState != STATE_INITIALIZED || mAudioFormat == AudioFormat.ENCODING_PCM_FLOAT) {
			return ERROR_INVALID_OPERATION;
		}
		if ((readMode != READ_BLOCKING) && (readMode != READ_NON_BLOCKING)) {
			Log.e(TAG, "AudioRecord.read() called with invalid blocking mode");
			return ERROR_BAD_VALUE;
		}
		if ((audioData == null) || (offsetInShorts < 0) || (sizeInShorts < 0) || (offsetInShorts + sizeInShorts < 0) // detect integer overflow
		    || (offsetInShorts + sizeInShorts > audioData.length)) {
			return ERROR_BAD_VALUE;
		}
		long recorder = hold();
		if (recorder == 0)
			return ERROR_INVALID_OPERATION;
		try {
			return native_read_short(recorder, audioData, offsetInShorts, sizeInShorts, mChannelCount, mAudioFormat, readMode == READ_BLOCKING);
		} finally {
			native_drop(recorder);
		}
	}

	public int read(@NonNull float[] audioData, int offsetInFloats, int sizeInFloats, int readMode) {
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
		if ((audioData == null) || (offsetInFloats < 0) || (sizeInFloats < 0) || (offsetInFloats + sizeInFloats < 0) // detect integer overflow
		    || (offsetInFloats + sizeInFloats > audioData.length)) {
			return ERROR_BAD_VALUE;
		}
		long recorder = hold();
		if (recorder == 0)
			return ERROR_INVALID_OPERATION;
		try {
			return native_read_float(recorder, audioData, offsetInFloats, sizeInFloats, mChannelCount, readMode == READ_BLOCKING);
		} finally {
			native_drop(recorder);
		}
	}

	public int read(@NonNull ByteBuffer audioBuffer, int sizeInBytes) {
		return read(audioBuffer, sizeInBytes, READ_BLOCKING);
	}

	public int read(@NonNull ByteBuffer audioBuffer, int sizeInBytes, int readMode) {
		if (mState != STATE_INITIALIZED) {
			return ERROR_INVALID_OPERATION;
		}
		if ((readMode != READ_BLOCKING) && (readMode != READ_NON_BLOCKING)) {
			Log.e(TAG, "AudioRecord.read() called with invalid blocking mode");
			return ERROR_BAD_VALUE;
		}
		if ((audioBuffer == null) || (sizeInBytes < 0)) {
			return ERROR_BAD_VALUE;
		}
		long recorder = hold();
		if (recorder == 0)
			return ERROR_INVALID_OPERATION;
		try {
			return native_read_direct(recorder, audioBuffer, sizeInBytes, mChannelCount, mAudioFormat, readMode == READ_BLOCKING);
		} finally {
			native_drop(recorder);
		}
	}

	// the native recorder held for a call that runs without mLock, or 0 once released
	private long hold() {
		synchronized (mLock) {
			if (mNativeRecorder != 0)
				native_hold(mNativeRecorder);
			return mNativeRecorder;
		}
	}

	private static native long native_open(int rate, int channels, int encoding, int frames);
	private static native void native_hold(long recorder);
	private static native void native_drop(long recorder);
	private static native void native_release(long recorder);
	private static native void native_start(long recorder);
	private static native void native_stop(long recorder);
	private static native int native_read_byte(long recorder, byte[] data, int offsetInBytes, int sizeInBytes, int channels, int encoding, boolean blocking);
	private static native int native_read_short(long recorder, short[] data, int offsetInShorts, int sizeInShorts, int channels, int encoding, boolean blocking);
	private static native int native_read_float(long recorder, float[] data, int offsetInFloats, int sizeInFloats, int channels, boolean blocking);
	private static native int native_read_direct(long recorder, ByteBuffer data, int sizeInBytes, int channels, int encoding, boolean blocking);
}

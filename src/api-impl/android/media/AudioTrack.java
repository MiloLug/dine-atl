/*
 * Portions Copyright (C) 2008 The Android Open Source Project, from frameworks/base
 * media/java/android/media/AudioTrack.java and frameworks/av media/libaudioclient/AudioTrack.cpp
 * and AudioSystem.cpp at android-security-10.0.0_r75, Apache License 2.0; see doc/AOSP.md.
 */
package android.media;

import android.annotation.NonNull;
import android.atl.ATLLoadedApp;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.NioUtils;
import java.util.ArrayList;

/* AOSP's AudioTrack over media_service.h, which plays and counts the frames: AudioTrack.cpp's
 * states, head position, markers and periodic notifications are kept here. */
public class AudioTrack {
	/* Copyright (C) 2008 The Android Open Source Project */
	private static final float GAIN_MIN = 0.0f;
	private static final float GAIN_MAX = 1.0f;

	public static final int PLAYSTATE_STOPPED = 1;
	public static final int PLAYSTATE_PAUSED = 2;
	public static final int PLAYSTATE_PLAYING = 3;

	public static final int MODE_STATIC = 0;
	public static final int MODE_STREAM = 1;

	public static final int STATE_UNINITIALIZED = 0;
	public static final int STATE_INITIALIZED = 1;
	public static final int STATE_NO_STATIC_DATA = 2;

	public static final int SUCCESS = 0;
	public static final int ERROR = -1;
	public static final int ERROR_BAD_VALUE = -2;
	public static final int ERROR_INVALID_OPERATION = -3;
	public static final int ERROR_DEAD_OBJECT = -6;
	public static final int ERROR_WOULD_BLOCK = -7;

	public final static int WRITE_BLOCKING = 0;
	public final static int WRITE_NON_BLOCKING = 1;

	public static final int PERFORMANCE_MODE_NONE = 0;
	public static final int PERFORMANCE_MODE_LOW_LATENCY = 1;
	public static final int PERFORMANCE_MODE_POWER_SAVING = 2;

	private final static String TAG = "android.media.AudioTrack";

	// AudioSystem.OUT_CHANNEL_COUNT_MAX, FCC_8
	private static final int OUT_CHANNEL_COUNT_MAX = 8;
	private static final int SUPPORTED_OUT_CHANNELS = AudioFormat.CHANNEL_OUT_FRONT_LEFT | AudioFormat.CHANNEL_OUT_FRONT_RIGHT | AudioFormat.CHANNEL_OUT_FRONT_CENTER | AudioFormat.CHANNEL_OUT_LOW_FREQUENCY | AudioFormat.CHANNEL_OUT_BACK_LEFT | AudioFormat.CHANNEL_OUT_BACK_RIGHT | AudioFormat.CHANNEL_OUT_BACK_CENTER | AudioFormat.CHANNEL_OUT_SIDE_LEFT | AudioFormat.CHANNEL_OUT_SIDE_RIGHT;

	// AudioTrack.cpp's states, beside the Java play state: a flush leaves PLAYSTATE_PAUSED, yet
	// the head reads 0
	private static final int NATIVE_STOPPED = 0;
	private static final int NATIVE_ACTIVE = 1;
	private static final int NATIVE_PAUSED = 2;
	private static final int NATIVE_FLUSHED = 3;

	// the bounds of the delay between two looks for a marker or a period
	private static final int POLL_MIN_MS = 2;
	private static final int POLL_MAX_MS = 20;

	// under the class: the VM's tracks playing (AOSP's started players), of apps that didn't end;
	// weak, so one its app dropped is collected and its finalizer ends the native track
	private static final ArrayList<WeakReference<AudioTrack>> playing = new ArrayList<>();
	private static final ArrayList<ATLLoadedApp> ended_apps = new ArrayList<>();

	// the native track, the states, the position's and the events' fields; a call that may wait
	// (a write) holds the native track and runs without it
	private final Object mLock = new Object();
	private long mNativeTrack;
	private int mNativeState = NATIVE_STOPPED;
	private final ATLLoadedApp mApp = ATLLoadedApp.ofCurrentThread(); // media_service's, the constructing thread's
	private long mPositionBase;
	private final long[] mStamp = new long[2]; // native_timestamp's frame and time
	private boolean mPreviousTimestampValid;
	private int mPreviousTimestampPosition;
	private long mPreviousTimestampTime;
	private int mMarkerPosition;
	private boolean mMarkerReached;
	private int mUpdatePeriod;
	private int mNewPosition;
	private NativePositionEventHandlerDelegate mEventHandlerDelegate;
	private final WeakReference<AudioTrack> mSelf = new WeakReference<>(this);
	private final Runnable mPoll = new Poll(mSelf);

	private int mState = STATE_UNINITIALIZED;
	private int mPlayState = PLAYSTATE_STOPPED;
	private int mNativeBufferSizeInBytes = 0;
	private int mNativeBufferSizeInFrames = 0;
	private int mBufferFrames;
	private final Looper mInitializationLooper;
	private int mSampleRate;
	private int mChannelCount = 1;
	private int mChannelMask = AudioFormat.CHANNEL_OUT_MONO;
	private int mStreamType = AudioManager.STREAM_MUSIC;
	private int mDataLoadMode = MODE_STREAM;
	private int mChannelConfiguration = AudioFormat.CHANNEL_OUT_MONO;
	private int mChannelIndexMask = 0;
	private int mAudioFormat;
	private AudioAttributes mAttributes;
	private AudioAttributes mConfiguredAudioAttributes;
	private int mSessionId = AudioManager.AUDIO_SESSION_ID_GENERATE;

	public AudioTrack(int streamType, int sampleRateInHz, int channelConfig, int audioFormat,
	                  int bufferSizeInBytes, int mode) throws IllegalArgumentException {
		this(streamType, sampleRateInHz, channelConfig, audioFormat, bufferSizeInBytes, mode,
		     AudioManager.AUDIO_SESSION_ID_GENERATE);
	}

	public AudioTrack(int streamType, int sampleRateInHz, int channelConfig, int audioFormat,
	                  int bufferSizeInBytes, int mode, int sessionId) throws IllegalArgumentException {
		this((new AudioAttributes.Builder()).setLegacyStreamType(streamType).build(),
		     (new AudioFormat.Builder()).setChannelMask(channelConfig).setEncoding(audioFormat).setSampleRate(sampleRateInHz).build(),
		     bufferSizeInBytes, mode, sessionId);
	}

	public AudioTrack(AudioAttributes attributes, AudioFormat format, int bufferSizeInBytes,
	                  int mode, int sessionId) throws IllegalArgumentException {
		if (attributes == null) {
			throw new IllegalArgumentException("Illegal null AudioAttributes");
		}
		mAttributes = attributes;
		mConfiguredAudioAttributes = attributes;

		if (format == null) {
			throw new IllegalArgumentException("Illegal null AudioFormat");
		}

		if (shouldEnablePowerSaving(mAttributes, format, bufferSizeInBytes, mode)) {
			mAttributes = new AudioAttributes.Builder(mAttributes)
			                  .replaceFlags((mAttributes.getAllFlags() | AudioAttributes.FLAG_DEEP_BUFFER) & ~AudioAttributes.FLAG_LOW_LATENCY)
			                  .build();
		}

		Looper looper;
		if ((looper = Looper.myLooper()) == null) {
			looper = Looper.getMainLooper();
		}

		int rate = format.getSampleRate();
		if (rate == AudioFormat.SAMPLE_RATE_UNSPECIFIED) {
			rate = 0;
		}

		int channelIndexMask = 0;
		if ((format.getPropertySetMask() & AudioFormat.AUDIO_FORMAT_HAS_PROPERTY_CHANNEL_INDEX_MASK) != 0) {
			channelIndexMask = format.getChannelIndexMask();
		}
		int channelMask = 0;
		if ((format.getPropertySetMask() & AudioFormat.AUDIO_FORMAT_HAS_PROPERTY_CHANNEL_MASK) != 0) {
			channelMask = format.getChannelMask();
		} else if (channelIndexMask == 0) { // if no masks at all, use stereo
			channelMask = AudioFormat.CHANNEL_OUT_FRONT_LEFT | AudioFormat.CHANNEL_OUT_FRONT_RIGHT;
		}
		int encoding = AudioFormat.ENCODING_DEFAULT;
		if ((format.getPropertySetMask() & AudioFormat.AUDIO_FORMAT_HAS_PROPERTY_ENCODING) != 0) {
			encoding = format.getEncoding();
		}
		audioParamCheck(rate, channelMask, channelIndexMask, encoding, mode);

		audioBuffSizeCheck(bufferSizeInBytes);

		mInitializationLooper = looper;

		if (sessionId < 0) {
			throw new IllegalArgumentException("Invalid audio session ID: " + sessionId);
		}

		if (!nativeSetup(sessionId)) {
			Log.e(TAG, "Error code " + ERROR + " when initializing AudioTrack.");
			return; // with mState == STATE_UNINITIALIZED
		}

		if (mDataLoadMode == MODE_STATIC) {
			mState = STATE_NO_STATIC_DATA;
		} else {
			mState = STATE_INITIALIZED;
		}
	}

	// android_media_AudioTrack_setup's part: the rate, the session, the stream type and the
	// buffer the server makes, at least AudioSystem's minimum for a stream track
	private boolean nativeSetup(int sessionId) {
		if (!AudioFormat.isEncodingLinearPcm(mAudioFormat))
			return false;
		if (mSampleRate == 0)
			mSampleRate = AudioManager.nativeOutputRate();
		int frames = mNativeBufferSizeInFrames;
		if (mDataLoadMode == MODE_STREAM)
			frames = Math.max(frames, minFrameCount(mSampleRate));
		long track = native_open(mSampleRate, mChannelCount, mAudioFormat, frames, mDataLoadMode == MODE_STATIC);
		if (track == 0)
			return false;
		mNativeTrack = track;
		mBufferFrames = frames;
		mSessionId = sessionId != AudioManager.AUDIO_SESSION_ID_GENERATE ? sessionId : AudioManager.newSessionId();
		mStreamType = AudioAttributes.toLegacyStreamType(mAttributes);
		return true;
	}

	public static class Builder {
		private AudioAttributes mAttributes;
		private AudioFormat mFormat;
		private int mBufferSizeInBytes;
		private int mSessionId = AudioManager.AUDIO_SESSION_ID_GENERATE;
		private int mMode = MODE_STREAM;
		private int mPerformanceMode = PERFORMANCE_MODE_NONE;
		private boolean mOffload = false;

		public Builder() {
		}

		public @NonNull Builder setAudioAttributes(@NonNull AudioAttributes attributes) throws IllegalArgumentException {
			if (attributes == null) {
				throw new IllegalArgumentException("Illegal null AudioAttributes argument");
			}
			mAttributes = attributes;
			return this;
		}

		public @NonNull Builder setAudioFormat(@NonNull AudioFormat format) throws IllegalArgumentException {
			if (format == null) {
				throw new IllegalArgumentException("Illegal null AudioFormat argument");
			}
			mFormat = format;
			return this;
		}

		public @NonNull Builder setBufferSizeInBytes(int bufferSizeInBytes) throws IllegalArgumentException {
			if (bufferSizeInBytes <= 0) {
				throw new IllegalArgumentException("Invalid buffer size " + bufferSizeInBytes);
			}
			mBufferSizeInBytes = bufferSizeInBytes;
			return this;
		}

		public @NonNull Builder setTransferMode(int mode) throws IllegalArgumentException {
			switch (mode) {
				case MODE_STREAM:
				case MODE_STATIC:
					mMode = mode;
					break;
				default:
					throw new IllegalArgumentException("Invalid transfer mode " + mode);
			}
			return this;
		}

		public @NonNull Builder setSessionId(int sessionId) throws IllegalArgumentException {
			if ((sessionId != AudioManager.AUDIO_SESSION_ID_GENERATE) && (sessionId < 1)) {
				throw new IllegalArgumentException("Invalid audio session ID " + sessionId);
			}
			mSessionId = sessionId;
			return this;
		}

		public @NonNull Builder setPerformanceMode(int performanceMode) {
			switch (performanceMode) {
				case PERFORMANCE_MODE_NONE:
				case PERFORMANCE_MODE_LOW_LATENCY:
				case PERFORMANCE_MODE_POWER_SAVING:
					mPerformanceMode = performanceMode;
					break;
				default:
					throw new IllegalArgumentException("Invalid performance mode " + performanceMode);
			}
			return this;
		}

		public @NonNull Builder setOffloadedPlayback(boolean offload) {
			mOffload = offload;
			return this;
		}

		public @NonNull AudioTrack build() throws UnsupportedOperationException {
			if (mAttributes == null) {
				mAttributes = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();
			}
			switch (mPerformanceMode) {
				case PERFORMANCE_MODE_LOW_LATENCY:
					mAttributes = new AudioAttributes.Builder(mAttributes)
					                  .replaceFlags((mAttributes.getAllFlags() | AudioAttributes.FLAG_LOW_LATENCY) & ~AudioAttributes.FLAG_DEEP_BUFFER)
					                  .build();
					break;
				case PERFORMANCE_MODE_NONE:
					if (!shouldEnablePowerSaving(mAttributes, mFormat, mBufferSizeInBytes, mMode)) {
						break; // do not enable deep buffer mode.
					}
					// permitted to fall through to enable deep buffer
				case PERFORMANCE_MODE_POWER_SAVING:
					mAttributes = new AudioAttributes.Builder(mAttributes)
					                  .replaceFlags((mAttributes.getAllFlags() | AudioAttributes.FLAG_DEEP_BUFFER) & ~AudioAttributes.FLAG_LOW_LATENCY)
					                  .build();
					break;
			}

			if (mFormat == null) {
				mFormat = new AudioFormat.Builder()
				              .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
				              .setEncoding(AudioFormat.ENCODING_DEFAULT)
				              .build();
			}

			// no offloaded output: AudioSystem.isOffloadSupported answers false
			if (mOffload) {
				if (mPerformanceMode == PERFORMANCE_MODE_LOW_LATENCY) {
					throw new UnsupportedOperationException("Offload and low latency modes are incompatible");
				}
				throw new UnsupportedOperationException("Cannot create AudioTrack, offload format / attributes not supported");
			}

			try {
				// a single frame: the native side raises it to the minimum
				if (mMode == MODE_STREAM && mBufferSizeInBytes == 0) {
					mBufferSizeInBytes = mFormat.getChannelCount() * AudioFormat.getBytesPerSample(mFormat.getEncoding());
				}
				final AudioTrack track = new AudioTrack(mAttributes, mFormat, mBufferSizeInBytes, mMode, mSessionId);
				if (track.getState() == STATE_UNINITIALIZED) {
					throw new UnsupportedOperationException("Cannot create AudioTrack");
				}
				return track;
			} catch (IllegalArgumentException e) {
				throw new UnsupportedOperationException(e.getMessage());
			}
		}
	}

	public boolean isOffloadedPlayback() {
		return false;
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	private static boolean shouldEnablePowerSaving(AudioAttributes attributes, AudioFormat format, int bufferSizeInBytes, int mode) {
		if (attributes != null && (attributes.getAllFlags() != 0 || attributes.getUsage() != AudioAttributes.USAGE_MEDIA || (attributes.getContentType() != AudioAttributes.CONTENT_TYPE_UNKNOWN && attributes.getContentType() != AudioAttributes.CONTENT_TYPE_MUSIC && attributes.getContentType() != AudioAttributes.CONTENT_TYPE_MOVIE))) {
			return false;
		}
		if (format == null || format.getSampleRate() == AudioFormat.SAMPLE_RATE_UNSPECIFIED || !AudioFormat.isEncodingLinearPcm(format.getEncoding()) || !AudioFormat.isValidEncoding(format.getEncoding()) || format.getChannelCount() < 1) {
			return false;
		}
		if (mode != MODE_STREAM) {
			return false;
		}
		// for app compatibility, deep buffer only for large buffer sizes
		if (bufferSizeInBytes != 0) {
			final long BUFFER_TARGET_MODE_STREAM_MS = 100;
			final int MILLIS_PER_SECOND = 1000;
			final long bufferTargetSize = BUFFER_TARGET_MODE_STREAM_MS * format.getChannelCount() * format.getBytesPerSample(format.getEncoding()) * format.getSampleRate() / MILLIS_PER_SECOND;
			if (bufferSizeInBytes < bufferTargetSize) {
				return false;
			}
		}
		return true;
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	private void audioParamCheck(int sampleRateInHz, int channelConfig, int channelIndexMask, int audioFormat, int mode) {
		if ((sampleRateInHz < AudioFormat.SAMPLE_RATE_HZ_MIN || sampleRateInHz > AudioFormat.SAMPLE_RATE_HZ_MAX) && sampleRateInHz != AudioFormat.SAMPLE_RATE_UNSPECIFIED) {
			throw new IllegalArgumentException(sampleRateInHz + "Hz is not a supported sample rate.");
		}
		mSampleRate = sampleRateInHz;

		if (audioFormat == AudioFormat.ENCODING_IEC61937 && channelConfig != AudioFormat.CHANNEL_OUT_STEREO) {
			throw new IllegalArgumentException("ENCODING_IEC61937 must be configured as CHANNEL_OUT_STEREO");
		}

		mChannelConfiguration = channelConfig;

		switch (channelConfig) {
			case AudioFormat.CHANNEL_OUT_DEFAULT: // AudioFormat.CHANNEL_CONFIGURATION_DEFAULT
			case AudioFormat.CHANNEL_OUT_MONO:
			case AudioFormat.CHANNEL_CONFIGURATION_MONO:
				mChannelCount = 1;
				mChannelMask = AudioFormat.CHANNEL_OUT_MONO;
				break;
			case AudioFormat.CHANNEL_OUT_STEREO:
			case AudioFormat.CHANNEL_CONFIGURATION_STEREO:
				mChannelCount = 2;
				mChannelMask = AudioFormat.CHANNEL_OUT_STEREO;
				break;
			default:
				if (channelConfig == AudioFormat.CHANNEL_INVALID && channelIndexMask != 0) {
					mChannelCount = 0;
					break; // channel index configuration only
				}
				if (!isMultichannelConfigSupported(channelConfig)) {
					throw new IllegalArgumentException("Unsupported channel configuration.");
				}
				mChannelMask = channelConfig;
				mChannelCount = AudioFormat.channelCountFromOutChannelMask(channelConfig);
		}
		mChannelIndexMask = channelIndexMask;
		if (mChannelIndexMask != 0) {
			final int indexMask = (1 << OUT_CHANNEL_COUNT_MAX) - 1;
			if ((channelIndexMask & ~indexMask) != 0) {
				throw new IllegalArgumentException("Unsupported channel index configuration " + channelIndexMask);
			}
			int channelIndexCount = Integer.bitCount(channelIndexMask);
			if (mChannelCount == 0) {
				mChannelCount = channelIndexCount;
			} else if (mChannelCount != channelIndexCount) {
				throw new IllegalArgumentException("Channel count must match");
			}
		}

		if (audioFormat == AudioFormat.ENCODING_DEFAULT) {
			audioFormat = AudioFormat.ENCODING_PCM_16BIT;
		}

		if (!AudioFormat.isPublicEncoding(audioFormat)) {
			throw new IllegalArgumentException("Unsupported audio encoding.");
		}
		mAudioFormat = audioFormat;

		if (((mode != MODE_STREAM) && (mode != MODE_STATIC)) || ((mode != MODE_STREAM) && !AudioFormat.isEncodingLinearPcm(mAudioFormat))) {
			throw new IllegalArgumentException("Invalid mode.");
		}
		mDataLoadMode = mode;
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	private static boolean isMultichannelConfigSupported(int channelConfig) {
		if ((channelConfig & SUPPORTED_OUT_CHANNELS) != channelConfig) {
			Log.e(TAG, "Channel configuration features unsupported channels");
			return false;
		}
		final int channelCount = AudioFormat.channelCountFromOutChannelMask(channelConfig);
		if (channelCount > OUT_CHANNEL_COUNT_MAX) {
			Log.e(TAG, "Channel configuration contains too many channels " + channelCount + ">" + OUT_CHANNEL_COUNT_MAX);
			return false;
		}
		final int frontPair = AudioFormat.CHANNEL_OUT_FRONT_LEFT | AudioFormat.CHANNEL_OUT_FRONT_RIGHT;
		if ((channelConfig & frontPair) != frontPair) {
			Log.e(TAG, "Front channels must be present in multichannel configurations");
			return false;
		}
		final int backPair = AudioFormat.CHANNEL_OUT_BACK_LEFT | AudioFormat.CHANNEL_OUT_BACK_RIGHT;
		if ((channelConfig & backPair) != 0) {
			if ((channelConfig & backPair) != backPair) {
				Log.e(TAG, "Rear channels can't be used independently");
				return false;
			}
		}
		final int sidePair = AudioFormat.CHANNEL_OUT_SIDE_LEFT | AudioFormat.CHANNEL_OUT_SIDE_RIGHT;
		if ((channelConfig & sidePair) != 0 && (channelConfig & sidePair) != sidePair) {
			Log.e(TAG, "Side channels can't be used independently");
			return false;
		}
		return true;
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	private void audioBuffSizeCheck(int audioBufferSize) {
		int frameSizeInBytes;
		if (AudioFormat.isEncodingLinearFrames(mAudioFormat)) {
			frameSizeInBytes = mChannelCount * AudioFormat.getBytesPerSample(mAudioFormat);
		} else {
			frameSizeInBytes = 1;
		}
		if ((audioBufferSize % frameSizeInBytes != 0) || (audioBufferSize < 1)) {
			throw new IllegalArgumentException("Invalid audio buffer size.");
		}
		mNativeBufferSizeInBytes = audioBufferSize;
		mNativeBufferSizeInFrames = audioBufferSize / frameSizeInBytes;
	}

	public void release() {
		long track;
		synchronized (mLock) {
			if (mState != STATE_UNINITIALIZED)
				stop_l();
			track = mNativeTrack;
			mNativeTrack = 0;
			mState = STATE_UNINITIALIZED;
			mPlayState = PLAYSTATE_STOPPED;
		}
		if (track != 0)
			native_release(track);
	}

	@Override
	protected void finalize() throws Throwable {
		try {
			release();
		} finally {
			super.finalize();
		}
	}

	static public float getMinVolume() {
		return GAIN_MIN;
	}

	static public float getMaxVolume() {
		return GAIN_MAX;
	}

	public int getSampleRate() {
		return mSampleRate;
	}

	public int getPlaybackRate() {
		return mSampleRate;
	}

	public @NonNull AudioAttributes getAudioAttributes() {
		if (mState == STATE_UNINITIALIZED || mConfiguredAudioAttributes == null) {
			throw new IllegalStateException("track not initialized");
		}
		return mConfiguredAudioAttributes;
	}

	public int getAudioFormat() {
		return mAudioFormat;
	}

	public int getStreamType() {
		return mStreamType;
	}

	public int getChannelConfiguration() {
		return mChannelConfiguration;
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	public @NonNull AudioFormat getFormat() {
		AudioFormat.Builder builder = new AudioFormat.Builder()
		                                  .setSampleRate(mSampleRate)
		                                  .setEncoding(mAudioFormat);
		if (mChannelConfiguration != AudioFormat.CHANNEL_INVALID) {
			builder.setChannelMask(mChannelConfiguration);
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

	public int getPlayState() {
		synchronized (mLock) {
			return mPlayState;
		}
	}

	// a stream track's room grows once the device takes more at once
	private int bufferFrames() {
		synchronized (mLock) {
			if (mDataLoadMode == MODE_STREAM && mNativeTrack != 0) {
				int frames = native_frames(mNativeTrack);
				if (frames > 0)
					mBufferFrames = frames;
			}
			return mBufferFrames;
		}
	}

	public int getBufferSizeInFrames() {
		return bufferFrames();
	}

	// the service's room can't shrink: the size stays the capacity
	public int setBufferSizeInFrames(int bufferSizeInFrames) {
		if (mDataLoadMode == MODE_STATIC || mState == STATE_UNINITIALIZED) {
			return ERROR_INVALID_OPERATION;
		}
		if (bufferSizeInFrames < 0) {
			return ERROR_BAD_VALUE;
		}
		return bufferFrames();
	}

	public int getBufferCapacityInFrames() {
		return bufferFrames();
	}

	@Deprecated
	protected int getNativeFrameCount() {
		return bufferFrames();
	}

	public int getNotificationMarkerPosition() {
		synchronized (mLock) {
			return mMarkerPosition;
		}
	}

	public int getPositionNotificationPeriod() {
		synchronized (mLock) {
			return mUpdatePeriod;
		}
	}

	public int getPlaybackHeadPosition() {
		synchronized (mLock) {
			return position_l();
		}
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	// AudioTrack::latency: the device's latency, two of its buffers here, and this track's buffer
	public int getLatency() {
		int deviceRate = AudioManager.nativeOutputRate();
		return (int)(2000L * AudioManager.nativeOutputFramesPerBuffer() / deviceRate + 1000L * bufferFrames() / mSampleRate);
	}

	public int getUnderrunCount() {
		return 0;
	}

	public int getPerformanceMode() {
		final int flags = mAttributes.getAllFlags();
		if ((flags & AudioAttributes.FLAG_LOW_LATENCY) != 0) {
			return PERFORMANCE_MODE_LOW_LATENCY;
		} else if ((flags & AudioAttributes.FLAG_DEEP_BUFFER) != 0) {
			return PERFORMANCE_MODE_POWER_SAVING;
		} else {
			return PERFORMANCE_MODE_NONE;
		}
	}

	static public int getNativeOutputSampleRate(int streamType) {
		return AudioManager.nativeOutputRate();
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	// AudioSystem::calculateMinFrameCount at speed 1: the slot gives no device latency, so the
	// least AOSP takes, two device buffers
	private static int minFrameCount(int sampleRate) {
		int afSampleRate = AudioManager.nativeOutputRate();
		long afFrameCount = AudioManager.nativeOutputFramesPerBuffer();
		long required = sampleRate == afSampleRate ? afFrameCount : afFrameCount * sampleRate / afSampleRate + 1 + 1;
		return (int)(2 * (required + 1 + 1));
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	static public int getMinBufferSize(int sampleRateInHz, int channelConfig, int audioFormat) {
		int channelCount = 0;
		switch (channelConfig) {
			case AudioFormat.CHANNEL_OUT_MONO:
			case AudioFormat.CHANNEL_CONFIGURATION_MONO:
				channelCount = 1;
				break;
			case AudioFormat.CHANNEL_OUT_STEREO:
			case AudioFormat.CHANNEL_CONFIGURATION_STEREO:
				channelCount = 2;
				break;
			default:
				if (!isMultichannelConfigSupported(channelConfig)) {
					Log.e(TAG, "getMinBufferSize(): Invalid channel configuration.");
					return ERROR_BAD_VALUE;
				} else {
					channelCount = AudioFormat.channelCountFromOutChannelMask(channelConfig);
				}
		}

		if (!AudioFormat.isPublicEncoding(audioFormat)) {
			Log.e(TAG, "getMinBufferSize(): Invalid audio format.");
			return ERROR_BAD_VALUE;
		}

		if ((sampleRateInHz < AudioFormat.SAMPLE_RATE_HZ_MIN) || (sampleRateInHz > AudioFormat.SAMPLE_RATE_HZ_MAX)) {
			Log.e(TAG, "getMinBufferSize(): " + sampleRateInHz + " Hz is not a supported sample rate.");
			return ERROR_BAD_VALUE;
		}

		int frames = minFrameCount(sampleRateInHz);
		return AudioFormat.isEncodingLinearFrames(audioFormat) ? frames * channelCount * AudioFormat.getBytesPerSample(audioFormat) : frames;
	}

	public int getAudioSessionId() {
		return mSessionId;
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	// AudioTrack::getTimestamp_l: none before the head's first frame is heard; time and position
	// never go back while the head runs on
	public boolean getTimestamp(AudioTimestamp timestamp) {
		if (timestamp == null) {
			throw new IllegalArgumentException();
		}
		synchronized (mLock) {
			boolean previousValid = mPreviousTimestampValid;
			mPreviousTimestampValid = false;
			if (mNativeTrack == 0 || (mNativeState != NATIVE_ACTIVE && mNativeState != NATIVE_PAUSED))
				return false;
			if (!native_timestamp(mNativeTrack, mStamp) || mStamp[0] < mPositionBase)
				return false;
			int position = (int)(mStamp[0] - mPositionBase);
			long time = mStamp[1];
			if (previousValid) {
				if (time < mPreviousTimestampTime)
					time = mPreviousTimestampTime;
				if (position - mPreviousTimestampPosition < 0)
					position = mPreviousTimestampPosition;
			}
			mPreviousTimestampPosition = position;
			mPreviousTimestampTime = time;
			mPreviousTimestampValid = true;
			timestamp.framePosition = position & 0xFFFFFFFFL;
			timestamp.nanoTime = time;
		}
		return true;
	}

	public void setPlaybackPositionUpdateListener(OnPlaybackPositionUpdateListener listener) {
		setPlaybackPositionUpdateListener(listener, null);
	}

	public void setPlaybackPositionUpdateListener(OnPlaybackPositionUpdateListener listener, Handler handler) {
		synchronized (mLock) {
			unschedule_l();
			mEventHandlerDelegate = listener != null ? new NativePositionEventHandlerDelegate(listener, handler) : null;
			schedule_l();
		}
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	private static float clampGainOrLevel(float gainOrLevel) {
		if (Float.isNaN(gainOrLevel)) {
			throw new IllegalArgumentException();
		}
		if (gainOrLevel < GAIN_MIN) {
			gainOrLevel = GAIN_MIN;
		} else if (gainOrLevel > GAIN_MAX) {
			gainOrLevel = GAIN_MAX;
		}
		return gainOrLevel;
	}

	@Deprecated
	public int setStereoVolume(float leftGain, float rightGain) {
		if (mState == STATE_UNINITIALIZED) {
			return ERROR_INVALID_OPERATION;
		}
		leftGain = clampGainOrLevel(leftGain);
		rightGain = clampGainOrLevel(rightGain);
		synchronized (mLock) {
			if (mNativeTrack != 0)
				native_volume(mNativeTrack, leftGain, rightGain);
		}
		return SUCCESS;
	}

	public int setVolume(float gain) {
		return setStereoVolume(gain, gain);
	}

	public int setNotificationMarkerPosition(int markerInFrames) {
		if (mState == STATE_UNINITIALIZED) {
			return ERROR_INVALID_OPERATION;
		}
		synchronized (mLock) {
			mMarkerPosition = markerInFrames;
			mMarkerReached = false;
			schedule_l();
		}
		return SUCCESS;
	}

	public int setPositionNotificationPeriod(int periodInFrames) {
		if (mState == STATE_UNINITIALIZED) {
			return ERROR_INVALID_OPERATION;
		}
		synchronized (mLock) {
			mNewPosition = position_l() + periodInFrames;
			mUpdatePeriod = periodInFrames;
			schedule_l();
		}
		return SUCCESS;
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	// AudioTrack::setPosition: the buffer's place; the head counts on
	public int setPlaybackHeadPosition(int positionInFrames) {
		if (mDataLoadMode == MODE_STREAM || mState == STATE_UNINITIALIZED || getPlayState() == PLAYSTATE_PLAYING) {
			return ERROR_INVALID_OPERATION;
		}
		if (!(0 <= positionInFrames && positionInFrames <= mNativeBufferSizeInFrames)) {
			return ERROR_BAD_VALUE;
		}
		synchronized (mLock) {
			if (mNativeTrack == 0 || mNativeState == NATIVE_ACTIVE)
				return ERROR_INVALID_OPERATION;
			mNewPosition = position_l() + mUpdatePeriod;
			return native_set_position(mNativeTrack, positionInFrames) ? SUCCESS : ERROR_BAD_VALUE;
		}
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	public int setLoopPoints(int startInFrames, int endInFrames, int loopCount) {
		if (mDataLoadMode == MODE_STREAM || mState == STATE_UNINITIALIZED || getPlayState() == PLAYSTATE_PLAYING) {
			return ERROR_INVALID_OPERATION;
		}
		if (loopCount == 0) {
			; // explicitly allowed as an exception to the loop region range check
		} else if (!(0 <= startInFrames && startInFrames < mNativeBufferSizeInFrames && startInFrames < endInFrames && endInFrames <= mNativeBufferSizeInFrames)) {
			return ERROR_BAD_VALUE;
		}
		synchronized (mLock) {
			if (mNativeTrack == 0 || mNativeState == NATIVE_ACTIVE)
				return ERROR_INVALID_OPERATION;
			return native_set_loop(mNativeTrack, startInFrames, endInFrames, loopCount) ? SUCCESS : ERROR_BAD_VALUE;
		}
	}

	@Deprecated
	protected void setState(int state) {
		mState = state;
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	public void play() throws IllegalStateException {
		if (mState != STATE_INITIALIZED) {
			throw new IllegalStateException("play() called on uninitialized AudioTrack.");
		}
		synchronized (mLock) {
			if (mNativeTrack == 0)
				throw new IllegalStateException("play() called on uninitialized AudioTrack.");
			// AudioTrack::start: from STOPPED or FLUSHED the head starts again at 0
			if (mNativeState != NATIVE_ACTIVE) {
				if (mNativeState == NATIVE_STOPPED || mNativeState == NATIVE_FLUSHED) {
					mPositionBase = native_played(mNativeTrack);
					mMarkerReached = false;
					mPreviousTimestampValid = false;
				}
				native_start(mNativeTrack);
				setNativeState_l(NATIVE_ACTIVE);
				mNewPosition = position_l() + mUpdatePeriod;
			}
			mPlayState = PLAYSTATE_PLAYING;
			schedule_l();
		}
	}

	public void stop() throws IllegalStateException {
		if (mState != STATE_INITIALIZED) {
			throw new IllegalStateException("stop() called on uninitialized AudioTrack.");
		}
		synchronized (mLock) {
			stop_l();
		}
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	// AudioTrack::stop: the marker and the period stay
	private void stop_l() {
		if (mNativeTrack != 0 && (mNativeState == NATIVE_ACTIVE || mNativeState == NATIVE_PAUSED)) {
			native_stop(mNativeTrack);
			setNativeState_l(NATIVE_STOPPED);
		}
		mPlayState = PLAYSTATE_STOPPED;
		unschedule_l();
	}

	public void pause() throws IllegalStateException {
		if (mState != STATE_INITIALIZED) {
			throw new IllegalStateException("pause() called on uninitialized AudioTrack.");
		}
		synchronized (mLock) {
			if (mNativeTrack != 0 && mNativeState == NATIVE_ACTIVE) {
				native_pause(mNativeTrack);
				setNativeState_l(NATIVE_PAUSED);
			}
			mPlayState = PLAYSTATE_PAUSED;
			unschedule_l();
		}
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	// AudioTrack::flush: a stream track's, while not active; it clears the marker and the period
	public void flush() {
		if (mState != STATE_INITIALIZED)
			return;
		synchronized (mLock) {
			if (mNativeTrack == 0 || mDataLoadMode == MODE_STATIC || mNativeState == NATIVE_ACTIVE)
				return;
			mMarkerPosition = 0;
			mMarkerReached = false;
			mUpdatePeriod = 0;
			native_flush(mNativeTrack);
			setNativeState_l(NATIVE_FLUSHED);
		}
	}

	public int write(@NonNull byte[] audioData, int offsetInBytes, int sizeInBytes) {
		return write(audioData, offsetInBytes, sizeInBytes, WRITE_BLOCKING);
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	public int write(@NonNull byte[] audioData, int offsetInBytes, int sizeInBytes, int writeMode) {
		if (mState == STATE_UNINITIALIZED || mAudioFormat == AudioFormat.ENCODING_PCM_FLOAT) {
			return ERROR_INVALID_OPERATION;
		}
		if ((writeMode != WRITE_BLOCKING) && (writeMode != WRITE_NON_BLOCKING)) {
			Log.e(TAG, "AudioTrack.write() called with invalid blocking mode");
			return ERROR_BAD_VALUE;
		}
		if ((audioData == null) || (offsetInBytes < 0) || (sizeInBytes < 0) || (offsetInBytes + sizeInBytes < 0) // detect integer overflow
		    || (offsetInBytes + sizeInBytes > audioData.length)) {
			return ERROR_BAD_VALUE;
		}
		long track = hold();
		if (track == 0)
			return ERROR_INVALID_OPERATION;
		int ret;
		try {
			ret = native_write_byte(track, audioData, offsetInBytes, sizeInBytes, mChannelCount, mAudioFormat, mDataLoadMode == MODE_STATIC, writeMode == WRITE_BLOCKING);
		} finally {
			native_drop(track);
		}
		return loaded(ret);
	}

	public int write(@NonNull short[] audioData, int offsetInShorts, int sizeInShorts) {
		return write(audioData, offsetInShorts, sizeInShorts, WRITE_BLOCKING);
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	public int write(@NonNull short[] audioData, int offsetInShorts, int sizeInShorts, int writeMode) {
		if (mState == STATE_UNINITIALIZED || mAudioFormat == AudioFormat.ENCODING_PCM_FLOAT) {
			return ERROR_INVALID_OPERATION;
		}
		if ((writeMode != WRITE_BLOCKING) && (writeMode != WRITE_NON_BLOCKING)) {
			Log.e(TAG, "AudioTrack.write() called with invalid blocking mode");
			return ERROR_BAD_VALUE;
		}
		if ((audioData == null) || (offsetInShorts < 0) || (sizeInShorts < 0) || (offsetInShorts + sizeInShorts < 0) // detect integer overflow
		    || (offsetInShorts + sizeInShorts > audioData.length)) {
			return ERROR_BAD_VALUE;
		}
		long track = hold();
		if (track == 0)
			return ERROR_INVALID_OPERATION;
		int ret;
		try {
			ret = native_write_short(track, audioData, offsetInShorts, sizeInShorts, mChannelCount, mDataLoadMode == MODE_STATIC, writeMode == WRITE_BLOCKING);
		} finally {
			native_drop(track);
		}
		return loaded(ret);
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	public int write(@NonNull float[] audioData, int offsetInFloats, int sizeInFloats, int writeMode) {
		if (mState == STATE_UNINITIALIZED) {
			Log.e(TAG, "AudioTrack.write() called in invalid state STATE_UNINITIALIZED");
			return ERROR_INVALID_OPERATION;
		}
		if (mAudioFormat != AudioFormat.ENCODING_PCM_FLOAT) {
			Log.e(TAG, "AudioTrack.write(float[] ...) requires format ENCODING_PCM_FLOAT");
			return ERROR_INVALID_OPERATION;
		}
		if ((writeMode != WRITE_BLOCKING) && (writeMode != WRITE_NON_BLOCKING)) {
			Log.e(TAG, "AudioTrack.write() called with invalid blocking mode");
			return ERROR_BAD_VALUE;
		}
		if ((audioData == null) || (offsetInFloats < 0) || (sizeInFloats < 0) || (offsetInFloats + sizeInFloats < 0) // detect integer overflow
		    || (offsetInFloats + sizeInFloats > audioData.length)) {
			Log.e(TAG, "AudioTrack.write() called with invalid array, offset, or size");
			return ERROR_BAD_VALUE;
		}
		long track = hold();
		if (track == 0)
			return ERROR_INVALID_OPERATION;
		int ret;
		try {
			ret = native_write_float(track, audioData, offsetInFloats, sizeInFloats, mChannelCount, mDataLoadMode == MODE_STATIC, writeMode == WRITE_BLOCKING);
		} finally {
			native_drop(track);
		}
		return loaded(ret);
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	public int write(@NonNull ByteBuffer audioData, int sizeInBytes, int writeMode) {
		if (mState == STATE_UNINITIALIZED) {
			Log.e(TAG, "AudioTrack.write() called in invalid state STATE_UNINITIALIZED");
			return ERROR_INVALID_OPERATION;
		}
		if ((writeMode != WRITE_BLOCKING) && (writeMode != WRITE_NON_BLOCKING)) {
			Log.e(TAG, "AudioTrack.write() called with invalid blocking mode");
			return ERROR_BAD_VALUE;
		}
		if ((audioData == null) || (sizeInBytes < 0) || (sizeInBytes > audioData.remaining())) {
			Log.e(TAG, "AudioTrack.write() called with invalid size (" + sizeInBytes + ") value");
			return ERROR_BAD_VALUE;
		}
		long track = hold();
		if (track == 0)
			return ERROR_INVALID_OPERATION;
		int ret;
		try {
			boolean isStatic = mDataLoadMode == MODE_STATIC;
			if (audioData.isDirect()) {
				ret = native_write_native_bytes(track, audioData, audioData.position(), sizeInBytes, mChannelCount, mAudioFormat, isStatic, writeMode == WRITE_BLOCKING);
			} else {
				ret = native_write_byte(track, NioUtils.unsafeArray(audioData), NioUtils.unsafeArrayOffset(audioData) + audioData.position(), sizeInBytes, mChannelCount, mAudioFormat, isStatic, writeMode == WRITE_BLOCKING);
			}
		} finally {
			native_drop(track);
		}
		ret = loaded(ret);
		if (ret > 0) {
			audioData.position(audioData.position() + ret);
		}
		return ret;
	}

	// AOSP's HW_AV_SYNC header goes only to a track with that flag, which no output here takes
	public int write(@NonNull ByteBuffer audioData, int sizeInBytes, int writeMode, long timestamp) {
		if (mState == STATE_UNINITIALIZED) {
			Log.e(TAG, "AudioTrack.write() called in invalid state STATE_UNINITIALIZED");
			return ERROR_INVALID_OPERATION;
		}
		if (mDataLoadMode != MODE_STREAM) {
			Log.e(TAG, "AudioTrack.write() with timestamp called for non-streaming mode track");
			return ERROR_INVALID_OPERATION;
		}
		return write(audioData, sizeInBytes, writeMode);
	}

	// a static track's first data makes it STATE_INITIALIZED
	private int loaded(int ret) {
		if ((mDataLoadMode == MODE_STATIC) && (mState == STATE_NO_STATIC_DATA) && (ret > 0)) {
			mState = STATE_INITIALIZED;
		}
		return ret;
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	// AudioTrack::reload: the head and the buffer's place back to 0, the loop kept
	public int reloadStaticData() {
		if (mDataLoadMode == MODE_STREAM || mState != STATE_INITIALIZED) {
			return ERROR_INVALID_OPERATION;
		}
		synchronized (mLock) {
			if (mNativeTrack == 0 || mNativeState == NATIVE_ACTIVE)
				return ERROR_INVALID_OPERATION;
			mNewPosition = mUpdatePeriod;
			mPositionBase = native_played(mNativeTrack);
			mPreviousTimestampValid = false;
			native_set_position(mNativeTrack, 0);
			return SUCCESS;
		}
	}

	public int attachAuxEffect(int effectId) {
		if (mState == STATE_UNINITIALIZED) {
			return ERROR_INVALID_OPERATION;
		}
		return ERROR;
	}

	public int setAuxEffectSendLevel(float level) {
		if (mState == STATE_UNINITIALIZED) {
			return ERROR_INVALID_OPERATION;
		}
		clampGainOrLevel(level);
		return SUCCESS;
	}

	public interface OnPlaybackPositionUpdateListener {
		void onMarkerReached(AudioTrack track);
		void onPeriodicNotification(AudioTrack track);
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	private class NativePositionEventHandlerDelegate {
		final OnPlaybackPositionUpdateListener listener;
		final Handler handler;

		NativePositionEventHandlerDelegate(OnPlaybackPositionUpdateListener listener, Handler handler) {
			Looper looper;
			if (handler != null) {
				looper = handler.getLooper();
			} else {
				looper = mInitializationLooper;
			}
			this.listener = listener;
			this.handler = looper != null ? new Handler(looper) : null;
		}
	}

	// under mLock
	private int position_l() {
		if (mNativeTrack == 0 || mNativeState == NATIVE_STOPPED || mNativeState == NATIVE_FLUSHED)
			return 0;
		return (int)(native_played(mNativeTrack) - mPositionBase);
	}

	// under mLock
	private void setNativeState_l(int state) {
		mNativeState = state;
		synchronized (AudioTrack.class) {
			playing.remove(mSelf);
			if (state == NATIVE_ACTIVE && !ended_apps.contains(mApp))
				playing.add(mSelf);
		}
	}

	static boolean anyPlaying() {
		synchronized (AudioTrack.class) {
			for (WeakReference<AudioTrack> ref : playing) {
				AudioTrack track = ref.get();
				if (track != null && track.mStreamType == AudioManager.STREAM_MUSIC)
					return true;
			}
			return false;
		}
	}

	/** @hide Whether a track of app's that plays speech plays: framework ducking would garble it. */
	public static boolean atlPlaysSpeech(ATLLoadedApp app) {
		synchronized (AudioTrack.class) {
			for (WeakReference<AudioTrack> ref : playing) {
				AudioTrack track = ref.get();
				if (track != null && track.mApp == app && track.mAttributes.getContentType() == AudioAttributes.CONTENT_TYPE_SPEECH)
					return true;
			}
			return false;
		}
	}

	/** @hide app ended: its tracks play no more, whatever their state says. */
	public static void atlAppEnded(ATLLoadedApp app) {
		synchronized (AudioTrack.class) {
			ended_apps.add(app);
			playing.removeIf(ref -> {
				AudioTrack track = ref.get();
				return track == null || track.mApp == app;
			});
		}
	}

	// weak: a Looper's queue holds it while a marker or a period is due
	private static final class Poll implements Runnable {
		private final WeakReference<AudioTrack> track;

		Poll(WeakReference<AudioTrack> track) {
			this.track = track;
		}

		@Override
		public void run() {
			AudioTrack polled = track.get();
			if (polled != null)
				polled.poll();
		}
	}

	// under mLock: the next look for a marker or a period, while one is due and the track plays
	private void schedule_l() {
		NativePositionEventHandlerDelegate delegate = mEventHandlerDelegate;
		if (delegate == null || delegate.handler == null)
			return;
		delegate.handler.removeCallbacks(mPoll);
		if (mNativeTrack == 0 || mNativeState != NATIVE_ACTIVE)
			return;
		boolean marker = mMarkerPosition != 0 && !mMarkerReached;
		if (!marker && mUpdatePeriod <= 0)
			return;
		int position = position_l();
		long frames = Long.MAX_VALUE;
		if (marker)
			frames = Math.max(0, mMarkerPosition - position);
		if (mUpdatePeriod > 0)
			frames = Math.min(frames, Math.max(0, mNewPosition - position));
		long ms = Math.max(POLL_MIN_MS, Math.min(POLL_MAX_MS, frames * 1000 / mSampleRate));
		delegate.handler.postDelayed(mPoll, ms);
	}

	// under mLock
	private void unschedule_l() {
		NativePositionEventHandlerDelegate delegate = mEventHandlerDelegate;
		if (delegate != null && delegate.handler != null)
			delegate.handler.removeCallbacks(mPoll);
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	// AudioTrack::processAudioBuffer's marker and new-position events, on the delegate's handler
	private void poll() {
		boolean marker = false;
		int periods = 0;
		OnPlaybackPositionUpdateListener listener;
		synchronized (mLock) {
			NativePositionEventHandlerDelegate delegate = mEventHandlerDelegate;
			if (delegate == null || mNativeTrack == 0 || mNativeState != NATIVE_ACTIVE)
				return;
			listener = delegate.listener;
			int position = position_l();
			if (!mMarkerReached && mMarkerPosition != 0 && position - mMarkerPosition >= 0) {
				mMarkerReached = marker = true;
			}
			if (mUpdatePeriod > 0 && position - mNewPosition >= 0) {
				periods = ((position - mNewPosition) / mUpdatePeriod) + 1;
				mNewPosition += mUpdatePeriod * periods;
			}
			schedule_l();
		}
		if (marker)
			listener.onMarkerReached(this);
		for (; periods > 0; periods--)
			listener.onPeriodicNotification(this);
	}

	// the native track held for a call that runs without mLock, or 0 once released
	private long hold() {
		synchronized (mLock) {
			if (mNativeTrack != 0)
				native_hold(mNativeTrack);
			return mNativeTrack;
		}
	}

	private static native long native_open(int rate, int channels, int encoding, int frames, boolean isStatic);
	private static native void native_hold(long track);
	private static native void native_drop(long track);
	private static native void native_release(long track);
	// the writes answer in the array's units, as AOSP's; a static track's write loads its start
	private static native int native_write_byte(long track, byte[] data, int offsetInBytes, int sizeInBytes, int channels, int encoding, boolean isStatic, boolean blocking);
	private static native int native_write_short(long track, short[] data, int offsetInShorts, int sizeInShorts, int channels, boolean isStatic, boolean blocking);
	private static native int native_write_float(long track, float[] data, int offsetInFloats, int sizeInFloats, int channels, boolean isStatic, boolean blocking);
	private static native int native_write_native_bytes(long track, ByteBuffer data, int offsetInBytes, int sizeInBytes, int channels, int encoding, boolean isStatic, boolean blocking);
	private static native void native_start(long track);
	private static native void native_pause(long track);
	private static native void native_stop(long track);
	private static native void native_flush(long track);
	private static native long native_played(long track);
	private static native int native_frames(long track);
	private static native boolean native_timestamp(long track, long[] stamp);
	private static native boolean native_set_position(long track, int position);
	private static native boolean native_set_loop(long track, int start, int end, int count);
	private static native void native_volume(long track, float left, float right);
}

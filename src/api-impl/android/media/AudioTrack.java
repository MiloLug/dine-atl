/*
 * Portions Copyright (C) 2008 The Android Open Source Project, from
 * media/java/android/media/AudioTrack.java, core/jni/android_media_AudioTrack.cpp and frameworks/av
 * media/libaudioclient/AudioTrack.cpp at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md.
 */
package android.media;

import android.atl.ATLLoadedApp;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.NioUtils;
import java.util.ArrayList;

public class AudioTrack {
	private static final String TAG = "android.media.AudioTrack";

	/* Copyright (C) 2008 The Android Open Source Project */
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
	public static final int WRITE_BLOCKING = 0;
	public static final int WRITE_NON_BLOCKING = 1;
	public static final int PERFORMANCE_MODE_NONE = 0;
	public static final int PERFORMANCE_MODE_LOW_LATENCY = 1;
	public static final int PERFORMANCE_MODE_POWER_SAVING = 2;
	private static final float GAIN_MIN = 0.0f;
	private static final float GAIN_MAX = 1.0f;
	static final int OUT_CHANNEL_COUNT_MAX = 8;
	private static final int SUPPORTED_OUT_CHANNELS =
			AudioFormat.CHANNEL_OUT_FRONT_LEFT |
			AudioFormat.CHANNEL_OUT_FRONT_RIGHT |
			AudioFormat.CHANNEL_OUT_FRONT_CENTER |
			AudioFormat.CHANNEL_OUT_LOW_FREQUENCY |
			AudioFormat.CHANNEL_OUT_BACK_LEFT |
			AudioFormat.CHANNEL_OUT_BACK_RIGHT |
			AudioFormat.CHANNEL_OUT_BACK_CENTER |
			AudioFormat.CHANNEL_OUT_SIDE_LEFT |
			AudioFormat.CHANNEL_OUT_SIDE_RIGHT;

	/** AudioTrack.cpp's STATE_*: unlike the play state, a flush of a paused track shows here. */
	private static final int NATIVE_STOPPED = 0;
	private static final int NATIVE_ACTIVE = 1;
	private static final int NATIVE_PAUSED = 2;
	private static final int NATIVE_FLUSHED = 3;

	/** Every track that may play, of every app; guarded by itself. */
	private static final ArrayList<WeakReference<AudioTrack>> sTracks = new ArrayList<>();

	private final AudioAttributes mAttributes;
	private final Looper mInitializationLooper;
	private final WeakReference<ATLLoadedApp> mApp;
	private int mSampleRate;
	private int mChannelCount;
	private int mChannelMask;
	private int mChannelConfiguration;
	private int mChannelIndexMask;
	private int mAudioFormat;
	private int mDataLoadMode;
	private int mBufferSizeInFrames;
	private int mSessionId = AudioManager.AUDIO_SESSION_ID_GENERATE;
	private volatile int mState = STATE_UNINITIALIZED;

	private final Object mPlayStateLock = new Object();
	// guarded by mPlayStateLock, down to mEvents
	private long mTrack;
	private int mPlayState = PLAYSTATE_STOPPED;
	private int mNativeState = NATIVE_STOPPED;
	private boolean mAppEnded;
	/** What native_played said where the head reads 0. */
	private long mBase;
	private boolean mPreviousTimestampValid;
	private long mPreviousTimestampFrame;
	private long mPreviousTimestampTime;
	private int mMarkerPosition;
	private boolean mMarkerReached;
	private int mUpdatePeriod;
	private int mNewPosition;
	private Events mEvents;

	/* Copyright (C) 2008 The Android Open Source Project */
	public AudioTrack(int streamType, int sampleRateInHz, int channelConfig, int audioFormat,
			int bufferSizeInBytes, int mode)
	throws IllegalArgumentException {
		this(streamType, sampleRateInHz, channelConfig, audioFormat,
				bufferSizeInBytes, mode, AudioManager.AUDIO_SESSION_ID_GENERATE);
	}

	public AudioTrack(int streamType, int sampleRateInHz, int channelConfig, int audioFormat,
			int bufferSizeInBytes, int mode, int sessionId)
	throws IllegalArgumentException {
		this((new AudioAttributes.Builder())
					.setLegacyStreamType(streamType)
					.build(),
				(new AudioFormat.Builder())
					.setChannelMask(channelConfig)
					.setEncoding(audioFormat)
					.setSampleRate(sampleRateInHz)
					.build(),
				bufferSizeInBytes,
				mode, sessionId);
	}

	public AudioTrack(AudioAttributes attributes, AudioFormat format, int bufferSizeInBytes,
			int mode, int sessionId)
					throws IllegalArgumentException {
		if (attributes == null) {
			throw new IllegalArgumentException("Illegal null AudioAttributes");
		}
		if (format == null) {
			throw new IllegalArgumentException("Illegal null AudioFormat");
		}
		mAttributes = attributes;
		Looper looper = Looper.myLooper();
		mInitializationLooper = looper != null ? looper : Looper.getMainLooper();
		mApp = new WeakReference<>(ATLLoadedApp.ofCurrentThread());

		int rate = format.getSampleRate();
		if (rate == AudioFormat.SAMPLE_RATE_UNSPECIFIED) {
			rate = 0;
		}

		int channelIndexMask = 0;
		if ((format.getPropertySetMask()
				& AudioFormat.AUDIO_FORMAT_HAS_PROPERTY_CHANNEL_INDEX_MASK) != 0) {
			channelIndexMask = format.getChannelIndexMask();
		}
		int channelMask = 0;
		if ((format.getPropertySetMask()
				& AudioFormat.AUDIO_FORMAT_HAS_PROPERTY_CHANNEL_MASK) != 0) {
			channelMask = format.getChannelMask();
		} else if (channelIndexMask == 0) { // if no masks at all, use stereo
			channelMask = AudioFormat.CHANNEL_OUT_FRONT_LEFT
					| AudioFormat.CHANNEL_OUT_FRONT_RIGHT;
		}
		int encoding = AudioFormat.ENCODING_DEFAULT;
		if ((format.getPropertySetMask() & AudioFormat.AUDIO_FORMAT_HAS_PROPERTY_ENCODING) != 0) {
			encoding = format.getEncoding();
		}
		audioParamCheck(rate, channelMask, channelIndexMask, encoding, mode);
		audioBuffSizeCheck(bufferSizeInBytes);
		if (sessionId < 0) {
			throw new IllegalArgumentException("Invalid audio session ID: " + sessionId);
		}

		if (mSampleRate == AudioFormat.SAMPLE_RATE_UNSPECIFIED)
			mSampleRate = AudioManager.nativeOutputRate();
		if (!open()) {
			Log.e(TAG, "no track of " + mSampleRate + " Hz, " + mChannelCount + " channels, encoding " + mAudioFormat);
			return;
		}
		mSessionId = sessionId != AudioManager.AUDIO_SESSION_ID_GENERATE ? sessionId : AudioManager.newSessionId();
		mState = mode == MODE_STATIC ? STATE_NO_STATIC_DATA : STATE_INITIALIZED;
	}

	private boolean open() {
		// HW_AV_SYNC needs an output that reads times out of the data
		if ((mAttributes.getFlags() & AudioAttributes.FLAG_HW_AV_SYNC) != 0)
			return false;
		if (mAudioFormat != AudioFormat.ENCODING_PCM_8BIT && mAudioFormat != AudioFormat.ENCODING_PCM_16BIT
		    && mAudioFormat != AudioFormat.ENCODING_PCM_FLOAT)
			return false;
		int minFrames = minFrameCount(mSampleRate);
		if (minFrames <= 0)
			return false;
		boolean isStatic = mDataLoadMode == MODE_STATIC;
		// before the open: an app that ends in between still finds the track
		synchronized (sTracks) {
			sTracks.removeIf(track -> track.get() == null);
			sTracks.add(new WeakReference<>(this));
		}
		mTrack = native_open(mSampleRate, mChannelCount, mAudioFormat,
		                     isStatic ? mBufferSizeInFrames : Math.max(mBufferSizeInFrames, minFrames), isStatic);
		return mTrack != 0;
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	private void audioParamCheck(int sampleRateInHz, int channelConfig, int channelIndexMask,
								 int audioFormat, int mode) {
		if ((sampleRateInHz < AudioFormat.SAMPLE_RATE_HZ_MIN ||
				sampleRateInHz > AudioFormat.SAMPLE_RATE_HZ_MAX) &&
				sampleRateInHz != AudioFormat.SAMPLE_RATE_UNSPECIFIED) {
			throw new IllegalArgumentException(sampleRateInHz
					+ "Hz is not a supported sample rate.");
		}
		mSampleRate = sampleRateInHz;

		// IEC61937 is based on stereo. We could coerce it to stereo.
		// But the application needs to know the stream is stereo so that
		// it is encoded and played correctly. So better to just reject it.
		if (audioFormat == AudioFormat.ENCODING_IEC61937
				&& channelConfig != AudioFormat.CHANNEL_OUT_STEREO) {
			throw new IllegalArgumentException(
					"ENCODING_IEC61937 must be configured as CHANNEL_OUT_STEREO");
		}

		mChannelConfiguration = channelConfig;

		switch (channelConfig) {
		case AudioFormat.CHANNEL_OUT_DEFAULT:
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
		// check the channel index configuration (if present)
		mChannelIndexMask = channelIndexMask;
		if (mChannelIndexMask != 0) {
			final int indexMask = (1 << OUT_CHANNEL_COUNT_MAX) - 1;
			if ((channelIndexMask & ~indexMask) != 0) {
				throw new IllegalArgumentException("Unsupported channel index configuration "
						+ channelIndexMask);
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

		if (((mode != MODE_STREAM) && (mode != MODE_STATIC)) ||
				((mode != MODE_STREAM) && !AudioFormat.isEncodingLinearPcm(mAudioFormat))) {
			throw new IllegalArgumentException("Invalid mode.");
		}
		mDataLoadMode = mode;
	}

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

		mBufferSizeInFrames = audioBufferSize / frameSizeInBytes;
	}

	private static boolean isMultichannelConfigSupported(int channelConfig) {
		if ((channelConfig & SUPPORTED_OUT_CHANNELS) != channelConfig) {
			Log.e(TAG, "Channel configuration features unsupported channels");
			return false;
		}
		final int channelCount = AudioFormat.channelCountFromOutChannelMask(channelConfig);
		if (channelCount > OUT_CHANNEL_COUNT_MAX) {
			Log.e(TAG, "Channel configuration contains too many channels " +
					channelCount + ">" + OUT_CHANNEL_COUNT_MAX);
			return false;
		}
		// check for unsupported multichannel combinations:
		// - FL/FR must be present
		// - L/R channels must be paired (e.g. no single L channel)
		final int frontPair =
				AudioFormat.CHANNEL_OUT_FRONT_LEFT | AudioFormat.CHANNEL_OUT_FRONT_RIGHT;
		if ((channelConfig & frontPair) != frontPair) {
				Log.e(TAG, "Front channels must be present in multichannel configurations");
				return false;
		}
		final int backPair =
				AudioFormat.CHANNEL_OUT_BACK_LEFT | AudioFormat.CHANNEL_OUT_BACK_RIGHT;
		if ((channelConfig & backPair) != 0) {
			if ((channelConfig & backPair) != backPair) {
				Log.e(TAG, "Rear channels can't be used independently");
				return false;
			}
		}
		final int sidePair =
				AudioFormat.CHANNEL_OUT_SIDE_LEFT | AudioFormat.CHANNEL_OUT_SIDE_RIGHT;
		if ((channelConfig & sidePair) != 0
				&& (channelConfig & sidePair) != sidePair) {
			Log.e(TAG, "Side channels can't be used independently");
			return false;
		}
		return true;
	}

	public static int getMinBufferSize(int sampleRateInHz, int channelConfig, int audioFormat) {
		int channelCount = 0;
		switch(channelConfig) {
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

		if ( (sampleRateInHz < AudioFormat.SAMPLE_RATE_HZ_MIN) ||
				(sampleRateInHz > AudioFormat.SAMPLE_RATE_HZ_MAX) ) {
			Log.e(TAG, "getMinBufferSize(): " + sampleRateInHz + " Hz is not a supported sample rate.");
			return ERROR_BAD_VALUE;
		}

		int frames = minFrameCount(sampleRateInHz);
		if (frames <= 0) {
			Log.e(TAG, "getMinBufferSize(): error querying hardware");
			return ERROR;
		}
		return AudioFormat.isEncodingLinearFrames(audioFormat)
				? frames * channelCount * AudioFormat.getBytesPerSample(audioFormat) : frames;
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	// AudioTrack.cpp's calculateMinFrameCount for a double buffer at speed 1, 0 with no output
	private static int minFrameCount(int sampleRate) {
		int outputRate = AudioManager.nativeOutputRate();
		int outputFrames = AudioManager.nativeOutputFramesPerBuffer();
		if (outputRate <= 0 || outputFrames <= 0)
			return 0;
		int needed = sampleRate == outputRate ? outputFrames : (int)((long)outputFrames * sampleRate / outputRate + 1 + 1);
		return 2 * (needed + 1 + 1);
	}

	/* Copyright (C) 2008 The Android Open Source Project */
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

		public Builder setAudioAttributes(AudioAttributes attributes)
				throws IllegalArgumentException {
			if (attributes == null) {
				throw new IllegalArgumentException("Illegal null AudioAttributes argument");
			}
			// keep reference, we only copy the data when building
			mAttributes = attributes;
			return this;
		}

		public Builder setAudioFormat(AudioFormat format)
				throws IllegalArgumentException {
			if (format == null) {
				throw new IllegalArgumentException("Illegal null AudioFormat argument");
			}
			// keep reference, we only copy the data when building
			mFormat = format;
			return this;
		}

		public Builder setBufferSizeInBytes(int bufferSizeInBytes)
				throws IllegalArgumentException {
			if (bufferSizeInBytes <= 0) {
				throw new IllegalArgumentException("Invalid buffer size " + bufferSizeInBytes);
			}
			mBufferSizeInBytes = bufferSizeInBytes;
			return this;
		}

		public Builder setTransferMode(int mode)
				throws IllegalArgumentException {
			switch(mode) {
				case MODE_STREAM:
				case MODE_STATIC:
					mMode = mode;
					break;
				default:
					throw new IllegalArgumentException("Invalid transfer mode " + mode);
			}
			return this;
		}

		public Builder setSessionId(int sessionId)
				throws IllegalArgumentException {
			if ((sessionId != AudioManager.AUDIO_SESSION_ID_GENERATE) && (sessionId < 1)) {
				throw new IllegalArgumentException("Invalid audio session ID " + sessionId);
			}
			mSessionId = sessionId;
			return this;
		}

		public Builder setPerformanceMode(int performanceMode) {
			switch (performanceMode) {
				case PERFORMANCE_MODE_NONE:
				case PERFORMANCE_MODE_LOW_LATENCY:
				case PERFORMANCE_MODE_POWER_SAVING:
					mPerformanceMode = performanceMode;
					break;
				default:
					throw new IllegalArgumentException(
							"Invalid performance mode " + performanceMode);
			}
			return this;
		}

		public Builder setOffloadedPlayback(boolean offload) {
			mOffload = offload;
			return this;
		}

		public AudioTrack build() throws UnsupportedOperationException {
			if (mAttributes == null) {
				mAttributes = new AudioAttributes.Builder()
						.setUsage(AudioAttributes.USAGE_MEDIA)
						.build();
			}
			if (mPerformanceMode == PERFORMANCE_MODE_LOW_LATENCY) {
				mAttributes = new AudioAttributes.Builder(mAttributes)
					.replaceFlags((mAttributes.getAllFlags()
							| AudioAttributes.FLAG_LOW_LATENCY)
							& ~AudioAttributes.FLAG_DEEP_BUFFER)
					.build();
			} else if (mPerformanceMode == PERFORMANCE_MODE_POWER_SAVING) {
				mAttributes = new AudioAttributes.Builder(mAttributes)
					.replaceFlags((mAttributes.getAllFlags()
							| AudioAttributes.FLAG_DEEP_BUFFER)
							& ~AudioAttributes.FLAG_LOW_LATENCY)
					.build();
			}

			if (mFormat == null) {
				mFormat = new AudioFormat.Builder()
						.setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
						.setEncoding(AudioFormat.ENCODING_DEFAULT)
						.build();
			}

			if (mOffload) {
				throw new UnsupportedOperationException(
						"Cannot create AudioTrack, offload format / attributes not supported");
			}

			try {
				// If the buffer size is not specified in streaming mode,
				// use a single frame for the buffer size and let the
				// native code figure out the minimum buffer size.
				if (mMode == MODE_STREAM && mBufferSizeInBytes == 0) {
					mBufferSizeInBytes = mFormat.getChannelCount()
							* AudioFormat.getBytesPerSample(mFormat.getEncoding());
				}
				final AudioTrack track = new AudioTrack(
						mAttributes, mFormat, mBufferSizeInBytes, mMode, mSessionId);
				if (track.getState() == STATE_UNINITIALIZED) {
					// release is not necessary
					throw new UnsupportedOperationException("Cannot create AudioTrack");
				}
				return track;
			} catch (IllegalArgumentException e) {
				throw new UnsupportedOperationException(e.getMessage());
			}
		}
	}

	/** Whether a track of any app plays on the music stream. */
	static boolean anyPlaying() {
		for (AudioTrack track : tracks()) {
			if (AudioAttributes.toLegacyStreamType(track.mAttributes) == AudioManager.STREAM_MUSIC && track.sounds())
				return true;
		}
		return false;
	}

	public static boolean atlPlaysSpeech(ATLLoadedApp app) {
		for (AudioTrack track : tracks()) {
			if (track.mApp.get() == app && track.mAttributes.getContentType() == AudioAttributes.CONTENT_TYPE_SPEECH && track.sounds())
				return true;
		}
		return false;
	}

	/** C calls it when an app ends (android_atl_ATLAudioFocus.c). */
	public static void atlAppEnded(ATLLoadedApp app) {
		for (AudioTrack track : tracks()) {
			if (track.mApp.get() == app) {
				synchronized (track.mPlayStateLock) {
					track.mAppEnded = true;
				}
			}
		}
	}

	private static ArrayList<AudioTrack> tracks() {
		ArrayList<AudioTrack> tracks = new ArrayList<>();
		synchronized (sTracks) {
			for (WeakReference<AudioTrack> reference : sTracks) {
				AudioTrack track = reference.get();
				if (track != null)
					tracks.add(track);
			}
		}
		return tracks;
	}

	/** Private, so that no app's override runs under the locks of those who ask. */
	private boolean sounds() {
		synchronized (mPlayStateLock) {
			if (mTrack == 0 || mAppEnded || mNativeState != NATIVE_ACTIVE)
				return false;
			return mDataLoadMode != MODE_STATIC || native_position(mTrack) < mBufferSizeInFrames;
		}
	}

	/** A reference for a write, which waits outside the lock; 0 once released. */
	private long hold() {
		synchronized (mPlayStateLock) {
			if (mTrack != 0)
				native_hold(mTrack);
			return mTrack;
		}
	}

	private int written(long track, int result) {
		native_drop(track);
		if (result > 0) {
			synchronized (mPlayStateLock) {
				if (mState == STATE_NO_STATIC_DATA)
					mState = STATE_INITIALIZED;
			}
		}
		return result;
	}

	/** Under mPlayStateLock. */
	private void checkTrack() {
		if (mTrack == 0)
			throw new IllegalStateException("Unable to retrieve AudioTrack pointer");
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	public void release() {
		// a subclass's stop too
		try {
			stop();
		} catch (IllegalStateException ise) {
		}
		releaseTrack();
	}

	private void releaseTrack() {
		synchronized (mPlayStateLock) {
			if (mTrack != 0)
				native_release(mTrack);
			mTrack = 0;
			mState = STATE_UNINITIALIZED;
			mPlayState = PLAYSTATE_STOPPED;
			mNativeState = NATIVE_STOPPED;
			unschedule();
		}
	}

	@Override
	protected void finalize() throws Throwable {
		releaseTrack();
	}

	public static float getMinVolume() {
		return GAIN_MIN;
	}

	public static float getMaxVolume() {
		return GAIN_MAX;
	}

	public int getSampleRate() {
		return mSampleRate;
	}

	public int getPlaybackRate() {
		synchronized (mPlayStateLock) {
			checkTrack();
			return mSampleRate;
		}
	}

	public AudioAttributes getAudioAttributes() {
		if (mState == STATE_UNINITIALIZED) {
			throw new IllegalStateException("track not initialized");
		}
		return mAttributes;
	}

	public int getAudioFormat() {
		return mAudioFormat;
	}

	public int getStreamType() {
		return AudioAttributes.toLegacyStreamType(mAttributes);
	}

	public int getChannelConfiguration() {
		return mChannelConfiguration;
	}

	public AudioFormat getFormat() {
		AudioFormat.Builder builder = new AudioFormat.Builder()
			.setSampleRate(mSampleRate)
			.setEncoding(mAudioFormat);
		if (mChannelConfiguration != AudioFormat.CHANNEL_INVALID) {
			builder.setChannelMask(mChannelConfiguration);
		}
		if (mChannelIndexMask != AudioFormat.CHANNEL_INVALID ) {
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
		synchronized (mPlayStateLock) {
			return mPlayState;
		}
	}

	public int getBufferSizeInFrames() {
		synchronized (mPlayStateLock) {
			checkTrack();
			return mDataLoadMode == MODE_STATIC ? mBufferSizeInFrames : native_frames(mTrack);
		}
	}

	/** Keeps the size, and says so as AOSP does: the result is the size there is. */
	public int setBufferSizeInFrames(int bufferSizeInFrames) {
		if (mDataLoadMode == MODE_STATIC || mState == STATE_UNINITIALIZED) {
			return ERROR_INVALID_OPERATION;
		}
		if (bufferSizeInFrames < 0) {
			return ERROR_BAD_VALUE;
		}
		return getBufferSizeInFrames();
	}

	public int getBufferCapacityInFrames() {
		return getBufferSizeInFrames();
	}

	@Deprecated
	protected int getNativeFrameCount() {
		return getBufferCapacityInFrames();
	}

	public int getNotificationMarkerPosition() {
		synchronized (mPlayStateLock) {
			checkTrack();
			return mMarkerPosition;
		}
	}

	public int getPositionNotificationPeriod() {
		synchronized (mPlayStateLock) {
			checkTrack();
			return mUpdatePeriod;
		}
	}

	public int getPlaybackHeadPosition() {
		synchronized (mPlayStateLock) {
			checkTrack();
			return head();
		}
	}

	/** AudioTrack::getPosition, under mPlayStateLock with a track. */
	private int head() {
		if (mNativeState == NATIVE_STOPPED || mNativeState == NATIVE_FLUSHED)
			return 0;
		return (int)(native_played(mTrack) - mBase);
	}

	/** AudioTrack::updateLatency_l, the device's part as minFrameCount's double buffer. */
	public int getLatency() {
		int outputRate = AudioManager.nativeOutputRate();
		int device = outputRate > 0 ? (int)(2000L * AudioManager.nativeOutputFramesPerBuffer() / outputRate) : 0;
		return device + (int)(1000L * getBufferCapacityInFrames() / mSampleRate);
	}

	public int getUnderrunCount() {
		synchronized (mPlayStateLock) {
			checkTrack();
			return 0;
		}
	}

	public int getPerformanceMode() {
		return PERFORMANCE_MODE_NONE;
	}

	public boolean isOffloadedPlayback() {
		return false;
	}

	public static int getNativeOutputSampleRate(int streamType) {
		return AudioManager.nativeOutputRate();
	}

	public int getAudioSessionId() {
		return mSessionId;
	}

	public boolean getTimestamp(AudioTimestamp timestamp) {
		if (timestamp == null) {
			throw new IllegalArgumentException();
		}
		synchronized (mPlayStateLock) {
			if (mTrack == 0 || mNativeState == NATIVE_STOPPED || mNativeState == NATIVE_FLUSHED)
				return false;
			long[] heard = new long[2];
			// a frame before the base was written before the last stop
			if (!native_timestamp(mTrack, heard) || heard[0] < mBase)
				return false;
			long frame = heard[0] - mBase;
			long time = heard[1];
			// neither goes back when the output's queue grew
			if (mPreviousTimestampValid) {
				frame = Math.max(frame, mPreviousTimestampFrame);
				time = Math.max(time, mPreviousTimestampTime);
			}
			mPreviousTimestampValid = true;
			mPreviousTimestampFrame = frame;
			mPreviousTimestampTime = time;
			timestamp.framePosition = frame;
			timestamp.nanoTime = time;
			return true;
		}
	}

	public void setPlaybackPositionUpdateListener(OnPlaybackPositionUpdateListener listener) {
		setPlaybackPositionUpdateListener(listener, null);
	}

	public void setPlaybackPositionUpdateListener(OnPlaybackPositionUpdateListener listener, Handler handler) {
		synchronized (mPlayStateLock) {
			unschedule();
			// what came due with nobody listening is lost
			takeDueEvents();
			mEvents = null;
			Looper looper = handler != null ? handler.getLooper() : mInitializationLooper;
			if (listener != null && looper != null) {
				mEvents = new Events(this, listener, new Handler(looper));
				schedule(0);
			}
		}
	}

	public interface OnPlaybackPositionUpdateListener {
		void onMarkerReached(AudioTrack track);

		void onPeriodicNotification(AudioTrack track);
	}

	/**
	 * Looks at the head on the listener's looper when the next event should be due. The looper's
	 * queue holds it, so it must lead to the track and to the listener weakly only.
	 */
	private static final class EventCheck implements Runnable {
		private final WeakReference<AudioTrack> track;

		EventCheck(AudioTrack track) {
			this.track = new WeakReference<>(track);
		}

		@Override
		public void run() {
			AudioTrack track = this.track.get();
			if (track != null)
				track.checkEvents(this);
		}
	}

	private static final class Events {
		final OnPlaybackPositionUpdateListener listener;
		final Handler handler;
		final EventCheck check;

		Events(AudioTrack track, OnPlaybackPositionUpdateListener listener, Handler handler) {
			this.listener = listener;
			this.handler = handler;
			check = new EventCheck(track);
		}
	}

	/** Under mPlayStateLock. */
	private void schedule(long delayMs) {
		if (mEvents == null || mTrack == 0 || mNativeState != NATIVE_ACTIVE)
			return;
		mEvents.handler.removeCallbacks(mEvents.check);
		mEvents.handler.postDelayed(mEvents.check, delayMs);
	}

	/** Under mPlayStateLock. */
	private void unschedule() {
		if (mEvents != null)
			mEvents.handler.removeCallbacks(mEvents.check);
	}

	/** Under mPlayStateLock: how many periods passed, or ~that when the marker was passed too. */
	private int takeDueEvents() {
		if (mTrack == 0 || mNativeState != NATIVE_ACTIVE)
			return 0;
		int position = head();
		int periods = 0;
		if (mUpdatePeriod > 0 && position - mNewPosition >= 0) {
			periods = (position - mNewPosition) / mUpdatePeriod + 1;
			mNewPosition += mUpdatePeriod * periods;
		}
		if (mMarkerPosition != 0 && !mMarkerReached && position - mMarkerPosition >= 0) {
			mMarkerReached = true;
			return ~periods;
		}
		return periods;
	}

	private void checkEvents(EventCheck check) {
		OnPlaybackPositionUpdateListener listener;
		int due;
		synchronized (mPlayStateLock) {
			if (mEvents == null || mEvents.check != check)
				return;
			listener = mEvents.listener;
			due = takeDueEvents();
			long frames = framesToNextEvent();
			if (frames >= 0) {
				// early by half the estimate, as processAudioBuffer: the output's pace isn't constant
				long ms = frames * 1000 / mSampleRate;
				schedule(ms - Math.min(ms / 2, 500) + 10);
			}
		}
		if (due < 0)
			listener.onMarkerReached(this);
		for (int periods = due < 0 ? ~due : due; periods > 0; periods--)
			listener.onPeriodicNotification(this);
	}

	/** Under mPlayStateLock: -1 when none is to come. */
	private int framesToNextEvent() {
		if (mTrack == 0 || mNativeState != NATIVE_ACTIVE)
			return -1;
		int position = head();
		int frames = -1;
		if (mMarkerPosition != 0 && !mMarkerReached)
			frames = Math.max(0, mMarkerPosition - position);
		if (mUpdatePeriod > 0) {
			int toPeriod = Math.max(0, mNewPosition - position);
			frames = frames < 0 ? toPeriod : Math.min(frames, toPeriod);
		}
		return frames;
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
		float left = clampGainOrLevel(leftGain);
		float right = clampGainOrLevel(rightGain);
		synchronized (mPlayStateLock) {
			if (mTrack == 0)
				return ERROR_INVALID_OPERATION;
			native_volume(mTrack, left, right);
			return SUCCESS;
		}
	}

	public int setVolume(float gain) {
		return setStereoVolume(gain, gain);
	}

	public int setNotificationMarkerPosition(int markerInFrames) {
		synchronized (mPlayStateLock) {
			if (mTrack == 0)
				return ERROR_INVALID_OPERATION;
			mMarkerPosition = markerInFrames;
			mMarkerReached = false;
			schedule(0);
			return SUCCESS;
		}
	}

	public int setPositionNotificationPeriod(int periodInFrames) {
		synchronized (mPlayStateLock) {
			if (mTrack == 0)
				return ERROR_INVALID_OPERATION;
			mNewPosition = head() + periodInFrames;
			mUpdatePeriod = periodInFrames;
			schedule(0);
			return SUCCESS;
		}
	}

	public int setPlaybackHeadPosition(int positionInFrames) {
		synchronized (mPlayStateLock) {
			if (mDataLoadMode == MODE_STREAM || mTrack == 0 || mPlayState == PLAYSTATE_PLAYING)
				return ERROR_INVALID_OPERATION;
			if (!native_set_position(mTrack, positionInFrames))
				return ERROR_BAD_VALUE;
			mNewPosition = head() + mUpdatePeriod;
			return SUCCESS;
		}
	}

	public int setLoopPoints(int startInFrames, int endInFrames, int loopCount) {
		synchronized (mPlayStateLock) {
			if (mDataLoadMode == MODE_STREAM || mTrack == 0 || mPlayState == PLAYSTATE_PLAYING)
				return ERROR_INVALID_OPERATION;
			if (!native_set_loop(mTrack, startInFrames, endInFrames, loopCount))
				return ERROR_BAD_VALUE;
			mNewPosition = head() + mUpdatePeriod;
			return SUCCESS;
		}
	}

	public int reloadStaticData() {
		synchronized (mPlayStateLock) {
			if (mDataLoadMode == MODE_STREAM || mState != STATE_INITIALIZED || mNativeState == NATIVE_ACTIVE)
				return ERROR_INVALID_OPERATION;
			native_set_position(mTrack, 0);
			mBase = native_played(mTrack);
			mPreviousTimestampValid = false;
			mNewPosition = mUpdatePeriod;
			return SUCCESS;
		}
	}

	@Deprecated
	protected void setState(int state) {
		mState = state;
	}

	public void play() throws IllegalStateException {
		synchronized (mPlayStateLock) {
			if (mState != STATE_INITIALIZED || mTrack == 0)
				throw new IllegalStateException("play() called on uninitialized AudioTrack.");
			if (mNativeState != NATIVE_ACTIVE) {
				if (mNativeState != NATIVE_PAUSED) {
					mBase = native_played(mTrack);
					mPreviousTimestampValid = false;
					mMarkerReached = false;
				}
				mNativeState = NATIVE_ACTIVE;
				mNewPosition = head() + mUpdatePeriod;
				native_start(mTrack);
			}
			mPlayState = PLAYSTATE_PLAYING;
			schedule(0);
		}
	}

	public void stop() throws IllegalStateException {
		synchronized (mPlayStateLock) {
			if (mState != STATE_INITIALIZED || mTrack == 0)
				throw new IllegalStateException("stop() called on uninitialized AudioTrack.");
			if (mNativeState == NATIVE_ACTIVE || mNativeState == NATIVE_PAUSED) {
				native_stop(mTrack);
				mNativeState = NATIVE_STOPPED;
			}
			mPlayState = PLAYSTATE_STOPPED;
			unschedule();
		}
	}

	public void pause() throws IllegalStateException {
		synchronized (mPlayStateLock) {
			if (mState != STATE_INITIALIZED || mTrack == 0)
				throw new IllegalStateException("pause() called on uninitialized AudioTrack.");
			if (mNativeState == NATIVE_ACTIVE) {
				native_pause(mTrack);
				mNativeState = NATIVE_PAUSED;
			}
			mPlayState = PLAYSTATE_PAUSED;
		}
	}

	public void flush() {
		synchronized (mPlayStateLock) {
			if (mState != STATE_INITIALIZED || mTrack == 0 || mDataLoadMode == MODE_STATIC || mNativeState == NATIVE_ACTIVE)
				return;
			native_flush(mTrack);
			mNativeState = NATIVE_FLUSHED;
			mMarkerPosition = 0;
			mMarkerReached = false;
			mUpdatePeriod = 0;
		}
	}

	/* Copyright (C) 2008 The Android Open Source Project */
	public int write(byte[] audioData, int offsetInBytes, int sizeInBytes) {
		return write(audioData, offsetInBytes, sizeInBytes, WRITE_BLOCKING);
	}

	public int write(byte[] audioData, int offsetInBytes, int sizeInBytes,
			int writeMode) {
		if (mState == STATE_UNINITIALIZED || mAudioFormat == AudioFormat.ENCODING_PCM_FLOAT) {
			return ERROR_INVALID_OPERATION;
		}

		if ((writeMode != WRITE_BLOCKING) && (writeMode != WRITE_NON_BLOCKING)) {
			Log.e(TAG, "AudioTrack.write() called with invalid blocking mode");
			return ERROR_BAD_VALUE;
		}

		if ( (audioData == null) || (offsetInBytes < 0 ) || (sizeInBytes < 0)
				|| (offsetInBytes + sizeInBytes < 0)    // detect integer overflow
				|| (offsetInBytes + sizeInBytes > audioData.length)) {
			return ERROR_BAD_VALUE;
		}

		long track = hold();
		if (track == 0)
			return ERROR_INVALID_OPERATION;
		return written(track, native_write_byte(track, audioData, offsetInBytes, sizeInBytes, mChannelCount, mAudioFormat,
				writeMode == WRITE_BLOCKING, mDataLoadMode == MODE_STATIC));
	}

	public int write(short[] audioData, int offsetInShorts, int sizeInShorts) {
		return write(audioData, offsetInShorts, sizeInShorts, WRITE_BLOCKING);
	}

	public int write(short[] audioData, int offsetInShorts, int sizeInShorts,
			int writeMode) {
		if (mState == STATE_UNINITIALIZED || mAudioFormat == AudioFormat.ENCODING_PCM_FLOAT) {
			return ERROR_INVALID_OPERATION;
		}

		if ((writeMode != WRITE_BLOCKING) && (writeMode != WRITE_NON_BLOCKING)) {
			Log.e(TAG, "AudioTrack.write() called with invalid blocking mode");
			return ERROR_BAD_VALUE;
		}

		if ( (audioData == null) || (offsetInShorts < 0 ) || (sizeInShorts < 0)
				|| (offsetInShorts + sizeInShorts < 0)  // detect integer overflow
				|| (offsetInShorts + sizeInShorts > audioData.length)) {
			return ERROR_BAD_VALUE;
		}

		long track = hold();
		if (track == 0)
			return ERROR_INVALID_OPERATION;
		return written(track, native_write_short(track, audioData, offsetInShorts, sizeInShorts, mChannelCount, mAudioFormat,
				writeMode == WRITE_BLOCKING, mDataLoadMode == MODE_STATIC));
	}

	public int write(float[] audioData, int offsetInFloats, int sizeInFloats,
			int writeMode) {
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

		if ( (audioData == null) || (offsetInFloats < 0 ) || (sizeInFloats < 0)
				|| (offsetInFloats + sizeInFloats < 0)  // detect integer overflow
				|| (offsetInFloats + sizeInFloats > audioData.length)) {
			Log.e(TAG, "AudioTrack.write() called with invalid array, offset, or size");
			return ERROR_BAD_VALUE;
		}

		long track = hold();
		if (track == 0)
			return ERROR_INVALID_OPERATION;
		return written(track, native_write_float(track, audioData, offsetInFloats, sizeInFloats, mChannelCount, mAudioFormat,
				writeMode == WRITE_BLOCKING, mDataLoadMode == MODE_STATIC));
	}

	public int write(ByteBuffer audioData, int sizeInBytes,
			int writeMode) {
		if (mState == STATE_UNINITIALIZED) {
			Log.e(TAG, "AudioTrack.write() called in invalid state STATE_UNINITIALIZED");
			return ERROR_INVALID_OPERATION;
		}

		if ((writeMode != WRITE_BLOCKING) && (writeMode != WRITE_NON_BLOCKING)) {
			Log.e(TAG, "AudioTrack.write() called with invalid blocking mode");
			return ERROR_BAD_VALUE;
		}

		if ( (audioData == null) || (sizeInBytes < 0) || (sizeInBytes > audioData.remaining())) {
			Log.e(TAG, "AudioTrack.write() called with invalid size (" + sizeInBytes + ") value");
			return ERROR_BAD_VALUE;
		}

		long track = hold();
		if (track == 0)
			return ERROR_INVALID_OPERATION;
		int ret;
		if (audioData.isDirect()) {
			ret = native_write_direct(track, audioData, audioData.position(), sizeInBytes, mChannelCount, mAudioFormat,
					writeMode == WRITE_BLOCKING, mDataLoadMode == MODE_STATIC);
		} else {
			ret = native_write_byte(track, NioUtils.unsafeArray(audioData),
					NioUtils.unsafeArrayOffset(audioData) + audioData.position(), sizeInBytes, mChannelCount, mAudioFormat,
					writeMode == WRITE_BLOCKING, mDataLoadMode == MODE_STATIC);
		}
		written(track, ret);

		if (ret > 0) {
			audioData.position(audioData.position() + ret);
		}

		return ret;
	}

	public int write(ByteBuffer audioData, int sizeInBytes,
			int writeMode, long timestamp) {
		if (mState == STATE_UNINITIALIZED) {
			Log.e(TAG, "AudioTrack.write() called in invalid state STATE_UNINITIALIZED");
			return ERROR_INVALID_OPERATION;
		}

		if ((writeMode != WRITE_BLOCKING) && (writeMode != WRITE_NON_BLOCKING)) {
			Log.e(TAG, "AudioTrack.write() called with invalid blocking mode");
			return ERROR_BAD_VALUE;
		}

		if (mDataLoadMode != MODE_STREAM) {
			Log.e(TAG, "AudioTrack.write() with timestamp called for non-streaming mode track");
			return ERROR_INVALID_OPERATION;
		}

		// a FLAG_HW_AV_SYNC track, which would use the timestamp, is never initialized
		return write(audioData, sizeInBytes, writeMode);
	}

	/** There are no effects to attach; 0 detaches the one there isn't. */
	public int attachAuxEffect(int effectId) {
		if (mState == STATE_UNINITIALIZED) {
			return ERROR_INVALID_OPERATION;
		}
		return effectId == 0 ? SUCCESS : ERROR;
	}

	public int setAuxEffectSendLevel(float level) {
		if (mState == STATE_UNINITIALIZED) {
			return ERROR_INVALID_OPERATION;
		}
		clampGainOrLevel(level);
		return SUCCESS;
	}

	private static native long native_open(int rate, int channels, int encoding, int frames, boolean isStatic);
	private static native void native_hold(long track);
	private static native void native_drop(long track);
	private static native void native_release(long track);
	private static native void native_start(long track);
	private static native void native_pause(long track);
	private static native void native_stop(long track);
	private static native void native_flush(long track);
	private static native long native_played(long track);
	private static native int native_frames(long track);
	private static native boolean native_timestamp(long track, long[] frameAndTime);
	private static native void native_volume(long track, float left, float right);
	private static native int native_position(long track);
	private static native boolean native_set_position(long track, int position);
	private static native boolean native_set_loop(long track, int start, int end, int count);
	private static native int native_write_byte(long track, byte[] data, int offset, int size, int channels, int encoding,
	                                            boolean blocking, boolean isStatic);
	private static native int native_write_short(long track, short[] data, int offset, int size, int channels, int encoding,
	                                             boolean blocking, boolean isStatic);
	private static native int native_write_float(long track, float[] data, int offset, int size, int channels, int encoding,
	                                             boolean blocking, boolean isStatic);
	private static native int native_write_direct(long track, ByteBuffer data, int offset, int size, int channels, int encoding,
	                                              boolean blocking, boolean isStatic);
}

/*
 * Portions Copyright (C) 2007 The Android Open Source Project, from frameworks/base
 * media/java/android/media/MediaRecorder.java at android-security-10.0.0_r75, Apache License 2.0;
 * see doc/AOSP.md.
 */
package android.media;

import android.content.Context;

public class MediaRecorder {
	public class AudioEncoder {
		public static final int AAC = 3;
		public static final int OPUS = 7;
		public static final int VORBIS = 7;
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	public final class AudioSource {
		/** @hide */
		public final static int AUDIO_SOURCE_INVALID = -1;
		public static final int DEFAULT = 0;
		public static final int MIC = 1;
		public static final int VOICE_UPLINK = 2;
		public static final int VOICE_DOWNLINK = 3;
		public static final int VOICE_CALL = 4;
		public static final int CAMCORDER = 5;
		public static final int VOICE_RECOGNITION = 6;
		public static final int VOICE_COMMUNICATION = 7;
		/** @hide */
		public static final int REMOTE_SUBMIX = 8;
		public static final int UNPROCESSED = 9;
		public static final int VOICE_PERFORMANCE = 10;
		/** @hide */
		public static final int ECHO_REFERENCE = 1997;
		/** @hide */
		public static final int RADIO_TUNER = 1998;
		/** @hide */
		public static final int HOTWORD = 1999;
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	/** @hide */
	public static final int getAudioSourceMax() {
		return AudioSource.VOICE_PERFORMANCE;
	}

	public class MetricsConstants {}
	public class OutputFormat {
		public static final int AAC_ADTS = 6;
		public static final int DEFAULT = 0;
		public static final int OGG = 11;
	}
	public class VideoEncoder {}
	public class VideoSource {}

	public interface OnErrorListener {}
	public interface OnInfoListener {}

	public MediaRecorder() {}
	public MediaRecorder(Context context) {}

	private int audioSource;
	private int outputFormat;
	private int audioEncoder;

	public void setAudioSource(int audioSource) {
		this.audioSource = audioSource;
	}

	public void setOutputFormat(int outputFormat) {
		this.outputFormat = outputFormat;
	}

	public void setAudioEncoder(int audioEncoder) {
		this.audioEncoder = audioEncoder;
	}

	public int getMaxAmplitude() {
		return 0;
	}

	public void setAudioEncodingBitRate(int audioEncodingBitrate) {}
	public void setAudioSamplingRate(int setAudioSamplingRate) {}
	public void setOutputFile(String filePath) {}
	public void prepare() {}
	public void start() {}
	public void stop() {}
	public void reset() {
		audioSource = 0;
		outputFormat = 0;
		audioEncoder = 0;
	}
	public void resume() {}
	public void pause() {}
	public void release() {}
}

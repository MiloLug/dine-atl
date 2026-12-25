/*
 * Portions Copyright (C) 2007 The Android Open Source Project, from
 * media/java/android/media/MediaRecorder.java
 * at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md.
 */
package android.media;

import android.content.Context;
import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;

/** Takes an app's calls and writes no file: there is no encoder. */
public class MediaRecorder {
	/* Copyright (C) 2007 The Android Open Source Project */
	public final class AudioSource {
		private AudioSource() {
		}

		public static final int AUDIO_SOURCE_INVALID = -1;
		public static final int DEFAULT = 0;
		public static final int MIC = 1;
		public static final int VOICE_UPLINK = 2;
		public static final int VOICE_DOWNLINK = 3;
		public static final int VOICE_CALL = 4;
		public static final int CAMCORDER = 5;
		public static final int VOICE_RECOGNITION = 6;
		public static final int VOICE_COMMUNICATION = 7;
		public static final int REMOTE_SUBMIX = 8;
		public static final int UNPROCESSED = 9;
		public static final int VOICE_PERFORMANCE = 10;
		public static final int ECHO_REFERENCE = 1997;
		public static final int RADIO_TUNER = 1998;
		public static final int HOTWORD = 1999;
	}

	public final class OutputFormat {
		private OutputFormat() {
		}

		public static final int DEFAULT = 0;
		public static final int THREE_GPP = 1;
		public static final int MPEG_4 = 2;
		public static final int RAW_AMR = 3;
		public static final int AMR_NB = 3;
		public static final int AMR_WB = 4;
		public static final int AAC_ADIF = 5;
		public static final int AAC_ADTS = 6;
		public static final int OUTPUT_FORMAT_RTP_AVP = 7;
		public static final int MPEG_2_TS = 8;
		public static final int WEBM = 9;
		public static final int HEIF = 10;
		public static final int OGG = 11;
	}

	public final class AudioEncoder {
		private AudioEncoder() {
		}

		public static final int DEFAULT = 0;
		public static final int AMR_NB = 1;
		public static final int AMR_WB = 2;
		public static final int AAC = 3;
		public static final int HE_AAC = 4;
		public static final int AAC_ELD = 5;
		public static final int VORBIS = 6;
		public static final int OPUS = 7;
	}

	public final class VideoEncoder {
		private VideoEncoder() {
		}

		public static final int DEFAULT = 0;
		public static final int H263 = 1;
		public static final int H264 = 2;
		public static final int MPEG_4_SP = 3;
		public static final int VP8 = 4;
		public static final int HEVC = 5;
	}

	public final class VideoSource {
		private VideoSource() {
		}

		public static final int DEFAULT = 0;
		public static final int CAMERA = 1;
		public static final int SURFACE = 2;
	}

	public static final class MetricsConstants {
		private MetricsConstants() {
		}

		public static final String AUDIO_BITRATE = "android.media.mediarecorder.audio-bitrate";
		public static final String AUDIO_CHANNELS = "android.media.mediarecorder.audio-channels";
		public static final String AUDIO_SAMPLERATE = "android.media.mediarecorder.audio-samplerate";
		public static final String AUDIO_TIMESCALE = "android.media.mediarecorder.audio-timescale";
		public static final String CAPTURE_FPS = "android.media.mediarecorder.capture-fps";
		public static final String CAPTURE_FPS_ENABLE = "android.media.mediarecorder.capture-fpsenable";
		public static final String FRAMERATE = "android.media.mediarecorder.frame-rate";
		public static final String HEIGHT = "android.media.mediarecorder.height";
		public static final String MOVIE_TIMESCALE = "android.media.mediarecorder.movie-timescale";
		public static final String ROTATION = "android.media.mediarecorder.rotation";
		public static final String VIDEO_BITRATE = "android.media.mediarecorder.video-bitrate";
		public static final String VIDEO_IFRAME_INTERVAL = "android.media.mediarecorder.video-iframe-interval";
		public static final String VIDEO_LEVEL = "android.media.mediarecorder.video-encoder-level";
		public static final String VIDEO_PROFILE = "android.media.mediarecorder.video-encoder-profile";
		public static final String VIDEO_TIMESCALE = "android.media.mediarecorder.video-timescale";
		public static final String WIDTH = "android.media.mediarecorder.width";
	}

	public interface OnErrorListener {
		void onError(MediaRecorder mr, int what, int extra);
	}

	public interface OnInfoListener {
		void onInfo(MediaRecorder mr, int what, int extra);
	}

	public static final int MEDIA_RECORDER_ERROR_UNKNOWN = 1;
	public static final int MEDIA_ERROR_SERVER_DIED = 100;
	public static final int MEDIA_RECORDER_INFO_UNKNOWN = 1;
	public static final int MEDIA_RECORDER_INFO_MAX_DURATION_REACHED = 800;
	public static final int MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED = 801;
	public static final int MEDIA_RECORDER_INFO_MAX_FILESIZE_APPROACHING = 802;
	public static final int MEDIA_RECORDER_INFO_NEXT_OUTPUT_FILE_STARTED = 803;

	public static final int getAudioSourceMax() {
		return AudioSource.VOICE_PERFORMANCE;
	}

	public MediaRecorder() {
	}

	public MediaRecorder(Context context) {
	}

	public void setAudioSource(int audioSource) {
	}

	public void setOutputFormat(int outputFormat) {
	}

	public void setAudioEncoder(int audioEncoder) {
	}

	public void setAudioSamplingRate(int samplingRate) {
	}

	public void setAudioChannels(int numChannels) {
	}

	public void setAudioEncodingBitRate(int bitRate) {
	}

	public void setMaxDuration(int maxDurationMs) {
	}

	public void setMaxFileSize(long maxFilesizeBytes) {
	}

	public void setOutputFile(FileDescriptor fd) {
	}

	public void setOutputFile(File file) {
	}

	public void setOutputFile(String path) {
	}

	public void setOnErrorListener(OnErrorListener l) {
	}

	public void setOnInfoListener(OnInfoListener listener) {
	}

	public void prepare() throws IOException {
	}

	public void start() {
	}

	public void stop() {
	}

	public void pause() {
	}

	public void resume() {
	}

	public void reset() {
	}

	public void release() {
	}

	public int getMaxAmplitude() {
		return 0;
	}
}

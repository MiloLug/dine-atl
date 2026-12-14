/*
 * Copyright (C) 2014 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * From media/java/android/media/AudioAttributes.java at android-security-10.0.0_r75, modified
 * for ATL: no parceling, proto dumps, tags or bundles; legacy stream types map
 * without audio product strategies, as on a device that has none.
 */
package android.media;

import android.annotation.NonNull;
import android.util.Log;
import java.util.Objects;

public final class AudioAttributes {
	private final static String TAG = "AudioAttributes";

	public final static int CONTENT_TYPE_UNKNOWN = 0;
	public final static int CONTENT_TYPE_SPEECH = 1;
	public final static int CONTENT_TYPE_MUSIC = 2;
	public final static int CONTENT_TYPE_MOVIE = 3;
	public final static int CONTENT_TYPE_SONIFICATION = 4;
	public final static int USAGE_UNKNOWN = 0;
	public final static int USAGE_MEDIA = 1;
	public final static int USAGE_VOICE_COMMUNICATION = 2;
	public final static int USAGE_VOICE_COMMUNICATION_SIGNALLING = 3;
	public final static int USAGE_ALARM = 4;
	public final static int USAGE_NOTIFICATION = 5;
	public final static int USAGE_NOTIFICATION_RINGTONE = 6;
	public final static int USAGE_NOTIFICATION_COMMUNICATION_REQUEST = 7;
	public final static int USAGE_NOTIFICATION_COMMUNICATION_INSTANT = 8;
	public final static int USAGE_NOTIFICATION_COMMUNICATION_DELAYED = 9;
	public final static int USAGE_NOTIFICATION_EVENT = 10;
	public final static int USAGE_ASSISTANCE_ACCESSIBILITY = 11;
	public final static int USAGE_ASSISTANCE_NAVIGATION_GUIDANCE = 12;
	public final static int USAGE_ASSISTANCE_SONIFICATION = 13;
	public final static int USAGE_GAME = 14;
	/** @hide */
	public final static int USAGE_VIRTUAL_SOURCE = 15;
	public final static int USAGE_ASSISTANT = 16;

	public final static int FLAG_AUDIBILITY_ENFORCED = 0x1 << 0;
	/** @hide */
	public final static int FLAG_SECURE = 0x1 << 1;
	/** @hide */
	public final static int FLAG_SCO = 0x1 << 2;
	/** @hide */
	public final static int FLAG_BEACON = 0x1 << 3;
	public final static int FLAG_HW_AV_SYNC = 0x1 << 4;
	/** @hide */
	public final static int FLAG_HW_HOTWORD = 0x1 << 5;
	/** @hide */
	public final static int FLAG_BYPASS_INTERRUPTION_POLICY = 0x1 << 6;
	/** @hide */
	public final static int FLAG_BYPASS_MUTE = 0x1 << 7;
	public final static int FLAG_LOW_LATENCY = 0x1 << 8;
	/** @hide */
	public final static int FLAG_DEEP_BUFFER = 0x1 << 9;
	/** @hide */
	public static final int FLAG_NO_MEDIA_PROJECTION = 0x1 << 10;
	/** @hide */
	public static final int FLAG_MUTE_HAPTIC = 0x1 << 11;
	/** @hide */
	public static final int FLAG_NO_SYSTEM_CAPTURE = 0x1 << 12;

	// FLAG_MUTE_HAPTIC is a flag bit, yet known as a boolean outside of AudioAttributes
	private static final int FLAG_ALL = FLAG_AUDIBILITY_ENFORCED | FLAG_SECURE | FLAG_SCO
	                                  | FLAG_BEACON | FLAG_HW_AV_SYNC | FLAG_HW_HOTWORD | FLAG_BYPASS_INTERRUPTION_POLICY
	                                  | FLAG_BYPASS_MUTE | FLAG_LOW_LATENCY | FLAG_DEEP_BUFFER | FLAG_NO_MEDIA_PROJECTION
	                                  | FLAG_NO_SYSTEM_CAPTURE;
	private final static int FLAG_ALL_PUBLIC = FLAG_AUDIBILITY_ENFORCED | FLAG_HW_AV_SYNC | FLAG_LOW_LATENCY;

	public static final int ALLOW_CAPTURE_BY_ALL = 1;
	public static final int ALLOW_CAPTURE_BY_SYSTEM = 2;
	public static final int ALLOW_CAPTURE_BY_NONE = 3;

	private int mUsage = USAGE_UNKNOWN;
	private int mContentType = CONTENT_TYPE_UNKNOWN;
	private int mSource = MediaRecorder.AudioSource.AUDIO_SOURCE_INVALID;
	private int mFlags = 0x0;

	private AudioAttributes() {
	}

	/** @hide */
	public int getCapturePreset() {
		return mSource;
	}

	public int getContentType() {
		return mContentType;
	}

	public int getUsage() {
		return mUsage;
	}

	public int getFlags() {
		return (mFlags & (FLAG_ALL_PUBLIC));
	}

	/** @hide */
	public int getAllFlags() {
		return (mFlags & FLAG_ALL);
	}

	/** @hide */
	public boolean areHapticChannelsMuted() {
		return (mFlags & FLAG_MUTE_HAPTIC) != 0;
	}

	public int getAllowedCapturePolicy() {
		if ((mFlags & FLAG_NO_SYSTEM_CAPTURE) == FLAG_NO_SYSTEM_CAPTURE) {
			return ALLOW_CAPTURE_BY_NONE;
		}
		if ((mFlags & FLAG_NO_MEDIA_PROJECTION) == FLAG_NO_MEDIA_PROJECTION) {
			return ALLOW_CAPTURE_BY_SYSTEM;
		}
		return ALLOW_CAPTURE_BY_ALL;
	}

	public static class Builder {
		private int mUsage = USAGE_UNKNOWN;
		private int mContentType = CONTENT_TYPE_UNKNOWN;
		private int mSource = MediaRecorder.AudioSource.AUDIO_SOURCE_INVALID;
		private int mFlags = 0x0;
		private boolean mMuteHapticChannels = true;

		public Builder() {
		}

		public Builder(AudioAttributes aa) {
			mUsage = aa.mUsage;
			mContentType = aa.mContentType;
			mSource = aa.mSource;
			mFlags = aa.getAllFlags();
			mMuteHapticChannels = aa.areHapticChannelsMuted();
		}

		public AudioAttributes build() {
			AudioAttributes aa = new AudioAttributes();
			aa.mContentType = mContentType;
			aa.mUsage = mUsage;
			aa.mSource = mSource;
			aa.mFlags = mFlags;
			if (mMuteHapticChannels) {
				aa.mFlags |= FLAG_MUTE_HAPTIC;
			}
			return aa;
		}

		public Builder setUsage(int usage) {
			switch (usage) {
				case USAGE_UNKNOWN:
				case USAGE_MEDIA:
				case USAGE_VOICE_COMMUNICATION:
				case USAGE_VOICE_COMMUNICATION_SIGNALLING:
				case USAGE_ALARM:
				case USAGE_NOTIFICATION:
				case USAGE_NOTIFICATION_RINGTONE:
				case USAGE_NOTIFICATION_COMMUNICATION_REQUEST:
				case USAGE_NOTIFICATION_COMMUNICATION_INSTANT:
				case USAGE_NOTIFICATION_COMMUNICATION_DELAYED:
				case USAGE_NOTIFICATION_EVENT:
				case USAGE_ASSISTANCE_ACCESSIBILITY:
				case USAGE_ASSISTANCE_NAVIGATION_GUIDANCE:
				case USAGE_ASSISTANCE_SONIFICATION:
				case USAGE_GAME:
				case USAGE_VIRTUAL_SOURCE:
				case USAGE_ASSISTANT:
					mUsage = usage;
					break;
				default:
					mUsage = USAGE_UNKNOWN;
			}
			return this;
		}

		public Builder setContentType(int contentType) {
			switch (contentType) {
				case CONTENT_TYPE_UNKNOWN:
				case CONTENT_TYPE_MOVIE:
				case CONTENT_TYPE_MUSIC:
				case CONTENT_TYPE_SONIFICATION:
				case CONTENT_TYPE_SPEECH:
					mContentType = contentType;
					break;
				default:
					mContentType = CONTENT_TYPE_UNKNOWN;
			}
			return this;
		}

		public Builder setFlags(int flags) {
			flags &= AudioAttributes.FLAG_ALL;
			mFlags |= flags;
			return this;
		}

		public @NonNull Builder setAllowedCapturePolicy(int capturePolicy) {
			mFlags = capturePolicyToFlags(capturePolicy, mFlags);
			return this;
		}

		/** @hide */
		public Builder replaceFlags(int flags) {
			mFlags = flags & AudioAttributes.FLAG_ALL;
			return this;
		}

		public Builder setLegacyStreamType(int streamType) {
			if (streamType == AudioManager.STREAM_ACCESSIBILITY) {
				throw new IllegalArgumentException("STREAM_ACCESSIBILITY is not a legacy stream "
				                                   + "type that was used for audio playback");
			}
			setInternalLegacyStreamType(streamType);
			return this;
		}

		/** @hide */
		public Builder setInternalLegacyStreamType(int streamType) {
			mContentType = CONTENT_TYPE_UNKNOWN;
			mUsage = USAGE_UNKNOWN;
			switch (streamType) {
				case AudioManager.STREAM_VOICE_CALL:
					mContentType = CONTENT_TYPE_SPEECH;
					break;
				case AudioManager.STREAM_SYSTEM_ENFORCED:
					mFlags |= FLAG_AUDIBILITY_ENFORCED;
					// intended fall through, attributes in common with STREAM_SYSTEM
				case AudioManager.STREAM_SYSTEM:
					mContentType = CONTENT_TYPE_SONIFICATION;
					break;
				case AudioManager.STREAM_RING:
					mContentType = CONTENT_TYPE_SONIFICATION;
					break;
				case AudioManager.STREAM_MUSIC:
					mContentType = CONTENT_TYPE_MUSIC;
					break;
				case AudioManager.STREAM_ALARM:
					mContentType = CONTENT_TYPE_SONIFICATION;
					break;
				case AudioManager.STREAM_NOTIFICATION:
					mContentType = CONTENT_TYPE_SONIFICATION;
					break;
				case AudioManager.STREAM_BLUETOOTH_SCO:
					mContentType = CONTENT_TYPE_SPEECH;
					mFlags |= FLAG_SCO;
					break;
				case AudioManager.STREAM_DTMF:
					mContentType = CONTENT_TYPE_SONIFICATION;
					break;
				case AudioManager.STREAM_TTS:
					mContentType = CONTENT_TYPE_SONIFICATION;
					mFlags |= FLAG_BEACON;
					break;
				case AudioManager.STREAM_ACCESSIBILITY:
					mContentType = CONTENT_TYPE_SPEECH;
					break;
				default:
					Log.e(TAG, "Invalid stream type " + streamType + " for AudioAttributes");
			}
			mUsage = usageForStreamType(streamType);
			return this;
		}

		/** @hide */
		public @NonNull Builder setHapticChannelsMuted(boolean muted) {
			mMuteHapticChannels = muted;
			return this;
		}

		/** @hide */
		public Builder setCapturePreset(int preset) {
			switch (preset) {
				case MediaRecorder.AudioSource.DEFAULT:
				case MediaRecorder.AudioSource.MIC:
				case MediaRecorder.AudioSource.CAMCORDER:
				case MediaRecorder.AudioSource.VOICE_RECOGNITION:
				case MediaRecorder.AudioSource.VOICE_COMMUNICATION:
				case MediaRecorder.AudioSource.UNPROCESSED:
				case MediaRecorder.AudioSource.VOICE_PERFORMANCE:
					mSource = preset;
					break;
				default:
					Log.e(TAG, "Invalid capture preset " + preset + " for AudioAttributes");
			}
			return this;
		}

		/** @hide */
		public Builder setInternalCapturePreset(int preset) {
			if ((preset == MediaRecorder.AudioSource.HOTWORD) || (preset == MediaRecorder.AudioSource.REMOTE_SUBMIX) || (preset == MediaRecorder.AudioSource.RADIO_TUNER) || (preset == MediaRecorder.AudioSource.VOICE_DOWNLINK) || (preset == MediaRecorder.AudioSource.VOICE_UPLINK) || (preset == MediaRecorder.AudioSource.VOICE_CALL) || (preset == MediaRecorder.AudioSource.ECHO_REFERENCE)) {
				mSource = preset;
			} else {
				setCapturePreset(preset);
			}
			return this;
		}
	}

	@Override
	public boolean equals(Object o) {
		if (this == o)
			return true;
		if (o == null || getClass() != o.getClass())
			return false;
		AudioAttributes that = (AudioAttributes)o;
		return ((mContentType == that.mContentType)
		        && (mFlags == that.mFlags)
		        && (mSource == that.mSource)
		        && (mUsage == that.mUsage));
	}

	@Override
	public int hashCode() {
		return Objects.hash(mContentType, mFlags, mSource, mUsage);
	}

	@Override
	public String toString() {
		return new String("AudioAttributes:"
		                  + " usage=" + usageToString()
		                  + " content=" + contentTypeToString()
		                  + " flags=0x" + Integer.toHexString(mFlags).toUpperCase());
	}

	/** @hide */
	public String usageToString() {
		return usageToString(mUsage);
	}

	/** @hide */
	public static String usageToString(int usage) {
		switch (usage) {
			case USAGE_UNKNOWN:
				return new String("USAGE_UNKNOWN");
			case USAGE_MEDIA:
				return new String("USAGE_MEDIA");
			case USAGE_VOICE_COMMUNICATION:
				return new String("USAGE_VOICE_COMMUNICATION");
			case USAGE_VOICE_COMMUNICATION_SIGNALLING:
				return new String("USAGE_VOICE_COMMUNICATION_SIGNALLING");
			case USAGE_ALARM:
				return new String("USAGE_ALARM");
			case USAGE_NOTIFICATION:
				return new String("USAGE_NOTIFICATION");
			case USAGE_NOTIFICATION_RINGTONE:
				return new String("USAGE_NOTIFICATION_RINGTONE");
			case USAGE_NOTIFICATION_COMMUNICATION_REQUEST:
				return new String("USAGE_NOTIFICATION_COMMUNICATION_REQUEST");
			case USAGE_NOTIFICATION_COMMUNICATION_INSTANT:
				return new String("USAGE_NOTIFICATION_COMMUNICATION_INSTANT");
			case USAGE_NOTIFICATION_COMMUNICATION_DELAYED:
				return new String("USAGE_NOTIFICATION_COMMUNICATION_DELAYED");
			case USAGE_NOTIFICATION_EVENT:
				return new String("USAGE_NOTIFICATION_EVENT");
			case USAGE_ASSISTANCE_ACCESSIBILITY:
				return new String("USAGE_ASSISTANCE_ACCESSIBILITY");
			case USAGE_ASSISTANCE_NAVIGATION_GUIDANCE:
				return new String("USAGE_ASSISTANCE_NAVIGATION_GUIDANCE");
			case USAGE_ASSISTANCE_SONIFICATION:
				return new String("USAGE_ASSISTANCE_SONIFICATION");
			case USAGE_GAME:
				return new String("USAGE_GAME");
			case USAGE_ASSISTANT:
				return new String("USAGE_ASSISTANT");
			default:
				return new String("unknown usage " + usage);
		}
	}

	/** @hide */
	public String contentTypeToString() {
		switch (mContentType) {
			case CONTENT_TYPE_UNKNOWN:
				return new String("CONTENT_TYPE_UNKNOWN");
			case CONTENT_TYPE_SPEECH:
				return new String("CONTENT_TYPE_SPEECH");
			case CONTENT_TYPE_MUSIC:
				return new String("CONTENT_TYPE_MUSIC");
			case CONTENT_TYPE_MOVIE:
				return new String("CONTENT_TYPE_MOVIE");
			case CONTENT_TYPE_SONIFICATION:
				return new String("CONTENT_TYPE_SONIFICATION");
			default:
				return new String("unknown content type " + mContentType);
		}
	}

	private static int usageForStreamType(int streamType) {
		switch (streamType) {
			case AudioManager.STREAM_VOICE_CALL:
				return USAGE_VOICE_COMMUNICATION;
			case AudioManager.STREAM_SYSTEM_ENFORCED:
			case AudioManager.STREAM_SYSTEM:
				return USAGE_ASSISTANCE_SONIFICATION;
			case AudioManager.STREAM_RING:
				return USAGE_NOTIFICATION_RINGTONE;
			case AudioManager.STREAM_MUSIC:
				return USAGE_MEDIA;
			case AudioManager.STREAM_ALARM:
				return USAGE_ALARM;
			case AudioManager.STREAM_NOTIFICATION:
				return USAGE_NOTIFICATION;
			case AudioManager.STREAM_BLUETOOTH_SCO:
				return USAGE_VOICE_COMMUNICATION;
			case AudioManager.STREAM_DTMF:
				return USAGE_VOICE_COMMUNICATION_SIGNALLING;
			case AudioManager.STREAM_ACCESSIBILITY:
				return USAGE_ASSISTANCE_ACCESSIBILITY;
			case AudioManager.STREAM_TTS:
			default:
				return USAGE_UNKNOWN;
		}
	}

	public int getVolumeControlStream() {
		return toVolumeStreamType(true /*fromGetVolumeControlStream*/, this);
	}

	/** @hide */
	public static int toLegacyStreamType(@NonNull AudioAttributes aa) {
		return toVolumeStreamType(false /*fromGetVolumeControlStream*/, aa);
	}

	private static int toVolumeStreamType(boolean fromGetVolumeControlStream, AudioAttributes aa) {
		if ((aa.getFlags() & FLAG_AUDIBILITY_ENFORCED) == FLAG_AUDIBILITY_ENFORCED) {
			return fromGetVolumeControlStream ? AudioManager.STREAM_SYSTEM : AudioManager.STREAM_SYSTEM_ENFORCED;
		}
		if ((aa.getAllFlags() & FLAG_SCO) == FLAG_SCO) {
			return fromGetVolumeControlStream ? AudioManager.STREAM_VOICE_CALL : AudioManager.STREAM_BLUETOOTH_SCO;
		}
		if ((aa.getAllFlags() & FLAG_BEACON) == FLAG_BEACON) {
			return fromGetVolumeControlStream ? AudioManager.STREAM_MUSIC : AudioManager.STREAM_TTS;
		}
		switch (aa.getUsage()) {
			case USAGE_MEDIA:
			case USAGE_GAME:
			case USAGE_ASSISTANCE_NAVIGATION_GUIDANCE:
			case USAGE_ASSISTANT:
				return AudioManager.STREAM_MUSIC;
			case USAGE_ASSISTANCE_SONIFICATION:
				return AudioManager.STREAM_SYSTEM;
			case USAGE_VOICE_COMMUNICATION:
				return AudioManager.STREAM_VOICE_CALL;
			case USAGE_VOICE_COMMUNICATION_SIGNALLING:
				return fromGetVolumeControlStream ? AudioManager.STREAM_VOICE_CALL : AudioManager.STREAM_DTMF;
			case USAGE_ALARM:
				return AudioManager.STREAM_ALARM;
			case USAGE_NOTIFICATION_RINGTONE:
				return AudioManager.STREAM_RING;
			case USAGE_NOTIFICATION:
			case USAGE_NOTIFICATION_COMMUNICATION_REQUEST:
			case USAGE_NOTIFICATION_COMMUNICATION_INSTANT:
			case USAGE_NOTIFICATION_COMMUNICATION_DELAYED:
			case USAGE_NOTIFICATION_EVENT:
				return AudioManager.STREAM_NOTIFICATION;
			case USAGE_ASSISTANCE_ACCESSIBILITY:
				return AudioManager.STREAM_ACCESSIBILITY;
			case USAGE_UNKNOWN:
				return AudioManager.STREAM_MUSIC;
			default:
				if (fromGetVolumeControlStream) {
					throw new IllegalArgumentException("Unknown usage value " + aa.getUsage() + " in audio attributes");
				} else {
					return AudioManager.STREAM_MUSIC;
				}
		}
	}

	static int capturePolicyToFlags(int capturePolicy, int flags) {
		switch (capturePolicy) {
			case ALLOW_CAPTURE_BY_NONE:
				flags |= FLAG_NO_MEDIA_PROJECTION | FLAG_NO_SYSTEM_CAPTURE;
				break;
			case ALLOW_CAPTURE_BY_SYSTEM:
				flags |= FLAG_NO_MEDIA_PROJECTION;
				flags &= ~FLAG_NO_SYSTEM_CAPTURE;
				break;
			case ALLOW_CAPTURE_BY_ALL:
				flags &= ~FLAG_NO_SYSTEM_CAPTURE & ~FLAG_NO_MEDIA_PROJECTION;
				break;
			default:
				throw new IllegalArgumentException("Unknown allow playback capture policy");
		}
		return flags;
	}
}

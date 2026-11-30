/*
 * Portions Copyright (C) 2014 The Android Open Source Project, from frameworks/base
 * media/java/android/media/AudioAttributes.java at android-security-10.0.0_r75, Apache License
 * 2.0; see doc/AOSP.md.
 */
package android.media;

public class AudioAttributes {

	/* Copyright (C) 2014 The Android Open Source Project */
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
	public final static int USAGE_ASSISTANT = 16;

	int streamType;
	private int usage = USAGE_UNKNOWN;

	public int getFlags() { return 0; }

	public int getUsage() { return usage; }

	public static class Builder {
		private int usage = USAGE_UNKNOWN;

		public Builder setContentType(int content_type) {
			return this;
		}

		/* Copyright (C) 2014 The Android Open Source Project */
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
				case 15: // USAGE_VIRTUAL_SOURCE, a @SystemApi
				case USAGE_ASSISTANT:
					this.usage = usage;
					break;
				default:
					this.usage = USAGE_UNKNOWN;
			}
			return this;
		}

		public Builder setFlags(int flags) {
			return this;
		}

		public Builder setLegacyStreamType(int legacy_stream_type) {
			return this;
		}

		public AudioAttributes build() {
			AudioAttributes attributes = new AudioAttributes();
			attributes.usage = usage;
			return attributes;
		}
	}
}

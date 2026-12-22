/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * media/java/android/media/Ringtone.java at android-security-10.0.0_r75, Apache License 2.0; see
 * doc/AOSP.md. The rest is ATL's.
 */
package android.media;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

/** Plays nothing: MediaPlayer can neither stop nor report its end (:=general-todo::ATL-337=:). */
public class Ringtone {
	private static final String TAG = "Ringtone";

	private final Uri uri;
	/* Copyright (C) 2006 The Android Open Source Project: the attributes, looping, volume and title */
	private AudioAttributes mAudioAttributes = new AudioAttributes.Builder()
	                                               .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
	                                               .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
	                                               .build();
	private volatile boolean mIsLooping;
	private volatile float mVolume = 1.0f;

	Ringtone(Uri uri) {
		this.uri = uri;
	}

	@Deprecated
	public void setStreamType(int streamType) {
		setAudioAttributes(new AudioAttributes.Builder().setInternalLegacyStreamType(streamType).build());
	}

	@Deprecated
	public int getStreamType() {
		return AudioAttributes.toLegacyStreamType(mAudioAttributes);
	}

	public void setAudioAttributes(AudioAttributes attributes) throws IllegalArgumentException {
		if (attributes == null)
			throw new IllegalArgumentException("Invalid null AudioAttributes for Ringtone");
		mAudioAttributes = attributes;
	}

	public AudioAttributes getAudioAttributes() {
		return mAudioAttributes;
	}

	public void setLooping(boolean looping) {
		mIsLooping = looping;
	}

	public boolean isLooping() {
		return mIsLooping;
	}

	public void setVolume(float volume) {
		mVolume = Math.max(0.0f, Math.min(volume, 1.0f));
	}

	public float getVolume() {
		return mVolume;
	}

	public String getTitle(Context context) {
		String title;
		if (uri == null) {
			title = context.getString(com.android.internal.R.string.ringtone_silent);
		} else if (RingtoneManager.isDefault(uri)) {
			// no default is ever set, so the actual one is the silent one
			title = context.getString(com.android.internal.R.string.ringtone_default_with_actual,
			                          context.getString(com.android.internal.R.string.ringtone_silent));
		} else {
			title = uri.getLastPathSegment();
		}
		return title != null ? title : context.getString(com.android.internal.R.string.ringtone_unknown);
	}

	public void play() {
		Log.w(TAG, "not playing " + uri);
	}

	public void stop() {}

	public boolean isPlaying() {
		return false;
	}
}

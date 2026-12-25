/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * media/java/android/media/Ringtone.java at android-security-10.0.0_r75, Apache License 2.0; see
 * licensing/AOSP.md. The rest is ours, MIT.
 */
package android.media;

import android.atl.ATLLoadedApp;
import android.content.Context;
import android.net.Uri;
import android.util.Log;
import java.io.IOException;

/**
 * AOSP's Ringtone with the local player only. AOSP lets the system's player take over after a stop() or
 * where the app can't open the Uri; here play() opens it again.
 */
public class Ringtone {
	private static final String TAG = "Ringtone";

	private final Context context;
	private final ATLLoadedApp app = ATLLoadedApp.ofCurrentThreadOrThrow();
	private final Uri uri;
	/* Copyright (C) 2006 The Android Open Source Project: the rest of the class but getTitle */
	private final AudioManager mAudioManager;
	private MediaPlayer mLocalPlayer;
	private AudioAttributes mAudioAttributes = new AudioAttributes.Builder()
	                                               .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
	                                               .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
	                                               .build();
	// playback properties, use synchronized with mPlaybackSettingsLock
	private boolean mIsLooping = false;
	private float mVolume = 1.0f;
	private final Object mPlaybackSettingsLock = new Object();

	Ringtone(Context context, Uri uri) {
		this.context = context;
		this.uri = uri;
		mAudioManager = (AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
		openLocalPlayer();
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
		// The audio attributes have to be set before the media player is prepared.
		// Re-initialize it.
		openLocalPlayer();
	}

	public AudioAttributes getAudioAttributes() {
		return mAudioAttributes;
	}

	public void setLooping(boolean looping) {
		synchronized (mPlaybackSettingsLock) {
			mIsLooping = looping;
			applyPlaybackProperties_sync();
		}
	}

	public boolean isLooping() {
		synchronized (mPlaybackSettingsLock) {
			return mIsLooping;
		}
	}

	public void setVolume(float volume) {
		synchronized (mPlaybackSettingsLock) {
			mVolume = Math.max(0.0f, Math.min(volume, 1.0f));
			applyPlaybackProperties_sync();
		}
	}

	public float getVolume() {
		synchronized (mPlaybackSettingsLock) {
			return mVolume;
		}
	}

	// Must be called synchronized on mPlaybackSettingsLock
	private void applyPlaybackProperties_sync() {
		if (mLocalPlayer != null) {
			mLocalPlayer.setVolume(mVolume);
			mLocalPlayer.setLooping(mIsLooping);
		}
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

	private void openLocalPlayer() {
		destroyLocalPlayer();
		if (uri == null) {
			return;
		}
		mLocalPlayer = new MediaPlayer();
		try {
			mLocalPlayer.setDataSource(context, uri);
			mLocalPlayer.setAudioAttributes(mAudioAttributes);
			synchronized (mPlaybackSettingsLock) {
				applyPlaybackProperties_sync();
			}
			mLocalPlayer.prepare();
		} catch (SecurityException | IOException e) {
			destroyLocalPlayer();
			Log.w(TAG, "Problem opening " + uri, e);
		}
	}

	public void play() {
		// do not play ringtones if stream volume is 0
		// (typically because ringer mode is silent).
		if (mAudioManager.getStreamVolume(AudioAttributes.toLegacyStreamType(mAudioAttributes)) == 0) {
			return;
		}
		if (mLocalPlayer == null) {
			openLocalPlayer();
		}
		if (mLocalPlayer == null) {
			Log.w(TAG, "not playing " + uri);
			return;
		}
		synchronized (app.playing_ringtones) {
			app.playing_ringtones.add(this);
		}
		mLocalPlayer.setOnCompletionListener(mp -> {
			synchronized (app.playing_ringtones) {
				app.playing_ringtones.remove(this);
			}
			mp.setOnCompletionListener(null); // Help the Java GC: break the refcount cycle.
		});
		mLocalPlayer.start();
	}

	public void stop() {
		destroyLocalPlayer();
	}

	private void destroyLocalPlayer() {
		if (mLocalPlayer != null) {
			mLocalPlayer.setOnCompletionListener(null);
			mLocalPlayer.reset();
			mLocalPlayer.release();
			mLocalPlayer = null;
			synchronized (app.playing_ringtones) {
				app.playing_ringtones.remove(this);
			}
		}
	}

	/** @hide From C, once app's players ended: no completion comes to take its ringtones out. */
	public static void atlAppEnded(ATLLoadedApp app) {
		synchronized (app.playing_ringtones) {
			app.playing_ringtones.clear();
		}
	}

	public boolean isPlaying() {
		return mLocalPlayer != null && mLocalPlayer.isPlaying();
	}

	@Override
	protected void finalize() {
		if (mLocalPlayer != null) {
			mLocalPlayer.release();
		}
	}
}

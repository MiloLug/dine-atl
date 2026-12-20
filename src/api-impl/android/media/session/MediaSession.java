/* Portions Copyright (C) 2014 The Android Open Source Project, from media/java/android/media/session/MediaSession.java
 * at android-security-10.0.0_r75, Apache License 2.0; see doc/AOSP.md. */
package android.media.session;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.Rating;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.ResultReceiver;
import java.util.List;

/**
 * Publishes the playback state to the host's media controls (MPRIS, from
 * src/api-impl-jni/media/android_media_session_MediaSession.c on gtk; nothing elsewhere).
 */
public final class MediaSession {
	public static final int FLAG_HANDLES_MEDIA_BUTTONS = 1 << 0;
	public static final int FLAG_HANDLES_TRANSPORT_CONTROLS = 1 << 1;

	// false once a native is missing: the build has no host controls
	private static boolean natives = true;

	private final Token token = new Token();
	private boolean active;
	private List<QueueItem> queue;

	public MediaSession(Context context, String tag) {}

	public Token getSessionToken() {
		return token;
	}

	public void setFlags(int flags) {}

	public void setCallback(Callback callback) {
		setCallback(callback, null);
	}

	/** The host's controls call callback on handler's thread; a null handler means this thread's looper. */
	public void setCallback(Callback callback, Handler handler) {
		Callback dispatcher = null;
		if (callback != null)
			dispatcher = new Dispatcher(callback, handler != null ? handler : new Handler());
		if (!natives)
			return;
		try {
			nativeSetCallback(dispatcher);
		} catch (UnsatisfiedLinkError e) {
			natives = false;
		}
	}

	public void setMediaButtonReceiver(PendingIntent mbr) {}

	public void setActive(boolean active) {
		this.active = active;
	}

	public boolean isActive() {
		return active;
	}

	/** The title, subtitle and icon published come from the queue item whose id is the state's activeQueueItemId. */
	public void setPlaybackState(PlaybackState state) {
		if (state == null || !natives)
			return;
		MediaDescription description = null;
		if (queue != null)
			for (QueueItem item : queue)
				if (item.getQueueId() == state.activeQueueItemId)
					description = item.getDescription();
		String title = null, subtitle = null, icon = null;
		if (description != null) {
			title = description.title != null ? description.title.toString() : null;
			subtitle = description.subtitle != null ? description.subtitle.toString() : null;
			icon = description.iconUri != null ? description.iconUri.toString() : null;
		}
		try {
			nativeSetState(state.state, state.actions, state.position, state.updateTime, title, subtitle, icon);
		} catch (UnsatisfiedLinkError e) {
			natives = false;
		}
	}

	public void setMetadata(MediaMetadata metadata) {}

	public void setQueue(List<QueueItem> queue) {
		this.queue = queue;
	}

	public void setQueueTitle(CharSequence title) {}

	public void release() {}

	public void setPlaybackToLocal(AudioAttributes attributes) {}

	public void setExtras(Bundle extras) {}

	public void setSessionActivity(PendingIntent pi) {}

	public void setRatingType(int type) {}

	// what the native calls, on the gtk main thread
	private static final class Dispatcher extends Callback {
		private final Callback callback;
		private final Handler handler;

		Dispatcher(Callback callback, Handler handler) {
			this.callback = callback;
			this.handler = handler;
		}

		@Override
		public void onPlay() {
			handler.post(new Runnable() {
				public void run() {
					callback.onPlay();
				}
			});
		}

		@Override
		public void onPause() {
			handler.post(new Runnable() {
				public void run() {
					callback.onPause();
				}
			});
		}

		@Override
		public void onSkipToNext() {
			handler.post(new Runnable() {
				public void run() {
					callback.onSkipToNext();
				}
			});
		}

		@Override
		public void onSkipToPrevious() {
			handler.post(new Runnable() {
				public void run() {
					callback.onSkipToPrevious();
				}
			});
		}

		@Override
		public void onSeekTo(final long pos) {
			handler.post(new Runnable() {
				public void run() {
					callback.onSeekTo(pos);
				}
			});
		}
	}

	/* Copyright (C) 2014 The Android Open Source Project */
	public abstract static class Callback {
		public Callback() {}

		public void onCommand(String command, Bundle args, ResultReceiver cb) {}

		/** AOSP maps the key to onPlay, onPause and the rest; this one handles nothing (ATL-304). */
		public boolean onMediaButtonEvent(Intent mediaButtonIntent) {
			return false;
		}

		public void onPrepare() {}

		public void onPrepareFromMediaId(String mediaId, Bundle extras) {}

		public void onPrepareFromSearch(String query, Bundle extras) {}

		public void onPrepareFromUri(Uri uri, Bundle extras) {}

		public void onPlay() {}

		public void onPlayFromSearch(String query, Bundle extras) {}

		public void onPlayFromMediaId(String mediaId, Bundle extras) {}

		public void onPlayFromUri(Uri uri, Bundle extras) {}

		public void onSkipToQueueItem(long id) {}

		public void onPause() {}

		public void onSkipToNext() {}

		public void onSkipToPrevious() {}

		public void onFastForward() {}

		public void onRewind() {}

		public void onStop() {}

		public void onSeekTo(long pos) {}

		public void onSetRating(Rating rating) {}

		public void onSetPlaybackSpeed(float speed) {}

		public void onCustomAction(String action, Bundle extras) {}
	}

	public static final class Token {
		Token() {}
	}

	/* Copyright (C) 2014 The Android Open Source Project */
	public static final class QueueItem {
		public static final int UNKNOWN_ID = -1;

		private final MediaDescription mDescription;
		private final long mId;

		public QueueItem(MediaDescription description, long id) {
			if (description == null)
				throw new IllegalArgumentException("Description cannot be null.");
			if (id == UNKNOWN_ID)
				throw new IllegalArgumentException("Id cannot be QueueItem.UNKNOWN_ID");
			mDescription = description;
			mId = id;
		}

		public MediaDescription getDescription() {
			return mDescription;
		}

		public long getQueueId() {
			return mId;
		}
	}

	protected native void nativeSetState(int state, long actions, long position, long updateTime, String title, String subtitle, String iconUri);
	protected native void nativeSetCallback(Callback callback);
}

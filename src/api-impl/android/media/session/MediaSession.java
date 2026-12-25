/* Portions Copyright (C) 2014 The Android Open Source Project, from media/java/android/media/session/MediaSession.java
 * at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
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
import android.text.TextUtils;
import java.util.ArrayList;
import java.util.List;

/**
 * Publishes the playback state to the host's media controls (MPRIS, from
 * src/api-impl-jni/media/android_media_session_MediaSession.c on gtk; nothing elsewhere).
 */
public final class MediaSession {
	@Deprecated
	public static final int FLAG_HANDLES_MEDIA_BUTTONS = 1 << 0;
	@Deprecated
	public static final int FLAG_HANDLES_TRANSPORT_CONTROLS = 1 << 1;

	private static volatile boolean nativesMissing; // only the gtk build has them

	private final Token sessionToken = new Token();
	private volatile boolean active;
	private volatile List<QueueItem> queue;

	public MediaSession(Context context, String tag) {
		this(context, tag, null);
	}

	/* Copyright (C) 2014 The Android Open Source Project: the signatures and argument checks from here to setExtras */
	public MediaSession(Context context, String tag, Bundle sessionInfo) {
		if (context == null)
			throw new IllegalArgumentException("context cannot be null.");
		if (TextUtils.isEmpty(tag))
			throw new IllegalArgumentException("tag cannot be null or empty");
	}

	public void setCallback(Callback callback) {
		setCallback(callback, null);
	}

	public void setCallback(Callback callback, Handler handler) {
		Dispatcher dispatcher = null;
		if (callback != null)
			dispatcher = new Dispatcher(callback, handler != null ? handler : new Handler());
		if (nativesMissing)
			return;
		try {
			nativeSetCallback(dispatcher);
		} catch (UnsatisfiedLinkError e) {
			nativesMissing = true;
		}
	}

	// The host's controls have no use for what the setters with an empty body take, nor for release.

	public void setSessionActivity(PendingIntent pi) {}

	public void setMediaButtonReceiver(PendingIntent mbr) {}

	public void setFlags(int flags) {}

	public void setPlaybackToLocal(AudioAttributes attributes) {
		if (attributes == null)
			throw new IllegalArgumentException("Attributes cannot be null for local playback.");
	}

	public void setActive(boolean active) {
		this.active = active;
	}

	public boolean isActive() {
		return active;
	}

	public void sendSessionEvent(String event, Bundle extras) {
		if (TextUtils.isEmpty(event))
			throw new IllegalArgumentException("event cannot be null or empty");
	}

	public void release() {}

	public Token getSessionToken() {
		return sessionToken;
	}

	public void setPlaybackState(PlaybackState state) {
		if (state == null || nativesMissing)
			return;
		MediaDescription item = queueItem(state.activeQueueItemId);
		String title = item != null ? text(item.title) : null;
		String subtitle = item != null ? text(item.subtitle) : null;
		String iconUri = item != null ? text(item.iconUri) : null;
		try {
			nativeSetState(state.state, state.actions, state.position, state.updateTime, title, subtitle, iconUri);
		} catch (UnsatisfiedLinkError e) {
			nativesMissing = true;
		}
	}

	private MediaDescription queueItem(long id) {
		List<QueueItem> items = queue;
		if (items == null)
			return null;
		for (QueueItem item : items) {
			if (item.getQueueId() == id)
				return item.getDescription();
		}
		return null;
	}

	private static String text(Object value) {
		return value != null ? value.toString() : null;
	}

	public void setMetadata(MediaMetadata metadata) {}

	public void setQueue(List<QueueItem> queue) {
		this.queue = queue != null ? new ArrayList<>(queue) : null;
	}

	public void setQueueTitle(CharSequence title) {}

	public void setRatingType(int type) {}

	public void setExtras(Bundle extras) {}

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

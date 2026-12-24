/*
 * Portions Copyright (C) 2007 The Android Open Source Project, from
 * media/java/android/media/RingtoneManager.java at android-security-10.0.0_r75, Apache License 2.0;
 * see doc/AOSP.md. The rest is ATL's.
 */
package android.media;

import android.app.Activity;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.provider.Settings;
import android.util.Log;

/** A device with no ringtones and no default set (:=general-todo::ATL-337=:). An app's own Uri plays. */
public class RingtoneManager {
	private static final String TAG = "RingtoneManager";

	/* Copyright (C) 2007 The Android Open Source Project */
	public static final int TYPE_RINGTONE = 1;
	public static final int TYPE_NOTIFICATION = 2;
	public static final int TYPE_ALARM = 4;
	public static final int TYPE_ALL = TYPE_RINGTONE | TYPE_NOTIFICATION | TYPE_ALARM;

	public static final String ACTION_RINGTONE_PICKER = "android.intent.action.RINGTONE_PICKER";
	public static final String EXTRA_RINGTONE_SHOW_DEFAULT = "android.intent.extra.ringtone.SHOW_DEFAULT";
	public static final String EXTRA_RINGTONE_SHOW_SILENT = "android.intent.extra.ringtone.SHOW_SILENT";
	@Deprecated
	public static final String EXTRA_RINGTONE_INCLUDE_DRM = "android.intent.extra.ringtone.INCLUDE_DRM";
	public static final String EXTRA_RINGTONE_EXISTING_URI = "android.intent.extra.ringtone.EXISTING_URI";
	public static final String EXTRA_RINGTONE_DEFAULT_URI = "android.intent.extra.ringtone.DEFAULT_URI";
	public static final String EXTRA_RINGTONE_TYPE = "android.intent.extra.ringtone.TYPE";
	public static final String EXTRA_RINGTONE_TITLE = "android.intent.extra.ringtone.TITLE";
	/** @hide */
	public static final String EXTRA_RINGTONE_AUDIO_ATTRIBUTES_FLAGS = "android.intent.extra.ringtone.AUDIO_ATTRIBUTES_FLAGS";
	public static final String EXTRA_RINGTONE_PICKED_URI = "android.intent.extra.ringtone.PICKED_URI";

	public static final int ID_COLUMN_INDEX = 0;
	public static final int TITLE_COLUMN_INDEX = 1;
	public static final int URI_COLUMN_INDEX = 2;

	// Settings.System's DEFAULT_ALARM_ALERT_URI, which ATL's Settings lacks
	private static final Uri DEFAULT_ALARM_ALERT_URI = Settings.System.getUriFor("alarm_alert");

	private final Context context;
	private int mType = TYPE_RINGTONE;
	private boolean mStopPreviousRingtone = true;
	private Cursor cursor;

	public RingtoneManager(Activity activity) {
		this((Context)activity);
	}

	public RingtoneManager(Context context) {
		this.context = context;
	}

	/* Copyright (C) 2007 The Android Open Source Project: setType to stopPreviousRingtone */
	public void setType(int type) {
		if (cursor != null)
			throw new IllegalStateException("Setting filter columns should be done before querying for ringtones.");
		mType = type;
	}

	public int inferStreamType() {
		switch (mType) {
			case TYPE_ALARM:
				return AudioManager.STREAM_ALARM;
			case TYPE_NOTIFICATION:
				return AudioManager.STREAM_NOTIFICATION;
			default:
				return AudioManager.STREAM_RING;
		}
	}

	public void setStopPreviousRingtone(boolean stopPreviousRingtone) {
		mStopPreviousRingtone = stopPreviousRingtone;
	}

	public boolean getStopPreviousRingtone() {
		return mStopPreviousRingtone;
	}

	public void stopPreviousRingtone() {}

	public Cursor getCursor() {
		if (cursor == null)
			cursor = new MatrixCursor(new String[] {"_id", "title", "title", "title_key"});
		return cursor;
	}

	public Ringtone getRingtone(int position) {
		return new Ringtone(context, null);
	}

	public Uri getRingtoneUri(int position) {
		return null;
	}

	public int getRingtonePosition(Uri ringtoneUri) {
		return -1;
	}

	public static Uri getValidRingtoneUri(Context context) {
		return null;
	}

	/* Copyright (C) 2007 The Android Open Source Project */
	public static Ringtone getRingtone(Context context, Uri ringtoneUri) {
		try {
			return new Ringtone(context, ringtoneUri);
		} catch (Exception ex) {
			Log.e(TAG, "Failed to open ringtone " + ringtoneUri, ex);
		}
		return null;
	}

	public static Uri getActualDefaultRingtoneUri(Context context, int type) {
		return null;
	}

	/* Copyright (C) 2007 The Android Open Source Project: isDefault to getDefaultUri */
	public static boolean isDefault(Uri ringtoneUri) {
		return getDefaultType(ringtoneUri) != -1;
	}

	public static int getDefaultType(Uri defaultRingtoneUri) {
		if (defaultRingtoneUri == null) {
			return -1;
		} else if (defaultRingtoneUri.equals(Settings.System.DEFAULT_RINGTONE_URI)) {
			return TYPE_RINGTONE;
		} else if (defaultRingtoneUri.equals(Settings.System.DEFAULT_NOTIFICATION_URI)) {
			return TYPE_NOTIFICATION;
		} else if (defaultRingtoneUri.equals(DEFAULT_ALARM_ALERT_URI)) {
			return TYPE_ALARM;
		} else {
			return -1;
		}
	}

	public static Uri getDefaultUri(int type) {
		if ((type & TYPE_RINGTONE) != 0) {
			return Settings.System.DEFAULT_RINGTONE_URI;
		} else if ((type & TYPE_NOTIFICATION) != 0) {
			return Settings.System.DEFAULT_NOTIFICATION_URI;
		} else if ((type & TYPE_ALARM) != 0) {
			return DEFAULT_ALARM_ALERT_URI;
		} else {
			return null;
		}
	}
}

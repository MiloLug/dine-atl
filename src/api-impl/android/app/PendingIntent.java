/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/app/PendingIntent.java at android-security-10.0.0_r75, Apache License 2.0;
 * see doc/AOSP.md.
 */
package android.app;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.Process;
import android.util.AndroidException;
import android.view.GestureDetector;

public class PendingIntent implements Parcelable {

	private int requestCode;
	Intent intent;
	int type; // 0: activity, 1: service, 2: broadcast
	private final Context context; // the creator's; it sends

	private PendingIntent(Context context, int requestCode, Intent intent, int type) {
		this.context = context;
		this.requestCode = requestCode;
		this.intent = intent;
		this.type = type;
	}
	public static PendingIntent getBroadcast(Context context, int requestCode, Intent intent, int flags) {
		return new PendingIntent(context, requestCode, intent, 2);
	}

	public IntentSender getIntentSender() {
		return new IntentSender(this);
	}

	/**
	 * fillIn's extras are added to a copy of the intent; the creator's context sends it. An activity
	 * intent nothing starts is CanceledException, as AOSP 10's negative start result.
	 */
	public void send(Context context, int code, Intent fillIn) throws CanceledException {
		Intent sent = new Intent(intent);
		if (fillIn != null && fillIn.getExtras() != null)
			sent.getExtras().putAll(fillIn.getExtras());
		Context sender = this.context != null ? this.context : android.atl.ATLLoadedApp.ofCurrentThreadOrThrow().getApplication();
		if (type == 0) { // type Activity
			try {
				sender.startActivity(sent);
			} catch (ActivityNotFoundException e) {
				throw new CanceledException();
			}
		} else if (type == 1) { // type Service
			sender.startService(sent);
		} else if (type == 2) { // type Broadcast
			sender.sendBroadcast(sent);
		}
	}

	public void send() throws CanceledException {
		send(null, 0, null);
	}

	public static PendingIntent getActivity(Context context, int requestCode, Intent intent, int flags) {
		return new PendingIntent(context, requestCode, intent, 0);
	}

	public static PendingIntent getService(Context context, int requestCode, Intent intent, int flags) {
		return new PendingIntent(context, requestCode, intent, 1);
	}

	public static PendingIntent getActivities(Context context, int requestCode, Intent[] intents, int flags, Bundle options) {
		return new PendingIntent(context, requestCode, intents[0], 0);
	}

	public String toString() {
		return "PendingIntent [requestCode=" + requestCode + ", intent=" + intent + ", type="
		     + new String[] {"activity", "service", "broadcast"}[type] + "]";
	}

	public void cancel() {}

	/* Copyright (C) 2006 The Android Open Source Project */
	public static class CanceledException extends AndroidException {
		public CanceledException() {}

		public CanceledException(String name) {
			super(name);
		}

		public CanceledException(Exception cause) {
			super(cause);
		}
	}

	public String getCreatorPackage() {
		return context != null ? context.getPackageName() : ActivityThread.currentPackageName();
	}

	public int getCreatorUid() {
		return context != null ? context.getApplicationInfo().uid : Process.myUid();
	}

	public static PendingIntent getForegroundService(Context context, int requestCode, Intent intent, int flags) {
		return getService(context, requestCode, intent, flags);
	}
}

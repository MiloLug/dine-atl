/*
 * Portions Copyright (C) 2007 The Android Open Source Project, from
 * core/java/android/app/NotificationManager.java at android-security-10.0.0_r75, Apache License
 * 2.0; see licensing/AOSP.md. The rest is ours, MIT.
 */
package android.app;

import android.atl.ATLLoadedApp;
import android.content.Context;
import android.content.Intent;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import java.util.Collections;
import java.util.List;

/**
 * The desktop's notifications. A MediaStyle one shows the app's MPRIS player instead. Builds without
 * the natives (only ui=gtk has them) show nothing.
 */
public class NotificationManager {
	private static final String TAG = "NotificationManager";

	/* Copyright (C) 2007 The Android Open Source Project */
	public static final String ACTION_INTERRUPTION_FILTER_CHANGED = "android.app.action.INTERRUPTION_FILTER_CHANGED";
	public static final String ACTION_NOTIFICATION_POLICY_CHANGED = "android.app.action.NOTIFICATION_POLICY_CHANGED";
	public static final int IMPORTANCE_UNSPECIFIED = -1000;
	public static final int IMPORTANCE_NONE = 0;
	public static final int IMPORTANCE_MIN = 1;
	public static final int IMPORTANCE_LOW = 2;
	public static final int IMPORTANCE_DEFAULT = 3;
	public static final int IMPORTANCE_HIGH = 4;
	public static final int IMPORTANCE_MAX = 5;
	/** @hide */
	public static final int VISIBILITY_NO_OVERRIDE = -1000;

	private static final boolean NATIVES = hasNatives();

	private final Context context;

	private native long nativeInitBuilder();
	private native void nativeAddAction(long builder, String title, int type, Intent intent);
	private native void nativeShowNotification(Context context, long builder, int id, String title, String text, String icon, boolean ongoing, int type, Intent intent);
	private native void nativeShowMPRIS(String packageName, String identity);
	private native void nativeCancel(int id);
	private native void nativeCancelMPRIS();

	/** @hide */
	public NotificationManager(Context context) {
		this.context = context;
	}

	// the desktop knows ints only; the same in every run, so a later one can cancel
	private static int nativeId(String tag, int id) {
		return tag == null ? id : 0x9E3779B9 * (tag.hashCode() + 1) + id;
	}

	private static int type(PendingIntent intent) {
		return intent != null ? intent.type : -1;
	}

	private static Intent intent(PendingIntent intent) {
		return intent != null ? intent.intent : null;
	}

	// the builder made here is never shown nor freed: one for the VM
	private static boolean hasNatives() {
		try {
			new NotificationManager(null).nativeInitBuilder();
			return true;
		} catch (UnsatisfiedLinkError e) {
			Log.w(TAG, "no notifications in this build");
			return false;
		}
	}

	public void notify(int id, Notification notification) {
		notify(null, id, notification);
	}

	public void notify(String tag, int id, Notification notification) {
		if (!NATIVES)
			return;
		int nativeId = nativeId(tag, id);
		ATLLoadedApp app = context.atl_process_app();
		synchronized (app.posted_notifications) {
			if (notification.style instanceof Notification.MediaStyle) {
				if (app.posted_notifications.contains(nativeId))
					cancelNative(app, nativeId);
				if (app.mpris_notification_id == null) {
					nativeShowMPRIS(app.pkg.packageName, app.getApplication().get_app_label());
					app.mpris_notification_id = nativeId;
				}
				return;
			}
			if (isPlayer(app, nativeId))
				cancelNative(app, nativeId);
			long builder = nativeInitBuilder();
			for (Notification.Action action : notification.actions)
				nativeAddAction(builder, action.title, type(action.intent), intent(action.intent));
			nativeShowNotification(context, builder, nativeId, notification.title, notification.text, notification.iconPath,
			                       notification.ongoing, type(notification.intent), intent(notification.intent));
			app.posted_notifications.add(nativeId);
		}
	}

	public void cancel(int id) {
		cancel(null, id);
	}

	public void cancel(String tag, int id) {
		if (!NATIVES)
			return;
		ATLLoadedApp app = context.atl_process_app();
		synchronized (app.posted_notifications) {
			cancelNative(app, nativeId(tag, id));
		}
	}

	private static boolean isPlayer(ATLLoadedApp app, int nativeId) {
		return app.mpris_notification_id != null && app.mpris_notification_id == nativeId;
	}

	private void cancelNative(ATLLoadedApp app, int nativeId) {
		if (isPlayer(app, nativeId)) {
			app.mpris_notification_id = null;
			nativeCancelMPRIS();
		} else {
			app.posted_notifications.remove(nativeId);
			nativeCancel(nativeId);
		}
	}

	/** What an earlier process of the app posted stays: only cancel reaches it. */
	public void cancelAll() {
		if (!NATIVES)
			return;
		ATLLoadedApp app = context.atl_process_app();
		synchronized (app.posted_notifications) {
			for (Integer nativeId : app.posted_notifications.toArray(new Integer[0]))
				cancelNative(app, nativeId);
			if (app.mpris_notification_id != null)
				cancelNative(app, app.mpris_notification_id);
		}
	}

	/** Always empty (:=general-todo::ATL-336=:), as the channel getters. */
	public StatusBarNotification[] getActiveNotifications() {
		return new StatusBarNotification[0];
	}

	public boolean areNotificationsEnabled() {
		return NATIVES;
	}

	public void createNotificationChannel(NotificationChannel channel) {}

	public void createNotificationChannels(List<NotificationChannel> channels) {}

	public void createNotificationChannelGroup(NotificationChannelGroup group) {}

	public void createNotificationChannelGroups(List<NotificationChannelGroup> groups) {}

	public void deleteNotificationChannel(String channelId) {}

	public NotificationChannel getNotificationChannel(String channelId) {
		return null;
	}

	public List<NotificationChannel> getNotificationChannels() {
		return Collections.emptyList();
	}

	public List<NotificationChannelGroup> getNotificationChannelGroups() {
		return Collections.emptyList();
	}

	/** @hide Settings.Global.ZEN_MODE_OFF */
	public int getZenMode() {
		return 0;
	}
}

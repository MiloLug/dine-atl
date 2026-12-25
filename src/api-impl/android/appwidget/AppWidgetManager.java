/* SPDX-License-Identifier: MIT */

package android.appwidget;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.widget.RemoteViews;

/** No host shows widgets: an app sees that it has none, and updates reach nobody. */
public class AppWidgetManager {
	public static final int INVALID_APPWIDGET_ID = 0;

	public static final String ACTION_APPWIDGET_PICK = "android.appwidget.action.APPWIDGET_PICK";
	public static final String ACTION_APPWIDGET_BIND = "android.appwidget.action.APPWIDGET_BIND";
	public static final String ACTION_APPWIDGET_CONFIGURE = "android.appwidget.action.APPWIDGET_CONFIGURE";
	public static final String ACTION_APPWIDGET_UPDATE = "android.appwidget.action.APPWIDGET_UPDATE";
	public static final String ACTION_APPWIDGET_ENABLE_AND_UPDATE = "android.appwidget.action.APPWIDGET_ENABLE_AND_UPDATE";
	public static final String ACTION_APPWIDGET_OPTIONS_CHANGED = "android.appwidget.action.APPWIDGET_UPDATE_OPTIONS";
	public static final String ACTION_APPWIDGET_DELETED = "android.appwidget.action.APPWIDGET_DELETED";
	public static final String ACTION_APPWIDGET_DISABLED = "android.appwidget.action.APPWIDGET_DISABLED";
	public static final String ACTION_APPWIDGET_ENABLED = "android.appwidget.action.APPWIDGET_ENABLED";
	public static final String ACTION_APPWIDGET_RESTORED = "android.appwidget.action.APPWIDGET_RESTORED";
	public static final String ACTION_APPWIDGET_HOST_RESTORED = "android.appwidget.action.APPWIDGET_HOST_RESTORED";

	public static final String EXTRA_APPWIDGET_ID = "appWidgetId";
	public static final String EXTRA_APPWIDGET_IDS = "appWidgetIds";
	public static final String EXTRA_APPWIDGET_OLD_IDS = "appWidgetOldIds";
	public static final String EXTRA_APPWIDGET_OPTIONS = "appWidgetOptions";
	public static final String EXTRA_APPWIDGET_PROVIDER = "appWidgetProvider";
	public static final String EXTRA_APPWIDGET_PROVIDER_PROFILE = "appWidgetProviderProfile";
	public static final String EXTRA_APPWIDGET_PREVIEW = "appWidgetPreview";
	public static final String EXTRA_CUSTOM_INFO = "customInfo";
	public static final String EXTRA_CUSTOM_EXTRAS = "customExtras";
	public static final String EXTRA_HOST_ID = "hostId";

	public static final String OPTION_APPWIDGET_MIN_WIDTH = "appWidgetMinWidth";
	public static final String OPTION_APPWIDGET_MIN_HEIGHT = "appWidgetMinHeight";
	public static final String OPTION_APPWIDGET_MAX_WIDTH = "appWidgetMaxWidth";
	public static final String OPTION_APPWIDGET_MAX_HEIGHT = "appWidgetMaxHeight";
	public static final String OPTION_APPWIDGET_HOST_CATEGORY = "appWidgetCategory";

	private static final AppWidgetManager INSTANCE = new AppWidgetManager();

	public static AppWidgetManager getInstance(Context context) {
		return INSTANCE;
	}

	public int[] getAppWidgetIds(ComponentName provider) {
		return new int[0];
	}

	public Bundle getAppWidgetOptions(int appWidgetId) {
		return new Bundle();
	}

	public void updateAppWidgetOptions(int appWidgetId, Bundle options) {
	}

	public void updateAppWidget(int appWidgetId, RemoteViews views) {
	}

	public void updateAppWidget(int[] appWidgetIds, RemoteViews views) {
	}

	public void updateAppWidget(ComponentName provider, RemoteViews views) {
	}

	public void partiallyUpdateAppWidget(int appWidgetId, RemoteViews views) {
	}

	public void partiallyUpdateAppWidget(int[] appWidgetIds, RemoteViews views) {
	}

	public void notifyAppWidgetViewDataChanged(int appWidgetId, int viewId) {
	}

	public void notifyAppWidgetViewDataChanged(int[] appWidgetIds, int viewId) {
	}

	public boolean bindAppWidgetIdIfAllowed(int appWidgetId, ComponentName provider) {
		return false;
	}

	public boolean bindAppWidgetIdIfAllowed(int appWidgetId, ComponentName provider, Bundle options) {
		return false;
	}

	public boolean isRequestPinAppWidgetSupported() {
		return false;
	}

	public boolean requestPinAppWidget(ComponentName provider, PendingIntent successCallback) {
		return requestPinAppWidget(provider, null, successCallback);
	}

	public boolean requestPinAppWidget(ComponentName provider, Bundle extras, PendingIntent successCallback) {
		return false;
	}
}

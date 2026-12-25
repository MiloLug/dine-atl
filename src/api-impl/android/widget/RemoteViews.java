/* SPDX-License-Identifier: MIT */

package android.widget;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.view.View;
import android.view.ViewGroup;

/** A layout and changes to it for another process. Nothing shows one: the changes are not kept. */
public class RemoteViews implements Parcelable {
	private final String packageName;
	private final int layoutId;

	public RemoteViews(String packageName, int layoutId) {
		this.packageName = packageName;
		this.layoutId = layoutId;
	}

	public RemoteViews(RemoteViews landscape, RemoteViews portrait) {
		this(portrait);
	}

	public RemoteViews(RemoteViews src) {
		this(src.packageName, src.layoutId);
	}

	public RemoteViews(Parcel parcel) {
		this(parcel.readString(), parcel.readInt());
	}

	@Override
	public RemoteViews clone() {
		return new RemoteViews(this);
	}

	public String getPackage() {
		return packageName;
	}

	public int getLayoutId() {
		return layoutId;
	}

	/** Null: there are no changes to apply to the layout. */
	public View apply(Context context, ViewGroup parent) {
		return null;
	}

	public void reapply(Context context, View view) {
	}

	public void addView(int viewId, RemoteViews nestedView) {
	}

	public void removeAllViews(int viewId) {
	}

	public void showNext(int viewId) {
	}

	public void showPrevious(int viewId) {
	}

	public void setDisplayedChild(int viewId, int childIndex) {
	}

	public void setViewVisibility(int viewId, int visibility) {
	}

	public void setViewPadding(int viewId, int left, int top, int right, int bottom) {
	}

	public void setContentDescription(int viewId, CharSequence contentDescription) {
	}

	public void setTextViewText(int viewId, CharSequence text) {
	}

	public void setTextViewTextSize(int viewId, int units, float size) {
	}

	public void setTextViewCompoundDrawables(int viewId, int left, int top, int right, int bottom) {
	}

	public void setTextViewCompoundDrawablesRelative(int viewId, int start, int top, int end, int bottom) {
	}

	public void setTextColor(int viewId, int color) {
	}

	public void setImageViewResource(int viewId, int srcId) {
	}

	public void setImageViewUri(int viewId, Uri uri) {
	}

	public void setImageViewBitmap(int viewId, Bitmap bitmap) {
	}

	public void setImageViewIcon(int viewId, Icon icon) {
	}

	public void setEmptyView(int viewId, int emptyViewId) {
	}

	public void setChronometer(int viewId, long base, String format, boolean started) {
	}

	public void setProgressBar(int viewId, int max, int progress, boolean indeterminate) {
	}

	public void setOnClickPendingIntent(int viewId, PendingIntent pendingIntent) {
	}

	public void setPendingIntentTemplate(int viewId, PendingIntent pendingIntentTemplate) {
	}

	public void setOnClickFillInIntent(int viewId, Intent fillInIntent) {
	}

	public void setRemoteAdapter(int viewId, Intent intent) {
	}

	public void setScrollPosition(int viewId, int position) {
	}

	public void setRelativeScrollPosition(int viewId, int offset) {
	}

	public void setBoolean(int viewId, String methodName, boolean value) {
	}

	public void setInt(int viewId, String methodName, int value) {
	}

	public void setLong(int viewId, String methodName, long value) {
	}

	public void setFloat(int viewId, String methodName, float value) {
	}

	public void setString(int viewId, String methodName, String value) {
	}

	public void setCharSequence(int viewId, String methodName, CharSequence value) {
	}

	public void setUri(int viewId, String methodName, Uri value) {
	}

	public void setBitmap(int viewId, String methodName, Bitmap value) {
	}

	public void setBundle(int viewId, String methodName, Bundle value) {
	}

	public void setIntent(int viewId, String methodName, Intent value) {
	}

	public void setIcon(int viewId, String methodName, Icon value) {
	}

	public void setColorStateList(int viewId, String methodName, ColorStateList value) {
	}

	@Override
	public int describeContents() {
		return 0;
	}

	@Override
	public void writeToParcel(Parcel dest, int flags) {
		dest.writeString(packageName);
		dest.writeInt(layoutId);
	}

	public static final Parcelable.Creator<RemoteViews> CREATOR = new Parcelable.Creator<RemoteViews>() {
		@Override
		public RemoteViews createFromParcel(Parcel parcel) {
			return new RemoteViews(parcel);
		}

		@Override
		public RemoteViews[] newArray(int size) {
			return new RemoteViews[size];
		}
	};
}

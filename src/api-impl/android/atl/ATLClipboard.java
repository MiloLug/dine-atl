/*
 * Portions Copyright (C) 2010 The Android Open Source Project, from
 * services/core/java/com/android/server/clipboard/ClipboardService.java at
 * android-security-10.0.0_r75; the rest is ATL's.
 */

package android.atl;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ContentResolver;
import android.content.Intent;
import android.net.Uri;
import android.text.Html;
import android.text.SpannableString;
import android.text.Spanned;
import android.util.Slog;
import java.util.ArrayList;

/**
 * @hide The process's clipboard service, as AOSP 10's ClipboardService for its one user, kept on the
 * host clipboard (the system slot). While the host's count is the one an app's write returned,
 * reads give that clip whole, intents and content URIs included; after another app's copy, a clip
 * built from the host's item. Every app's ClipboardManager calls it.
 */
public final class ATLClipboard {
	private static final String TAG = "ClipboardService";
	// nativeKinds's bits
	static final int KIND_TEXT = 1;
	static final int KIND_HTML = 2;
	static final int KIND_URI = 4;

	// under ATLClipboard.class
	private static ClipData primary_clip; // an app's last set, null after a clear
	private static long primary_count = -1; // the host's count its write returned; -1: no write yet
	private static ClipData host_clip; // the host item last read, as a clip
	private static long host_count = -1;

	private ATLClipboard() {}

	private static native long nativeCount();
	private static native int nativeKinds();
	// {text, html, uri}; null when the host holds nothing or the person refused (iOS's paste prompt)
	private static native String[] nativeRead();
	// all null: empties the host clipboard; returns its count after the write
	private static native long nativeWrite(String text, String html, String uri);
	// the system slot's change upcall, as for another app's copy
	private static native void nativeChanged();
	private static native void nativeWatch(long app, boolean watch);

	/* Copyright (C) 2010 The Android Open Source Project: clipboardAccessAllowed's OP_READ_CLIPBOARD
	 * rule, focus read from the app's activities (WindowManager's isUidFocused) */
	/** Whether the app may read the clipboard and hear its changes: only while it has focus. */
	public static boolean readAllowed(ATLLoadedApp app) {
		if (app.focused_activity != null)
			return true;
		Slog.e(TAG, "Denying clipboard access to " + app.pkg.packageName
		                + ", application is not in focus neither is a system service for "
		                + "user " + 0);
		return false;
	}

	// as AOSP's parcel gives one: no object of the setter's is shared
	private static ClipData copyOf(ClipData clip) {
		ArrayList<ClipData.Item> items = new ArrayList<>();
		for (int i = 0; i < clip.getItemCount(); i++) {
			ClipData.Item item = clip.getItemAt(i);
			CharSequence text = item.getText();
			Intent intent = item.getIntent();
			items.add(new ClipData.Item(text instanceof Spanned ? new SpannableString(text) : text != null ? text.toString() : null,
			                            item.getHtmlText(), intent != null ? new Intent(intent) : null, item.getUri()));
		}
		return new ClipData(new ClipDescription(clip.getDescription()), items);
	}

	private static String[] mimeTypes(int kinds) {
		ArrayList<String> types = new ArrayList<>();
		if ((kinds & KIND_HTML) != 0)
			types.add(ClipDescription.MIMETYPE_TEXT_HTML);
		else if ((kinds & KIND_TEXT) != 0)
			types.add(ClipDescription.MIMETYPE_TEXT_PLAIN);
		if ((kinds & KIND_URI) != 0)
			types.add(ClipDescription.MIMETYPE_TEXT_URILIST);
		return types.toArray(new String[0]);
	}

	private static ClipData fromHost(String[] item) {
		String text = item[0], html = item[1], uri = item[2];
		int kinds = (text != null ? KIND_TEXT : 0) | (html != null ? KIND_HTML : 0) | (uri != null ? KIND_URI : 0);
		if (html != null && text == null) // an Item with HTML needs its plain text
			text = Html.fromHtml(html).toString();
		return new ClipData(null, mimeTypes(kinds), new ClipData.Item(text, html, null, uri != null ? Uri.parse(uri) : null));
	}

	/** The clip at the host's count now, null when there is none or the person refused. */
	private static ClipData current() {
		long count;
		synchronized (ATLClipboard.class) {
			count = nativeCount();
			if (count == primary_count)
				return primary_clip;
			if (count == host_count)
				return host_clip;
		}
		String[] item = nativeRead(); // outside the lock: iOS may wait here for the person
		ClipData clip = item != null ? fromHost(item) : null;
		synchronized (ATLClipboard.class) {
			long after = nativeCount();
			if (after == primary_count)
				return primary_clip;
			if (clip != null && after == count) { // a refusal isn't kept: the next read asks again
				host_clip = clip;
				host_count = count;
			}
		}
		return clip;
	}

	/* Copyright (C) 2010 The Android Open Source Project: setPrimaryClip's and
	 * setPrimaryClipInternal's rules */
	/** The app's clip from now on: its first item, as text, HTML and a non-content URI, goes to the
	 * host clipboard too. */
	public static void setPrimaryClip(ATLLoadedApp app, ClipData clip) {
		if (clip.getItemCount() <= 0)
			throw new IllegalArgumentException("No items");
		ClipData kept = copyOf(clip); // AOSP's service keeps the parceled copy
		kept.getDescription().setTimestamp(System.currentTimeMillis());
		ClipData.Item item = kept.getItemAt(0);
		// outside the lock: it may open the app's provider
		CharSequence text = item.coerceToText(app.getApplication());
		if (item.getText() == null && text.length() == 0) // no textual form
			text = null;
		Uri uri = item.getUri();
		String host_uri = uri != null && !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()) ? uri.toString() : null;
		synchronized (ATLClipboard.class) {
			primary_count = nativeWrite(text != null ? text.toString() : null, item.getHtmlText(), host_uri);
			primary_clip = kept;
			host_clip = null;
			host_count = -1;
		}
		nativeChanged();
	}

	/* Copyright (C) 2010 The Android Open Source Project: setPrimaryClipInternal's early return */
	/** No clip from now on; nobody hears of a clear while there is none. */
	public static void clearPrimaryClip() {
		synchronized (ATLClipboard.class) {
			long count = nativeCount();
			if (count == primary_count ? primary_clip == null : nativeKinds() == 0)
				return;
			primary_count = nativeWrite(null, null, null);
			primary_clip = null;
			host_clip = null;
			host_count = -1;
		}
		nativeChanged();
	}

	/** A copy of the clip, as AOSP's binder call gives one. */
	public static ClipData getPrimaryClip(ATLLoadedApp app) {
		if (!readAllowed(app))
			return null;
		ClipData clip = current();
		return clip != null ? copyOf(clip) : null;
	}

	/** Without reading the host's item: no paste prompt. */
	public static ClipDescription getPrimaryClipDescription(ATLLoadedApp app) {
		if (!readAllowed(app))
			return null;
		synchronized (ATLClipboard.class) {
			long count = nativeCount();
			ClipData clip = count == primary_count ? primary_clip : count == host_count ? host_clip : null;
			if (clip != null)
				return new ClipDescription(clip.getDescription());
			if (count == primary_count)
				return null;
		}
		int kinds = nativeKinds();
		return kinds != 0 ? new ClipDescription(null, mimeTypes(kinds)) : null;
	}

	/** Without reading the host's item. */
	public static boolean hasPrimaryClip(ATLLoadedApp app) {
		if (!readAllowed(app))
			return false;
		synchronized (ATLClipboard.class) {
			long count = nativeCount();
			if (count == primary_count)
				return primary_clip != null;
		}
		return nativeKinds() != 0;
	}

	/* Copyright (C) 2010 The Android Open Source Project: hasClipboardText's answer */
	/** Without reading the host's item. */
	public static boolean hasClipboardText(ATLLoadedApp app) {
		if (!readAllowed(app))
			return false;
		synchronized (ATLClipboard.class) {
			if (nativeCount() == primary_count) {
				if (primary_clip == null)
					return false;
				CharSequence text = primary_clip.getItemAt(0).getText();
				return text != null && text.length() > 0;
			}
		}
		return (nativeKinds() & (KIND_TEXT | KIND_HTML)) != 0;
	}

	/** Starts the host backend early: gtk's fills its copy of the display's clipboard only after its
	 * first call, once the main loop runs. */
	public static void prime() {
		nativeCount();
	}

	/** Whether the app's main thread hears the host clipboard's changes (ClipboardManager's
	 * atlHostChanged): the host's count now. */
	public static long watch(ATLLoadedApp app, boolean watch) {
		long count = nativeCount();
		if (app.native_app != 0)
			nativeWatch(app.native_app, watch);
		return count;
	}

	// the system slot's change upcall, posted to a watching app's main thread with the count it read
	private static void hostChanged(ATLLoadedApp app, long count) {
		app.clipboardManager().atlHostChanged(count);
	}
}

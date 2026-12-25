/* SPDX-License-Identifier: MIT AND Apache-2.0 */
/* Portions Copyright (C) 2008 The Android Open Source Project, from
 * services/core/java/com/android/server/clipboard/ClipboardService.java at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.atl;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ContentResolver;
import android.content.Intent;
import android.net.Uri;
import android.text.Html;
import android.text.Spanned;
import android.text.SpannedString;
import java.util.ArrayList;
import java.util.List;

/**
 * The process's one clipboard service, on the host's clipboard. A clip that an app set is kept whole
 * here while the host's count is still that write's.
 */
public final class ATLClipboard {
	private static ClipData own; // guarded by the class, with own_count; no call that may ask the person runs under it
	private static long own_count;
	private static ClipData outside; // the last read of another program's copy, for its count: iOS asks for each read
	private static long outside_count;

	private ATLClipboard() {}

	private static native long nativeCount();
	/** {text, html, uri}: which of them the host has. */
	private static native boolean[] nativeKinds();
	/** {text, html, uri}, each may be null; null when there is nothing or the person refused. May block on the person. */
	private static native String[] nativeRead();
	/** The count of this write; all null empties the clipboard. */
	private static native long nativeWrite(String text, String html, String uri);
	private static native void nativeWatch(long app, boolean watch);

	/** Has the host start to follow its clipboard, which takes it a moment. */
	public static void prime() {
		nativeCount();
	}

	public static boolean readAllowed(ATLLoadedApp app) {
		return app.focused_activity != null;
	}

	private static CharSequence copy(CharSequence text) {
		if (text == null)
			return null;
		return text instanceof Spanned ? new SpannedString(text) : text.toString();
	}

	private static ClipData copy(ClipData clip) {
		ArrayList<ClipData.Item> items = new ArrayList<>();
		for (int i = 0; i < clip.getItemCount(); i++) {
			ClipData.Item item = clip.getItemAt(i);
			Intent intent = item.getIntent() != null ? new Intent(item.getIntent()) : null;
			items.add(new ClipData.Item(copy(item.getText()), item.getHtmlText(), intent, item.getUri()));
		}
		return new ClipData(new ClipDescription(clip.getDescription()), items);
	}

	// the clip an app set, while nobody else copied since
	private static synchronized ClipData own() {
		return own != null && own_count == nativeCount() ? own : null;
	}

	private static boolean isContent(Uri uri) {
		return ContentResolver.SCHEME_CONTENT.equals(uri.getScheme());
	}

	/** What another program gets as the item's text; no provider is opened for it. */
	private static String hostText(ClipData.Item item) {
		if (item.getText() != null)
			return item.getText().toString();
		if (item.getUri() != null)
			return isContent(item.getUri()) ? null : item.getUri().toString();
		return item.getIntent() != null ? item.getIntent().toUri(Intent.URI_INTENT_SCHEME) : null;
	}

	/* Copyright (C) 2008 The Android Open Source Project: setPrimaryClip */
	public static void setPrimaryClip(ATLLoadedApp app, ClipData clip) {
		if (clip.getItemCount() <= 0)
			throw new IllegalArgumentException("No items");
		ClipData kept = copy(clip);
		kept.getDescription().setTimestamp(System.currentTimeMillis());
		ClipData.Item first = kept.getItemAt(0);
		String uri = first.getUri() != null && !isContent(first.getUri()) ? first.getUri().toString() : null;
		synchronized (ATLClipboard.class) {
			own_count = nativeWrite(hostText(first), first.getHtmlText(), uri);
			own = kept;
		}
	}

	private static boolean any(boolean[] kinds) {
		return kinds[0] || kinds[1] || kinds[2];
	}

	/** Tells nobody when it is empty already. */
	public static synchronized void clearPrimaryClip() {
		if (own() == null && !any(nativeKinds()))
			return;
		nativeWrite(null, null, null);
		own = null;
	}

	private static ClipDescription description(boolean html, boolean text, boolean uri) {
		List<String> types = new ArrayList<>();
		if (html)
			types.add(ClipDescription.MIMETYPE_TEXT_HTML);
		else if (text)
			types.add(ClipDescription.MIMETYPE_TEXT_PLAIN);
		if (uri)
			types.add(ClipDescription.MIMETYPE_TEXT_URILIST);
		return new ClipDescription(null, types.toArray(new String[0]));
	}

	private static ClipData readOutside() {
		long count = nativeCount();
		synchronized (ATLClipboard.class) {
			if (outside != null && outside_count == count)
				return outside;
		}
		String[] host = nativeRead();
		if (host == null)
			return null;
		String text = host[0], html = host[1], uri = host[2];
		if (text == null && html != null)
			text = Html.fromHtml(html).toString(); // an item with HTML has to have text
		ClipData clip = new ClipData(description(html != null, text != null, uri != null),
		                             new ClipData.Item(text, html, null, uri != null ? Uri.parse(uri) : null));
		synchronized (ATLClipboard.class) {
			if (count == nativeCount()) {
				outside = clip;
				outside_count = count;
			}
		}
		return clip;
	}

	public static ClipData getPrimaryClip(ATLLoadedApp app) {
		if (!readAllowed(app))
			return null;
		ClipData clip = own();
		if (clip == null)
			clip = readOutside();
		return clip != null ? copy(clip) : null;
	}

	/** Reads no content, so the person isn't asked. */
	public static ClipDescription getPrimaryClipDescription(ATLLoadedApp app) {
		if (!readAllowed(app))
			return null;
		ClipData clip = own();
		if (clip != null)
			return new ClipDescription(clip.getDescription());
		boolean[] kinds = nativeKinds();
		return any(kinds) ? description(kinds[1], kinds[0], kinds[2]) : null;
	}

	public static boolean hasPrimaryClip(ATLLoadedApp app) {
		return readAllowed(app) && (own() != null || any(nativeKinds()));
	}

	/* Copyright (C) 2008 The Android Open Source Project: hasClipboardText */
	public static boolean hasClipboardText(ATLLoadedApp app) {
		if (!readAllowed(app))
			return false;
		ClipData clip = own();
		if (clip != null) {
			CharSequence text = clip.getItemAt(0).getText();
			return text != null && text.length() > 0;
		}
		boolean[] kinds = nativeKinds();
		return kinds[0] || kinds[1];
	}

	/** The host's count before the change. An app that no host runs isn't watched. */
	public static long watch(ATLLoadedApp app, boolean watch) {
		long count = nativeCount();
		long native_app = ATLLoadedAppManager.nativeApp(app);
		if (native_app != 0)
			nativeWatch(native_app, watch);
		return count;
	}

	// called by C on the watching app's main thread
	private static void hostChanged(ATLLoadedApp app, long count) {
		app.clipboardManager().atlHostChanged(count);
	}
}

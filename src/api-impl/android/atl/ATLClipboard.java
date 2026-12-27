/* SPDX-License-Identifier: MIT AND Apache-2.0 */
/* Portions Copyright (C) 2008 The Android Open Source Project, from
 * services/core/java/com/android/server/clipboard/ClipboardService.java at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
package android.atl;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ContentResolver;
import android.content.Intent;
import android.net.Uri;
import android.os.Parcel;
import android.text.Html;
import android.text.ParcelableSpan;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.SpannedString;
import android.text.style.CharacterStyle;
import android.text.style.ParagraphStyle;
import android.text.style.ReplacementSpan;
import java.util.ArrayList;
import java.util.List;

/**
 * The process's one clipboard service, on the host's clipboard. A clip that an app set is kept whole
 * here while the host's count is still that write's.
 */
public final class ATLClipboard {
	private static Own own; // guarded by the class; no call that may ask the person runs under it
	private static ClipData outside; // the last read of another program's copy, for its count: iOS asks for each read
	private static long outside_count;

	/** A clip that an app set. Other apps get no object of its classes, and the clip outlives its app. */
	private static final class Own {
		final ATLLoadedApp app; // null once it has ended, with clip
		final ClipData clip;
		final ClipData for_others;
		final byte[][] intents; // for_others' whole Intents; null: other apps get no extras
		final long count;

		Own(ATLLoadedApp app, ClipData clip, ClipData for_others, byte[][] intents, long count) {
			this.app = app;
			this.clip = clip;
			this.for_others = for_others;
			this.intents = intents;
			this.count = count;
		}

		ClipData seenBy(ATLLoadedApp reader) {
			return reader == app ? clip : for_others;
		}

		ClipData read(ATLLoadedApp reader) {
			ClipData read = copy(seenBy(reader));
			for (int i = 0; reader != app && i < intents.length; i++) {
				Intent whole = intents[i] != null ? intent(intents[i]) : null;
				if (whole != null) {
					ClipData.Item item = read.getItemAt(i);
					read.setItemAt(i, new ClipData.Item(item.getText(), item.getHtmlText(), whole, item.getUri()));
				}
			}
			return read;
		}
	}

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

	// as on Android only styles go to another process; null for others and for one with an object of the app's
	private static Object styleOf(Object span) {
		Object style = span instanceof CharacterStyle ? ((CharacterStyle)span).getUnderlying() : span;
		if (!(style instanceof CharacterStyle || style instanceof ParagraphStyle || style instanceof ParcelableSpan) ||
		    style instanceof ReplacementSpan || style.getClass().getClassLoader() != ATLClipboard.class.getClassLoader())
			return null;
		boolean wraps = style instanceof CharacterStyle && ((CharacterStyle)style).getUnderlying() != style;
		return wraps ? null : style;
	}

	private static CharSequence forOthers(CharSequence text) {
		if (!(text instanceof Spanned))
			return text != null ? text.toString() : null;
		Spanned from = (Spanned)text;
		SpannableString kept = new SpannableString(text.toString());
		for (Object span : from.getSpans(0, from.length(), Object.class)) {
			Object style = styleOf(span);
			if (style != null) // wrapped when it is there already: setSpan would move it
				kept.setSpan(kept.getSpanStart(style) < 0 ? style : CharacterStyle.wrap((CharacterStyle)style), from.getSpanStart(span),
				             from.getSpanEnd(span), from.getSpanFlags(span));
		}
		return new SpannedString(kept);
	}

	private static ClipData forOthers(ClipData clip) {
		ClipDescription own = clip.getDescription();
		String[] types = new String[own.getMimeTypeCount()];
		for (int i = 0; i < types.length; i++)
			types[i] = own.getMimeType(i);
		ClipDescription description = new ClipDescription(forOthers(own.getLabel()), types);
		description.setTimestamp(own.getTimestamp());
		ArrayList<ClipData.Item> items = new ArrayList<>();
		for (int i = 0; i < clip.getItemCount(); i++) {
			ClipData.Item item = clip.getItemAt(i);
			Intent intent = item.getIntent() != null ? item.getIntent().cloneFilter().setFlags(item.getIntent().getFlags()) : null;
			items.add(new ClipData.Item(forOthers(item.getText()), item.getHtmlText(), intent, item.getUri()));
		}
		return new ClipData(description, items);
	}

	// null when it holds a binder or a file, or its app's writeToParcel throws
	private static byte[] parcelled(Intent intent) {
		Parcel parcel = Parcel.obtain();
		try {
			intent.writeToParcel(parcel, 0);
			return parcel.marshall();
		} catch (RuntimeException e) {
			return null;
		} finally {
			parcel.recycle();
		}
	}

	// null when the reader lacks a class of the extras: ATL's Bundle reads them all at once
	private static Intent intent(byte[] parcelled) {
		Parcel parcel = Parcel.obtain();
		try {
			parcel.unmarshall(parcelled, 0, parcelled.length);
			parcel.setDataPosition(0);
			return Intent.CREATOR.createFromParcel(parcel);
		} catch (RuntimeException e) {
			return null;
		} finally {
			parcel.recycle();
		}
	}

	// the clip an app set, while nobody else copied since
	private static synchronized Own own() {
		return own != null && own.count == nativeCount() ? own : null;
	}

	private static void appEnded(ATLLoadedApp app) {
		synchronized (ATLClipboard.class) {
			if (own != null && own.app == app)
				own = new Own(null, null, own.for_others, own.intents, own.count);
		}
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
		byte[][] intents = new byte[kept.getItemCount()][];
		for (int i = 0; i < intents.length; i++) {
			Intent intent = kept.getItemAt(i).getIntent();
			intents[i] = intent != null ? parcelled(intent) : null;
		}
		ClipData for_others = forOthers(kept);
		synchronized (ATLClipboard.class) {
			long count = nativeWrite(hostText(first), first.getHtmlText(), uri);
			boolean ended = app.hasEnded(); // a thread left over: appEnded was here already
			own = new Own(ended ? null : app, ended ? null : kept, for_others, intents, count);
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
		Own own = own();
		if (own != null)
			return own.read(app);
		ClipData clip = readOutside();
		return clip != null ? copy(clip) : null;
	}

	/** Reads no content, so the person isn't asked. */
	public static ClipDescription getPrimaryClipDescription(ATLLoadedApp app) {
		if (!readAllowed(app))
			return null;
		Own own = own();
		if (own != null)
			return new ClipDescription(own.seenBy(app).getDescription());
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
		Own own = own();
		if (own != null) {
			CharSequence text = own.seenBy(app).getItemAt(0).getText();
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

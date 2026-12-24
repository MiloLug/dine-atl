/*
 * Portions Copyright (C) 2013, 2016 The Android Open Source Project, from packages/apps/DocumentsUI:
 * src/com/android/documentsui/base/State.java, src/com/android/documentsui/picker/PickActivity.java
 * and src/com/android/documentsui/picker/ActionHandler.java at android-security-10.0.0_r75; the
 * rest is ATL's.
 */

package android.atl;

import android.app.Activity;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.Parcelable;
import android.util.Slog;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * @hide The host's activities, package "atl": what the shell slot opens and shares, as
 * PackageManager answers them and as startActivity starts them. Each entry is there only while the
 * shell says the host takes the intent.
 */
public final class ATLShell {
	private static final String TAG = "ATLShell";
	private static final String DISPLAY_NAME = "_display_name"; // OpenableColumns.DISPLAY_NAME
	public static final String PACKAGE = "atl";
	/** Links the host opens. */
	public static final String BROWSER = "atl.browser";
	/** Files the host opens. */
	public static final String VIEWER = "atl.viewer";
	/** Text and files the host shares. */
	public static final String SHARE = "atl.share";
	/** The host's file picker, as DocumentsUI. */
	public static final String PICKER = "atl.picker";
	private static final String[] ENTRIES = {BROWSER, VIEWER, SHARE, PICKER};
	private static final String[] LINK_CATEGORIES = {Intent.CATEGORY_DEFAULT, Intent.CATEGORY_BROWSABLE};

	/** The shell slot's shell_pick kinds. */
	static final int PICK_OPEN = 0, PICK_CREATE = 1;
	private static final AtomicLong last_request = new AtomicLong();
	private static final HashMap<Long, Pick> picks = new HashMap<>(); // under its own lock

	// the actions AOSP's browser, email, messaging and dialer apps take for the schemes they open
	private static final String[] LINK_ACTIONS = {Intent.ACTION_VIEW, Intent.ACTION_SENDTO, Intent.ACTION_DIAL};
	// AOSP Browser2's typed filter (packages/apps/Browser2, android-security-10.0.0_r75)
	private static final String[] BROWSER_TYPES = {"text/html", "text/plain", "application/xhtml+xml", "application/vnd.wap.xhtml+xml"};
	// where the host's sheet or picker plays Android's chooser or DocumentsUI: the host comes first
	private static final List<String> HOST_FIRST = Arrays.asList(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE,
	    Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_GET_CONTENT, Intent.ACTION_CREATE_DOCUMENT, Intent.ACTION_OPEN_DOCUMENT_TREE);

	private ATLShell() {}

	private static native boolean nativeOpensScheme(String scheme);
	private static native boolean nativeOpensFiles();
	private static native void nativeOpenUri(long app, String uri);
	private static native void nativeOpenFile(long app, String path, String mime);
	private static native boolean nativeShares();
	// false: the app ended and nothing shows
	private static native boolean nativePick(long app, long request, int kind, String[] mimes, String name, boolean multiple, int modes);
	// a file per index of paths, names and mimes (null: unknown)
	private static native void nativeShare(long app, String text, String subject, String[] paths, String[] names, String[] mimes);
	// the path of the regular file fd is open on; null for a pipe, a socket or a deleted file
	static native String nativeFdPath(int fd);

	/** Whether the host's entries come before every package's for the action. */
	public static boolean hostFirst(String action) {
		return HOST_FIRST.contains(action);
	}

	private static IntentFilter filter(String[] actions, String[] categories, String[] schemes, String[] types) {
		IntentFilter filter = new IntentFilter();
		for (String action : actions)
			filter.addAction(action);
		for (String category : categories)
			filter.addCategory(category);
		for (String scheme : schemes)
			filter.addDataScheme(scheme);
		try {
			for (String type : types)
				filter.addDataType(type);
		} catch (IntentFilter.MalformedMimeTypeException e) {
			throw new IllegalArgumentException(e);
		}
		return filter;
	}

	private static List<IntentFilter> filters(String name, String scheme) {
		List<IntentFilter> filters = new ArrayList<>();
		if (BROWSER.equals(name) && scheme != null && nativeOpensScheme(scheme)) {
			filters.add(filter(LINK_ACTIONS, LINK_CATEGORIES, new String[] {scheme}, new String[0]));
			if (scheme.equals("http") || scheme.equals("https"))
				filters.add(filter(new String[] {Intent.ACTION_VIEW}, LINK_CATEGORIES, new String[] {scheme}, BROWSER_TYPES));
		} else if (VIEWER.equals(name) && nativeOpensFiles()) {
			String[] schemes = {"file", "content"};
			filters.add(filter(new String[] {Intent.ACTION_VIEW}, LINK_CATEGORIES, schemes, new String[0]));
			filters.add(filter(new String[] {Intent.ACTION_VIEW}, LINK_CATEGORIES, schemes, new String[] {"*/*"}));
		} else if (SHARE.equals(name) && nativeShares()) {
			// untyped too: ATL unwraps Intent.createChooser, whose chooser starts for any SEND on Android
			String[] actions = {Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE};
			filters.add(filter(actions, LINK_CATEGORIES, new String[0], new String[0]));
			filters.add(filter(actions, LINK_CATEGORIES, new String[0], new String[] {"*/*"}));
		} else if (PICKER.equals(name)) {
			// AOSP DocumentsUI's PickActivity filters (packages/apps/DocumentsUI AndroidManifest.xml)
			String[] categories = {Intent.CATEGORY_DEFAULT, Intent.CATEGORY_OPENABLE};
			for (String action : new String[] {Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_CREATE_DOCUMENT, Intent.ACTION_GET_CONTENT})
				filters.add(filter(new String[] {action}, categories, new String[0], new String[] {"*/*"}));
			filters.add(filter(new String[] {Intent.ACTION_OPEN_DOCUMENT_TREE}, new String[] {Intent.CATEGORY_DEFAULT}, new String[0], new String[0]));
		}
		return filters;
	}

	/**
	 * The host's entries whose filters match the intent, as PackageManager.query's: only the one
	 * named, when name isn't null. resolvedType: the intent's type as PackageManager resolved it.
	 */
	public static List<ResolveInfo> query(Intent intent, String resolvedType, boolean withFilter, String name) {
		List<ResolveInfo> infos = new ArrayList<>();
		String scheme = intent.getScheme();
		for (String entry : ENTRIES) {
			if (name != null && !name.equals(entry))
				continue;
			int best = -1;
			IntentFilter matched = null;
			for (IntentFilter filter : filters(entry, scheme)) {
				int match = filter.match(intent.getAction(), resolvedType, scheme, intent.getData(), intent.getCategories(), TAG);
				if (match > best) {
					best = match;
					matched = filter;
				}
			}
			if (matched == null)
				continue;
			ResolveInfo info = new ResolveInfo();
			info.activityInfo = new ActivityInfo();
			info.activityInfo.name = entry;
			info.activityInfo.packageName = PACKAGE;
			info.activityInfo.exported = true;
			info.activityInfo.applicationInfo = new ApplicationInfo();
			info.activityInfo.applicationInfo.packageName = PACKAGE;
			info.filter = withFilter ? matched : null;
			info.priority = 0;
			info.isDefault = true;
			info.match = best;
			infos.add(info);
		}
		return infos;
	}

	/**
	 * Starts the host entry name, one query answered for the intent, on the app's main thread: now
	 * when called there, else posted.
	 */
	public static void start(Context context, ATLLoadedApp app, String name, Intent intent) {
		Runnable open = () -> {
			if (BROWSER.equals(name))
				nativeOpenUri(app.native_app, intent.getData().toString());
			else if (VIEWER.equals(name))
				openFile(context, app, intent);
			else
				share(context, app, intent);
		};
		if (Looper.myLooper() == context.getMainLooper())
			open.run();
		else
			new Handler(context.getMainLooper()).post(open);
	}

	private static final class Pick {
		final ATLLoadedApp app;
		Activity caller; // null: nobody takes the result
		final int requestCode;
		final int modes; // the result's FLAG_GRANT_* flags
		final String[] mimes;
		final Consumer<String> done; // instead of a caller: the first path, null when cancelled

		Pick(ATLLoadedApp app, Activity caller, int requestCode, int modes, String[] mimes, Consumer<String> done) {
			this.app = app;
			this.caller = caller;
			this.requestCode = requestCode;
			this.modes = modes;
			this.mimes = mimes;
			this.done = done;
		}
	}

	/**
	 * Starts the host's picker for an intent resolution gave atl.picker, on the app's main thread; the
	 * result reaches caller (null: nobody) as DocumentsUI's, posted.
	 */
	public static void pick(Context context, ATLLoadedApp app, Intent intent, Activity caller, int requestCode) {
		String action = intent.getAction();
		if (Intent.ACTION_OPEN_DOCUMENT_TREE.equals(action)) {
			Slog.w(TAG, "a folder pick answers RESULT_CANCELED until ATL-103 (a tree URI needs a DocumentsProvider): " + intent);
			if (caller != null)
				new Handler(context.getMainLooper()).post(() -> caller.dispatchActivityResult(requestCode, Activity.RESULT_CANCELED, null));
			return;
		}
		/* Copyright (C) 2013 The Android Open Source Project: DocumentsUI's State.initAcceptMimes,
		 * PickActivity.includeState's default type and ActionHandler.onPickFinished's flags */
		String[] extra = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES);
		List<String> accept = new ArrayList<>();
		// null also for an extra of another type; DocumentsUI fails on it and on null types in its own process
		for (String mime : extra != null ? extra : new String[] {intent.getType() == null ? "*/*" : intent.getType()}) {
			if (mime != null)
				accept.add(mime);
		}
		String[] mimes = accept.toArray(new String[0]);
		int modes = Intent.ACTION_GET_CONTENT.equals(action) ? Intent.FLAG_GRANT_READ_URI_PERMISSION
		                                                     : Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;
		boolean create = Intent.ACTION_CREATE_DOCUMENT.equals(action);
		String title = intent.getStringExtra(Intent.EXTRA_TITLE);
		String name = !create ? null : title != null && !title.isEmpty() ? title : "untitled";
		boolean multiple = !create && intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false);
		Pick pick = new Pick(app, caller, requestCode, caller != null ? modes : 0, mimes, null);
		onMain(context.getMainLooper(), () -> ask(pick, create ? PICK_CREATE : PICK_OPEN, name, multiple));
	}

	/**
	 * One existing file from the host's picker, for ATL's own providers: done gets its path, null when
	 * cancelled, on the app's main thread.
	 */
	public static void pickFile(ATLLoadedApp app, Looper mainLooper, Consumer<String> done) {
		Pick pick = new Pick(app, null, 0, Intent.FLAG_GRANT_READ_URI_PERMISSION, new String[] {"*/*"}, done);
		onMain(mainLooper, () -> ask(pick, PICK_OPEN, null, false));
	}

	private static void onMain(Looper mainLooper, Runnable run) {
		if (Looper.myLooper() == mainLooper)
			run.run();
		else
			new Handler(mainLooper).post(run);
	}

	private static void ask(Pick pick, int kind, String name, boolean multiple) {
		long request = last_request.incrementAndGet();
		synchronized (picks) {
			picks.put(request, pick);
		}
		if (!nativePick(pick.app.native_app, request, kind, pick.mimes, name, multiple, pick.modes)) {
			synchronized (picks) {
				picks.remove(request);
			}
			if (pick.done != null)
				pick.done.accept(null);
		}
	}

	/** The app's picks end with it: no result reaches their callers, a waiting pickFile gets null. */
	public static void appEnded(ATLLoadedApp app) {
		List<Pick> ended = new ArrayList<>();
		synchronized (picks) {
			for (Iterator<Pick> it = picks.values().iterator(); it.hasNext();) {
				Pick pick = it.next();
				if (pick.app == app) {
					ended.add(pick);
					it.remove();
				}
			}
		}
		for (Pick pick : ended) {
			if (pick.done != null)
				pick.done.accept(null);
		}
	}

	/** A recreated activity answers the picks its old instance waits for. */
	public static void recreated(Activity old, Activity now) {
		synchronized (picks) {
			for (Pick pick : picks.values()) {
				if (pick.caller == old)
					pick.caller = now;
			}
		}
	}

	// called by native code on the app's main thread, once per request: the grants of the files picked
	private static void picked(long request, long[] ids, String[] paths) {
		Pick pick;
		synchronized (picks) {
			pick = picks.remove(request);
		}
		if (pick == null)
			return;
		if (pick.done != null) {
			pick.done.accept(paths.length > 0 ? paths[0] : null);
			return;
		}
		if (pick.caller == null)
			return;
		if (pick.caller.isDestroyed()) {
			Slog.w(TAG, "a pick's result for " + pick.caller + " dropped: it's destroyed");
			return;
		}
		if (ids.length == 0) {
			pick.caller.dispatchActivityResult(pick.requestCode, Activity.RESULT_CANCELED, null);
			return;
		}
		/* Copyright (C) 2016 The Android Open Source Project: DocumentsUI's ActionHandler.onPickFinished */
		Intent data = new Intent();
		if (ids.length == 1) {
			data.setData(ATLPickedFiles.uriOf(ids[0], paths[0]));
		} else {
			ClipData clip = new ClipData(null, pick.mimes, new ClipData.Item(ATLPickedFiles.uriOf(ids[0], paths[0])));
			for (int i = 1; i < ids.length; i++)
				clip.addItem(new ClipData.Item(ATLPickedFiles.uriOf(ids[i], paths[i])));
			data.setClipData(clip);
		}
		data.addFlags(pick.modes);
		pick.caller.dispatchActivityResult(pick.requestCode, Activity.RESULT_OK, data);
	}

	private static void openFile(Context context, ATLLoadedApp app, Intent intent) {
		String mime = intent.resolveType(context);
		hostFiles(context, Collections.singletonList(intent.getData()), files -> {
			if (!files.isEmpty())
				nativeOpenFile(app.native_app, files.get(0).path, mime);
		});
	}

	private static void share(Context context, ATLLoadedApp app, Intent intent) {
		List<Uri> streams = new ArrayList<>();
		if (Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) {
			ArrayList<Parcelable> list = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
			for (int i = 0; list != null && i < list.size(); i++) {
				if (list.get(i) instanceof Uri)
					streams.add((Uri)list.get(i));
			}
		} else if (intent.getParcelableExtra(Intent.EXTRA_STREAM) instanceof Uri) {
			streams.add((Uri)intent.getParcelableExtra(Intent.EXTRA_STREAM));
		}
		CharSequence text = text(intent);
		CharSequence subject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT);
		String type = intent.resolveType(context);
		hostFiles(context, streams, files -> {
			if (text == null && files.isEmpty()) {
				Slog.w(TAG, "nothing to share in " + intent);
				return;
			}
			String[] paths = new String[files.size()], names = new String[files.size()], mimes = new String[files.size()];
			for (int i = 0; i < files.size(); i++) {
				HostFile file = files.get(i);
				paths[i] = file.path;
				names[i] = file.name;
				mimes[i] = mimeOf(context, file.uri, type);
			}
			nativeShare(app.native_app, text != null ? text.toString() : null, subject != null ? subject.toString() : null, paths, names, mimes);
		});
	}

	// SEND_MULTIPLE's EXTRA_TEXT may be a list, a text per item
	private static CharSequence text(Intent intent) {
		Bundle extras = intent.getExtras();
		Object text = extras != null ? extras.get(Intent.EXTRA_TEXT) : null;
		if (!(text instanceof List))
			return text instanceof CharSequence ? (CharSequence)text : null;
		List<CharSequence> texts = new ArrayList<>();
		for (Object item : (List<?>)text) {
			if (item instanceof CharSequence)
				texts.add((CharSequence)item);
		}
		return texts.isEmpty() ? null : String.join("\n", texts);
	}

	private static String mimeOf(Context context, Uri uri, String type) {
		String mime = ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()) ? context.getContentResolver().getType(uri) : null;
		return mime != null ? mime : type != null && !type.contains("*") ? type : null;
	}

	private static final class HostFile {
		final Uri uri;
		final String path;
		final String name;

		HostFile(Uri uri, String path, String name) {
			this.uri = uri;
			this.path = path;
			this.name = name;
		}
	}

	/* The host's files for uris, in their order, without those that don't open. Called on the main
	 * thread; done runs there. */
	private static void hostFiles(Context context, List<Uri> uris, Consumer<List<HostFile>> done) {
		HostFile[] files = new HostFile[uris.size()];
		ParcelFileDescriptor[] piped = new ParcelFileDescriptor[uris.size()];
		String[] copyNames = new String[uris.size()];
		Set<String> taken = new HashSet<>();
		boolean copies = false;
		for (int i = 0; i < files.length; i++) {
			Uri uri = uris.get(i);
			if (ContentResolver.SCHEME_FILE.equals(uri.getScheme())) {
				File file = uri.getPath() != null ? new File(uri.getPath()) : null;
				if (file != null && file.isFile() && file.canRead())
					files[i] = new HostFile(uri, file.getPath(), fileName(file.getName()));
				else
					Slog.w(TAG, "can't open " + uri + " for the host: no readable file");
				continue;
			}
			ParcelFileDescriptor fd;
			try {
				fd = context.getContentResolver().openFileDescriptor(uri, "r");
			} catch (IOException | RuntimeException e) {
				Slog.w(TAG, "can't open " + uri + " for the host: " + e);
				continue;
			}
			if (fd == null) {
				Slog.w(TAG, "no file for " + uri);
				continue;
			}
			String path = nativeFdPath(fd.getFd());
			if (path != null) {
				files[i] = new HostFile(uri, path, displayName(context, uri));
				close(fd);
				continue;
			}
			piped[i] = fd;
			copyNames[i] = unique(displayName(context, uri), taken);
			copies = true;
		}
		if (!copies) {
			done.accept(present(files));
			return;
		}
		// a provider may write its pipe from the main thread: the copies run off it
		new Thread(() -> {
			for (int i = 0; i < files.length; i++) {
				if (piped[i] == null)
					continue;
				try {
					files[i] = new HostFile(uris.get(i), copy(context, piped[i], copyNames[i]), copyNames[i]);
				} catch (IOException | RuntimeException e) {
					Slog.w(TAG, "can't copy " + uris.get(i) + " for the host", e);
				} finally {
					close(piped[i]);
				}
			}
			new Handler(context.getMainLooper()).post(() -> done.accept(present(files)));
		}, "ATLShell copy").start();
	}

	private static List<HostFile> present(HostFile[] files) {
		List<HostFile> present = new ArrayList<>();
		for (HostFile file : files) {
			if (file != null)
				present.add(file);
		}
		return present;
	}

	// a name no earlier copy of the same call took: "a (1).txt" after "a.txt"
	private static String unique(String name, Set<String> taken) {
		int dot = name.lastIndexOf('.');
		String base = dot > 0 ? name.substring(0, dot) : name, extension = dot > 0 ? name.substring(dot) : "";
		String unique = name;
		for (int n = 1; !taken.add(unique); n++)
			unique = base + " (" + n + ")" + extension;
		return unique;
	}

	private static void close(ParcelFileDescriptor fd) {
		try {
			fd.close();
		} catch (IOException e) {
			Slog.w(TAG, "close", e);
		}
	}

	// the file's name for a copy: the provider's display name, else the URI's last segment
	private static String displayName(Context context, Uri uri) {
		String name = null;
		try (Cursor cursor = context.getContentResolver().query(uri, new String[] {DISPLAY_NAME}, null, null, null)) {
			if (cursor != null && cursor.moveToFirst())
				name = cursor.getString(0);
		} catch (RuntimeException e) {
			Slog.w(TAG, "no display name for " + uri, e);
		}
		if (name == null)
			name = uri.getLastPathSegment();
		return fileName(name != null ? new File(name).getName() : "");
	}

	private static String fileName(String name) {
		return name.isEmpty() || name.equals("..") ? "file" : name;
	}

	/* A stream with no file behind it (a pipe) goes to cache/atl-shell/<name> for the host to read.
	 * The rename keeps a copy the host still reads whole when the name is opened again. */
	private static String copy(Context context, ParcelFileDescriptor fd, String name) throws IOException {
		File dir = new File(context.getCacheDir(), "atl-shell");
		if (!dir.isDirectory() && !dir.mkdirs())
			throw new IOException("can't make " + dir);
		File part = File.createTempFile("copy", null, dir);
		try (InputStream in = new FileInputStream(fd.getFileDescriptor()); OutputStream out = new FileOutputStream(part)) {
			byte[] buffer = new byte[8192];
			for (int n; (n = in.read(buffer)) > 0;)
				out.write(buffer, 0, n);
		}
		File file = new File(dir, name);
		if (!part.renameTo(file)) {
			part.delete();
			throw new IOException("can't move the copy to " + file);
		}
		return file.getPath();
	}
}

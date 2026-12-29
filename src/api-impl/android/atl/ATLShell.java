/* SPDX-License-Identifier: MIT AND Apache-2.0 */
/* Portions Copyright (C) 2015 The Android Open Source Project, from
 * packages/apps/Browser2's and packages/apps/DocumentsUI's AndroidManifest.xml and DocumentsUI's
 * src/com/android/documentsui/picker/ActionHandler.java and base/State.java at android-security-10.0.0_r75, Apache License 2.0; see licensing/AOSP.md. */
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
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.util.Log;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** The host's own activities, as if a package "atl" had them: links, files, sharing, picking. */
public final class ATLShell {
	private static final String TAG = "ATLShell";
	public static final String PACKAGE = "atl";
	public static final String BROWSER = "atl.browser";
	public static final String VIEWER = "atl.viewer";
	public static final String SHARE = "atl.share";
	public static final String PICKER = "atl.picker";
	static final int PICK_OPEN = 0; // enum shell_pick_kind
	static final int PICK_CREATE = 1;

	private static final String ANY_TYPE = "*/*";
	private static final String[] BROWSER_TYPES = {"text/html", "text/plain", "application/xhtml+xml", "application/vnd.wap.xhtml+xml"};
	private static final int GRANT_READ = Intent.FLAG_GRANT_READ_URI_PERMISSION;
	private static final int GRANT_DOCUMENT = GRANT_READ | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;

	// a pick the host hasn't answered
	private static final class Request {
		final ATLLoadedApp app;
		Activity caller; // null: nobody asked for a result
		int code;
		int grant;
		String[] types;
		Consumer<String> paths; // pickFile's; null for an activity's pick

		Request(ATLLoadedApp app) {
			this.app = app;
		}
	}

	private static final Map<Long, Request> requests = new HashMap<>(); // guarded by itself, with last_request
	private static long last_request;
	private static final Map<ATLLoadedApp, Integer> copies = new HashMap<>(); // guarded by itself: an app's copy directories so far

	private ATLShell() {}

	private static native boolean nativeOpensScheme(String scheme);
	private static native boolean nativeOpensFiles();
	private static native boolean nativeShares();
	private static native void nativeOpenUri(long app, String uri);
	private static native void nativeOpenFile(long app, String path, String mime);
	private static native void nativeShare(long app, String text, String subject, String[] paths, String[] names, String[] mimes);
	/** False when the app ended: nothing shows, picked isn't called. */
	private static native boolean nativePick(long app, long request, int kind, String[] mimes, String name, boolean multiple, int modes);
	/** The path of the regular file behind fd; null for none. */
	static native String nativeFdPath(int fd);

	private static IntentFilter filter(String[] actions, String category, String... types) {
		IntentFilter filter = new IntentFilter();
		for (String action : actions)
			filter.addAction(action);
		filter.addCategory(Intent.CATEGORY_DEFAULT);
		filter.addCategory(category);
		try {
			for (String type : types)
				filter.addDataType(type);
		} catch (IntentFilter.MalformedMimeTypeException e) {
			throw new IllegalArgumentException(e);
		}
		return filter;
	}

	private static IntentFilter schemes(IntentFilter filter, String... schemes) {
		for (String scheme : schemes)
			filter.addDataScheme(scheme);
		return filter;
	}

	/* Copyright (C) 2015 The Android Open Source Project: the filters of Browser2 and of DocumentsUI's PickActivity */
	private static List<IntentFilter> filters(String entry, Intent intent) {
		if (entry.equals(VIEWER)) {
			if (!nativeOpensFiles())
				return Collections.emptyList();
			String[] view = {Intent.ACTION_VIEW};
			return Arrays.asList(schemes(filter(view, Intent.CATEGORY_BROWSABLE), "file", "content"),
			                     schemes(filter(view, Intent.CATEGORY_BROWSABLE, ANY_TYPE), "file", "content"));
		}
		if (entry.equals(BROWSER)) {
			String scheme = intent.getScheme() != null ? intent.getScheme().toLowerCase(Locale.ROOT) : null;
			if (scheme == null || !nativeOpensScheme(scheme))
				return Collections.emptyList();
			IntentFilter untyped = schemes(filter(new String[] {Intent.ACTION_VIEW, Intent.ACTION_SENDTO, Intent.ACTION_DIAL}, Intent.CATEGORY_BROWSABLE), scheme);
			if (!scheme.equals("http") && !scheme.equals("https"))
				return Collections.singletonList(untyped);
			return Arrays.asList(untyped, schemes(filter(new String[] {Intent.ACTION_VIEW}, Intent.CATEGORY_BROWSABLE, BROWSER_TYPES), scheme));
		}
		if (entry.equals(SHARE)) {
			if (!nativeShares())
				return Collections.emptyList();
			String[] send = {Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE};
			return Arrays.asList(filter(send, Intent.CATEGORY_BROWSABLE), filter(send, Intent.CATEGORY_BROWSABLE, ANY_TYPE));
		}
		String[] documents = {Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_CREATE_DOCUMENT, Intent.ACTION_GET_CONTENT};
		return Arrays.asList(filter(documents, Intent.CATEGORY_OPENABLE, ANY_TYPE),
		                     filter(new String[] {Intent.ACTION_OPEN_DOCUMENT_TREE}, Intent.CATEGORY_OPENABLE));
	}

	private static ActivityInfo activityInfo(String entry) {
		ActivityInfo info = new ActivityInfo();
		info.applicationInfo = new ApplicationInfo();
		info.applicationInfo.packageName = info.applicationInfo.processName = PACKAGE;
		info.packageName = info.processName = PACKAGE;
		info.name = entry;
		info.exported = true;
		return info;
	}

	/** As PackageManager's query, for the entries that the host takes now; className names one, null for all. */
	public static List<ResolveInfo> query(Intent intent, String resolvedType, boolean withFilter, String className) {
		List<ResolveInfo> infos = new ArrayList<>();
		for (String entry : new String[] {VIEWER, BROWSER, SHARE, PICKER}) {
			if (className != null && !className.equals(entry))
				continue;
			for (IntentFilter filter : filters(entry, intent)) {
				int match = filter.match(intent.getAction(), resolvedType, intent.getScheme(), intent.getData(), intent.getCategories(), TAG);
				if (match < 0)
					continue;
				ResolveInfo info = new ResolveInfo();
				info.activityInfo = activityInfo(entry);
				info.filter = withFilter ? filter : null;
				info.match = match;
				info.isDefault = true;
				infos.add(info);
				break;
			}
		}
		return infos;
	}

	/** Whether the host stands for Android's own chooser, which apps' activities don't come before. */
	public static boolean hostFirst(String action) {
		return Intent.ACTION_SEND.equals(action) || Intent.ACTION_SEND_MULTIPLE.equals(action) || Intent.ACTION_OPEN_DOCUMENT.equals(action) ||
		       Intent.ACTION_CREATE_DOCUMENT.equals(action) || Intent.ACTION_GET_CONTENT.equals(action) || Intent.ACTION_OPEN_DOCUMENT_TREE.equals(action);
	}

	private static void onMain(Context context, Runnable run) {
		Looper main = context.getMainLooper();
		if (Looper.myLooper() == main)
			run.run();
		else
			new Handler(main).post(run);
	}

	/** Starts the entry that query gave for the intent; the picker's is pick. */
	public static void start(Context context, ATLLoadedApp app, String entry, Intent intent) {
		Intent started = new Intent(intent); // the app may change its own after the call
		onMain(context, () -> {
			if (entry.equals(BROWSER))
				nativeOpenUri(ATLLoadedAppManager.nativeApp(app), link(started));
			else if (entry.equals(VIEWER))
				view(context, app, started);
			else
				share(context, app, started);
		});
	}

	private static void addField(StringBuilder uri, String name, String value) {
		if (value == null || value.isEmpty())
			return;
		int query = uri.indexOf("?");
		if (query >= 0 && uri.substring(query).toLowerCase(Locale.ROOT).matches("(?s).*[?&]" + name + "=.*"))
			return; // the link's own field stays
		uri.append(query < 0 ? '?' : '&').append(name).append('=').append(Uri.encode(value));
	}

	private static String addresses(Intent intent, String extra) {
		String[] addresses = intent.getStringArrayExtra(extra);
		if (addresses == null)
			return null;
		StringBuilder list = new StringBuilder();
		for (String address : addresses)
			if (address != null)
				list.append(list.length() > 0 ? "," : "").append(address);
		return list.toString();
	}

	// Android's mail and message apps read these extras; the host's apps get the link only
	private static String link(Intent intent) {
		StringBuilder uri = new StringBuilder(intent.getDataString());
		if (!Intent.ACTION_SENDTO.equals(intent.getAction()))
			return uri.toString();
		CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
		String body = text != null ? text.toString() : null;
		String scheme = intent.getScheme().toLowerCase(Locale.ROOT);
		if (scheme.equals("mailto")) {
			CharSequence subject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT);
			addField(uri, "to", addresses(intent, Intent.EXTRA_EMAIL));
			addField(uri, "cc", addresses(intent, Intent.EXTRA_CC));
			addField(uri, "bcc", addresses(intent, Intent.EXTRA_BCC));
			addField(uri, "subject", subject != null ? subject.toString() : null);
			addField(uri, "body", body);
		} else if (scheme.equals("sms")) {
			String sms_body = intent.getStringExtra("sms_body");
			addField(uri, "body", sms_body != null ? sms_body : body);
		}
		return uri.toString();
	}

	// one URI's file for the host
	private static final class HostFile {
		String path; // null until the stream is copied
		String name;
		String mime;
		AssetFileDescriptor stream; // a stream to copy; null for a file
	}

	private static String wholeType(String type) {
		return type != null && !type.contains("*") ? type : null;
	}

	private static String displayName(ContentResolver resolver, Uri uri) {
		String name = null;
		try (Cursor cursor = resolver.query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
			int column = cursor != null ? cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME) : -1;
			if (column >= 0 && cursor.moveToFirst())
				name = cursor.getString(column);
		} catch (RuntimeException e) {
			Log.w(TAG, "no display name for " + uri, e);
		}
		if (name == null)
			name = uri.getLastPathSegment();
		name = name != null ? new File(name).getName() : ""; // a provider's name is no path
		return name.isEmpty() || name.equals(".") || name.equals("..") ? "file" : name;
	}

	/** Null, logged, for a URI that can't be opened. */
	private static HostFile hostFile(Context context, Uri uri, String type) {
		HostFile file = new HostFile();
		file.mime = type;
		if (ContentResolver.SCHEME_FILE.equals(uri.getScheme())) {
			file.path = uri.getPath();
			if (file.path == null || !new File(file.path).isFile() || !new File(file.path).canRead()) {
				Log.w(TAG, "can't open " + uri);
				return null;
			}
			file.name = new File(file.path).getName();
			return file;
		}
		ContentResolver resolver = context.getContentResolver();
		try {
			AssetFileDescriptor stream = resolver.openAssetFileDescriptor(uri, "r");
			if (stream == null)
				throw new FileNotFoundException("the provider gave nothing");
			long length = stream.getDeclaredLength();
			boolean whole = stream.getStartOffset() == 0 &&
			                (length == AssetFileDescriptor.UNKNOWN_LENGTH || length == stream.getParcelFileDescriptor().getStatSize());
			file.path = whole ? nativeFdPath(stream.getParcelFileDescriptor().getFd()) : null;
			if (file.path != null)
				stream.close();
			else
				file.stream = stream;
			file.name = displayName(resolver, uri);
			return file;
		} catch (IOException | RuntimeException e) {
			Log.w(TAG, "can't open " + uri, e);
			return null;
		}
	}

	private static void deleteTree(File file) {
		File[] files = file.listFiles();
		if (files != null)
			for (File child : files)
				deleteTree(child);
		file.delete();
	}

	// a directory of its own for each open and share: the host may still hold an earlier one's file of that name
	private static File copyDirectory(Context context, ATLLoadedApp app) throws IOException {
		File root = new File(context.getCacheDir(), "atl-shell");
		int number;
		synchronized (copies) {
			if (app.hasEnded()) // a thread left over: appEnded was here, or comes after this
				throw new IOException("the app has ended");
			if (!copies.containsKey(app))
				deleteTree(root); // an earlier run's
			number = copies.merge(app, 1, Integer::sum);
		}
		File directory = new File(root, Integer.toString(number));
		if (!directory.mkdirs())
			throw new IOException("can't make " + directory);
		return directory;
	}

	private static void copy(HostFile file, File directory) throws IOException {
		File target = new File(directory, file.name);
		int dot = file.name.lastIndexOf('.');
		String stem = dot > 0 ? file.name.substring(0, dot) : file.name, extension = dot > 0 ? file.name.substring(dot) : "";
		for (int i = 1; !target.createNewFile(); i++)
			target = new File(directory, stem + " (" + i + ")" + extension);
		try (InputStream in = file.stream.createInputStream(); OutputStream out = new FileOutputStream(target)) {
			byte[] buffer = new byte[64 * 1024];
			for (int n; (n = in.read(buffer)) > 0;)
				out.write(buffer, 0, n);
		}
		file.path = target.getPath();
		file.name = target.getName();
	}

	/**
	 * Runs then on the app's main thread, at once when no file is a stream. The streams are copied on
	 * another thread: the app may write them from its main thread.
	 */
	private static void withPaths(Context context, ATLLoadedApp app, List<HostFile> files, Runnable then) {
		boolean streams = false;
		for (HostFile file : files)
			streams |= file.stream != null;
		if (!streams) {
			then.run();
			return;
		}
		Handler main = new Handler(context.getMainLooper());
		new Thread(() -> {
			File directory = null;
			for (Iterator<HostFile> i = files.iterator(); i.hasNext();) {
				HostFile file = i.next();
				if (file.stream == null)
					continue;
				try (AssetFileDescriptor stream = file.stream) {
					if (directory == null)
						directory = copyDirectory(context, app);
					copy(file, directory);
				} catch (IOException | RuntimeException e) {
					Log.w(TAG, "can't copy " + file.name, e);
					i.remove();
				}
			}
			main.post(then);
		}, "atl-shell copy").start();
	}

	private static void view(Context context, ATLLoadedApp app, Intent intent) {
		HostFile file = hostFile(context, intent.getData(), wholeType(intent.resolveType(context.getContentResolver())));
		if (file == null)
			return;
		List<HostFile> files = new ArrayList<>(Collections.singletonList(file));
		withPaths(context, app, files, () -> {
			if (!files.isEmpty())
				nativeOpenFile(ATLLoadedAppManager.nativeApp(app), file.path, file.mime);
		});
	}

	// SEND_MULTIPLE's extras are lists, SEND's are not; an app may send either
	private static List<?> extras(Intent intent, String name) {
		Object extra = intent.getExtras() != null ? intent.getExtras().get(name) : null;
		return extra instanceof List ? (List<?>)extra : Collections.singletonList(extra);
	}

	private static void share(Context context, ATLLoadedApp app, Intent intent) {
		ContentResolver resolver = context.getContentResolver();
		List<HostFile> files = new ArrayList<>();
		for (Object stream : extras(intent, Intent.EXTRA_STREAM)) {
			if (!(stream instanceof Uri))
				continue;
			Uri uri = (Uri)stream;
			String type = ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()) ? resolver.getType(uri) : null;
			HostFile file = hostFile(context, uri, type != null ? type : wholeType(intent.getType()));
			if (file != null)
				files.add(file);
		}
		StringBuilder text = new StringBuilder();
		for (Object line : extras(intent, Intent.EXTRA_TEXT))
			if (line instanceof CharSequence)
				text.append(text.length() > 0 ? "\n" : "").append(line);
		CharSequence subject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT);
		withPaths(context, app, files, () -> {
			if (files.isEmpty() && text.length() == 0)
				return;
			String[] paths = new String[files.size()], names = new String[files.size()], mimes = new String[files.size()];
			for (int i = 0; i < files.size(); i++) {
				paths[i] = files.get(i).path;
				names[i] = files.get(i).name;
				mimes[i] = files.get(i).mime;
			}
			nativeShare(ATLLoadedAppManager.nativeApp(app), text.length() > 0 ? text.toString() : null,
			            subject != null ? subject.toString() : null, paths, names, mimes);
		});
	}

	/* Copyright (C) 2013 The Android Open Source Project: State.initAcceptMimes */
	private static String[] pickTypes(Intent intent) {
		List<String> types = new ArrayList<>();
		String[] extra = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES);
		if (extra != null)
			for (String type : extra)
				if (type != null)
					types.add(type);
		if (types.isEmpty())
			types.add(intent.getType() != null ? intent.getType() : ANY_TYPE);
		return types.toArray(new String[0]);
	}

	private static long add(Request request) {
		synchronized (requests) {
			requests.put(++last_request, request);
			return last_request;
		}
	}

	/** Shows the host's picker; caller, null for none, gets the result later. */
	public static void pick(Context context, ATLLoadedApp app, Intent intent, Activity caller, int requestCode) {
		Intent asked = new Intent(intent);
		onMain(context, () -> {
			String action = asked.getAction();
			if (Intent.ACTION_OPEN_DOCUMENT_TREE.equals(action)) { // :=general-todo::ATL-103=:
				Log.w(TAG, "a folder pick answers RESULT_CANCELED until ATL-103");
				if (caller != null)
					new Handler(context.getMainLooper()).post(() -> {
						if (!caller.isDestroyed())
							caller.dispatchActivityResult(requestCode, Activity.RESULT_CANCELED, null);
					});
				return;
			}
			boolean create = Intent.ACTION_CREATE_DOCUMENT.equals(action);
			String title = create ? asked.getStringExtra(Intent.EXTRA_TITLE) : null;
			Request request = new Request(app);
			request.caller = caller;
			request.code = requestCode;
			request.grant = caller == null ? 0 : Intent.ACTION_GET_CONTENT.equals(action) ? GRANT_READ : GRANT_DOCUMENT;
			request.types = pickTypes(asked);
			ask(add(request), request, create ? PICK_CREATE : PICK_OPEN, create && title == null ? "untitled" : title,
			    !create && asked.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false));
		});
	}

	private static void ask(long id, Request request, int kind, String name, boolean multiple) {
		synchronized (requests) {
			if (!requests.containsKey(id)) // the app ended
				return;
		}
		if (!nativePick(ATLLoadedAppManager.nativeApp(request.app), id, kind, request.types, name, multiple, request.grant))
			fail(id, request);
	}

	private static void fail(long id, Request request) {
		synchronized (requests) {
			if (requests.remove(id) == null)
				return;
		}
		if (request.paths != null)
			request.paths.accept(null);
	}

	/** Has the person pick one file of any type; path gets it on the app's main thread, whose looper main is, or null, on any once the app ended. */
	public static void pickFile(ATLLoadedApp app, Looper main, Consumer<String> path) {
		Request request = new Request(app);
		request.grant = GRANT_READ | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
		request.types = new String[] {ANY_TYPE};
		request.paths = path;
		long id = add(request);
		if (!new Handler(main).post(() -> ask(id, request, PICK_OPEN, null, false)))
			fail(id, request);
	}

	// called by C on the app's main thread: the grants' ids and paths, none for a cancelled pick
	private static void picked(long request_id, long[] ids, String[] paths) {
		Request request;
		synchronized (requests) {
			request = requests.remove(request_id);
		}
		if (request == null)
			return;
		if (request.paths != null) {
			request.paths.accept(paths.length > 0 ? paths[0] : null);
			return;
		}
		Activity caller = request.caller;
		if (caller == null || caller.isDestroyed())
			return;
		if (ids.length == 0) {
			caller.dispatchActivityResult(request.code, Activity.RESULT_CANCELED, null);
			return;
		}
		Intent data = new Intent().addFlags(request.grant);
		if (ids.length == 1) {
			data.setData(ATLPickedFiles.uriOf(ids[0], paths[0]));
		} else {
			ClipData clip = new ClipData(null, request.types, new ClipData.Item(ATLPickedFiles.uriOf(ids[0], paths[0])));
			for (int i = 1; i < ids.length; i++)
				clip.addItem(new ClipData.Item(ATLPickedFiles.uriOf(ids[i], paths[i])));
			data.setClipData(clip);
		}
		caller.dispatchActivityResult(request.code, Activity.RESULT_OK, data);
	}

	/** The old instance's results go to now, the one that replaces it. */
	public static void recreated(Activity old, Activity now) {
		synchronized (requests) {
			for (Request request : requests.values())
				if (request.caller == old)
					request.caller = now;
		}
		ATLInstallerUi.recreated(old, now);
	}

	/** No answer comes to the app any more: pickFile's callers get null, here since the main thread may be gone. */
	public static void appEnded(ATLLoadedApp app) {
		List<Request> dropped = new ArrayList<>();
		synchronized (requests) {
			for (Iterator<Request> i = requests.values().iterator(); i.hasNext();) {
				Request request = i.next();
				if (request.app != app)
					continue;
				i.remove();
				dropped.add(request);
			}
		}
		synchronized (copies) {
			copies.remove(app);
		}
		ATLInstallerUi.appEnded(app);
		for (Request request : dropped)
			if (request.paths != null)
				request.paths.accept(null);
	}
}

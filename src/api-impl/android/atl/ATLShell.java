package android.atl;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.Slog;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * @hide The host's activities, package "atl": what the shell slot opens, as PackageManager answers
 * them and as startActivity starts them. Each entry is there only while the shell says the host
 * opens the intent.
 */
public final class ATLShell {
	private static final String TAG = "ATLShell";
	private static final String DISPLAY_NAME = "_display_name"; // OpenableColumns.DISPLAY_NAME
	public static final String PACKAGE = "atl";
	/** Links the host opens. */
	public static final String BROWSER = "atl.browser";
	/** Files the host opens. */
	public static final String VIEWER = "atl.viewer";

	// the actions AOSP's browser, email, messaging and dialer apps take for the schemes they open
	private static final String[] LINK_ACTIONS = {Intent.ACTION_VIEW, Intent.ACTION_SENDTO, Intent.ACTION_DIAL};
	// AOSP 10 Browser2's typed filter (packages/apps/Browser2, android-security-10.0.0_r75)
	private static final String[] BROWSER_TYPES = {"text/html", "text/plain", "application/xhtml+xml", "application/vnd.wap.xhtml+xml"};
	// where the host's sheet or picker plays Android's chooser or DocumentsUI: the host comes first
	private static final List<String> HOST_FIRST = Arrays.asList(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE,
	    Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_GET_CONTENT, Intent.ACTION_CREATE_DOCUMENT, Intent.ACTION_OPEN_DOCUMENT_TREE);

	private ATLShell() {}

	private static native boolean nativeOpensScheme(String scheme);
	private static native boolean nativeOpensFiles();
	private static native void nativeOpenUri(long app, String uri);
	private static native void nativeOpenFile(long app, String path, String mime);
	// the path of the regular file fd is open on; null for a pipe, a socket or a deleted file
	private static native String nativeFdPath(int fd);

	/** Whether the host's entries come before every package's for the action. */
	public static boolean hostFirst(String action) {
		return HOST_FIRST.contains(action);
	}

	private static IntentFilter filter(String[] actions, String[] schemes, String[] types) {
		IntentFilter filter = new IntentFilter();
		for (String action : actions)
			filter.addAction(action);
		filter.addCategory(Intent.CATEGORY_DEFAULT);
		filter.addCategory(Intent.CATEGORY_BROWSABLE);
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
			filters.add(filter(LINK_ACTIONS, new String[] {scheme}, new String[0]));
			if (scheme.equals("http") || scheme.equals("https"))
				filters.add(filter(new String[] {Intent.ACTION_VIEW}, new String[] {scheme}, BROWSER_TYPES));
		} else if (VIEWER.equals(name) && nativeOpensFiles()) {
			String[] schemes = {"file", "content"};
			filters.add(filter(new String[] {Intent.ACTION_VIEW}, schemes, new String[0]));
			filters.add(filter(new String[] {Intent.ACTION_VIEW}, schemes, new String[] {"*/*"}));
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
		for (String entry : new String[] {BROWSER, VIEWER}) {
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
			info.serviceInfo = null;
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
			else
				openFile(context, app, intent);
		};
		if (Looper.myLooper() == context.getMainLooper())
			open.run();
		else
			new Handler(context.getMainLooper()).post(open);
	}

	private static void openFile(Context context, ATLLoadedApp app, Intent intent) {
		Uri uri = intent.getData();
		String mime = intent.resolveType(context);
		if ("file".equals(uri.getScheme())) {
			nativeOpenFile(app.native_app, uri.getPath(), mime);
			return;
		}
		ParcelFileDescriptor fd;
		try {
			fd = context.getContentResolver().openFileDescriptor(uri, "r");
		} catch (IOException | RuntimeException e) {
			Slog.w(TAG, "can't open " + uri + " for the host", e);
			return;
		}
		if (fd == null) {
			Slog.w(TAG, "no file for " + uri);
			return;
		}
		String path = nativeFdPath(fd.getFd());
		if (path != null) {
			nativeOpenFile(app.native_app, path, mime);
			close(fd);
			return;
		}
		// a provider may write its pipe from the main thread: the copy runs off it
		String name = displayName(context, uri);
		new Thread(() -> {
			try {
				String copied = copy(context, fd, name);
				new Handler(context.getMainLooper()).post(() -> nativeOpenFile(app.native_app, copied, mime));
			} catch (IOException | RuntimeException e) {
				Slog.w(TAG, "can't copy " + uri + " for the host", e);
			} finally {
				close(fd);
			}
		}, "ATLShell copy").start();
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
		name = name != null ? new File(name).getName() : "";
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

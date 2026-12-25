/* SPDX-License-Identifier: MIT */
package android.atl;

import android.media.MediaDataSource;
import android.os.ParcelFileDescriptor;
import android.system.ErrnoException;
import android.system.Os;
import android.util.Log;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.HttpCookie;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * What an app gives a player to play, as the path or URL the media slot takes: a file for whatever
 * has no path of its own. Made on a thread of the app.
 */
public final class ATLMediaSource {
	private static final String TAG = "ATLMediaSource";
	private static final int BUFFER_SIZE = 64 * 1024;

	// apps whose copies of an earlier process are gone; its lock covers the sweep
	private static final Set<ATLLoadedApp> swept = Collections.newSetFromMap(new WeakHashMap<>());
	private static final Set<ATLMediaSource> open_sources = Collections.newSetFromMap(new WeakHashMap<>()); // its own lock
	private static final Set<String> ignored_headers = Collections.synchronizedSet(new HashSet<>());

	/** The User-Agent for a URL, null for the host's own. */
	public final String user_agent;
	/** For a URL, as Set-Cookie values; null for none. */
	public final String[] cookies;

	private final ATLLoadedApp app = ATLLoadedApp.ofCurrentThreadOrThrow();
	private final String url;
	private final ParcelFileDescriptor file;
	private final long offset, length;
	private final MediaDataSource data;

	private File copy;               // under this, as the rest
	private boolean opening, closed; // open() clears up after a close() that came meanwhile
	private boolean app_ended;       // the app's MediaDataSource isn't called any more

	private ATLMediaSource(String url, String user_agent, String[] cookies, ParcelFileDescriptor file, long offset, long length, MediaDataSource data) {
		this.url = url;
		this.user_agent = user_agent;
		this.cookies = cookies;
		this.file = file;
		this.offset = offset;
		this.length = length;
		this.data = data;
		sweep(app);
		synchronized (open_sources) {
			open_sources.add(this);
		}
	}

	/** The caller keeps fd and may close it at once. length may reach past the file's end. */
	public static ATLMediaSource of(FileDescriptor fd, long offset, long length) throws IOException {
		ParcelFileDescriptor file = ParcelFileDescriptor.dup(fd);
		long size;
		try {
			size = Os.fstat(file.getFileDescriptor()).st_size;
		} catch (ErrnoException e) {
			file.close();
			throw e.rethrowAsIOException();
		}
		if (offset < 0 || length < 0 || offset >= size) {
			file.close();
			throw new IOException("nothing to play at " + offset + " of " + size + " bytes");
		}
		return new ATLMediaSource(null, null, null, file, offset, Math.min(length, size - offset), null);
	}

	public static ATLMediaSource of(MediaDataSource data) {
		return new ATLMediaSource(null, null, null, null, 0, 0, data);
	}

	/** headers and cookies may be null. */
	public static ATLMediaSource ofUrl(String url, Map<String, String> headers, List<HttpCookie> cookies) {
		String user_agent = null;
		List<String> set_cookies = new ArrayList<>();
		if (headers != null) {
			for (Map.Entry<String, String> header : headers.entrySet()) {
				String name = header.getKey(), value = header.getValue();
				if ("User-Agent".equalsIgnoreCase(name)) {
					user_agent = value;
				} else if ("Cookie".equalsIgnoreCase(name) && value != null) {
					for (String pair : value.split(";")) {
						if (!pair.trim().isEmpty())
							set_cookies.add(pair.trim() + "; Path=/");
					}
				} else if (ignored_headers.add(name)) {
					Log.w(TAG, "the header " + name + " isn't sent"); // :=general-todo::ATL-390=:
				}
			}
		}
		if (cookies != null) {
			for (HttpCookie cookie : cookies) {
				if (!cookie.hasExpired())
					set_cookies.add(setCookie(cookie));
			}
		}
		return new ATLMediaSource(url, user_agent, set_cookies.isEmpty() ? null : set_cookies.toArray(new String[0]), null, 0, 0, null);
	}

	private static String setCookie(HttpCookie cookie) {
		return cookie.getName() + "=" + cookie.getValue() + "; Path=" + (cookie.getPath() != null ? cookie.getPath() : "/")
		    + (cookie.getDomain() != null ? "; Domain=" + cookie.getDomain() : "") + (cookie.getSecure() ? "; Secure" : "");
	}

	private static File directory(ATLLoadedApp app) {
		return new File(app.dataDir(), "cache/atl-media");
	}

	private static void sweep(ATLLoadedApp app) {
		synchronized (swept) {
			if (!swept.add(app))
				return;
			File[] left = directory(app).listFiles();
			if (left != null) {
				for (File file : left)
					file.delete();
			}
		}
	}

	/** Once; reads what has to be copied. An IOException also for a close() meanwhile. */
	public String open() throws IOException {
		synchronized (this) {
			if (closed)
				throw new IOException("closed");
			opening = true;
		}
		String path = null;
		try {
			path = pathOrUrl();
		} finally {
			boolean clear;
			synchronized (this) {
				opening = false;
				clear = closed;
				if (path == null)
					deleteCopy();
			}
			if (clear)
				clear();
		}
		synchronized (this) {
			if (closed)
				throw new IOException("closed");
		}
		return path;
	}

	private String pathOrUrl() throws IOException {
		if (url != null) {
			if (url.regionMatches(true, 0, "http://", 0, 7) || url.regionMatches(true, 0, "https://", 0, 8))
				return url;
			throw new IOException("no player for " + url);
		}
		if (file != null && offset == 0 && length >= file.getStatSize()) {
			String path = ATLShell.nativeFdPath(file.getFd());
			if (path != null)
				return path;
		}
		File directory = directory(app);
		directory.mkdirs();
		File target;
		synchronized (this) {
			target = copy = File.createTempFile("source", null, directory);
		}
		try (FileOutputStream out = new FileOutputStream(target)) {
			byte[] buffer = new byte[BUFFER_SIZE];
			long position = 0;
			for (int n; (n = read(position, buffer)) > 0; position += n) {
				synchronized (this) {
					if (closed)
						throw new IOException("closed");
				}
				out.write(buffer, 0, n);
			}
		}
		return target.getPath();
	}

	// 0 or less: the end
	private int read(long position, byte[] buffer) throws IOException {
		if (data != null) {
			int n = data.readAt(position, buffer, 0, buffer.length);
			if (n > buffer.length)
				throw new IOException("readAt gave " + n + " of " + buffer.length + " bytes");
			return n;
		}
		try { // the caller's descriptor has the same file position
			return Os.pread(file.getFileDescriptor(), buffer, 0, (int)Math.min(buffer.length, length - position), offset + position);
		} catch (ErrnoException e) {
			throw e.rethrowAsIOException();
		}
	}

	/** Deletes the copy and closes the app's MediaDataSource; an open() under way does both at its end. */
	public void close() {
		close(false);
	}

	private void close(boolean ended) {
		synchronized (this) {
			if (ended)
				app_ended = true;
			if (closed)
				return;
			closed = true;
			if (opening)
				return;
		}
		clear();
	}

	private void deleteCopy() {
		if (copy != null)
			copy.delete();
		copy = null;
	}

	// after closed was set and open() is through, once
	private void clear() {
		boolean call;
		synchronized (this) {
			deleteCopy();
			call = data != null && !app_ended;
		}
		synchronized (open_sources) {
			open_sources.remove(this);
		}
		try {
			if (file != null)
				file.close();
			if (call)
				data.close();
		} catch (IOException | RuntimeException e) {
			Log.w(TAG, "close failed", e);
		}
	}

	// from C
	public static void appEnded(ATLLoadedApp app) {
		List<ATLMediaSource> sources;
		synchronized (open_sources) {
			sources = new ArrayList<>(open_sources);
		}
		for (ATLMediaSource source : sources) {
			if (source.app == app)
				source.close(true);
		}
	}
}

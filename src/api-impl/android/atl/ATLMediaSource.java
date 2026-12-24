package android.atl;

import android.media.MediaDataSource;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.system.ErrnoException;
import android.system.Os;
import android.system.StructStat;
import android.util.Log;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.HttpCookie;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * An app's media source as the media slot takes it: the path of a file, or an http(s) URL. A
 * descriptor on a whole file becomes that file's path; a part of a file and a MediaDataSource are
 * copied into a file in the app's cache directory, which lives until close().
 */
public final class ATLMediaSource {
	private static final String TAG = "ATLMediaSource";
	private static final String DIR = "atl-media";
	// apps whose leftovers of a killed process are gone
	private static final Set<ATLLoadedApp> swept = Collections.newSetFromMap(new WeakHashMap<>());
	private static final Set<ATLMediaSource> live = Collections.newSetFromMap(new WeakHashMap<>()); // not closed; under itself
	private static final Set<String> ignored_headers = ConcurrentHashMap.newKeySet();

	private final ATLLoadedApp app = ATLLoadedApp.ofCurrentThreadOrThrow();
	private final ParcelFileDescriptor fd; // its own; closed once opened
	private final long offset, length;
	private final MediaDataSource data;
	private final String url;
	/** For a URL; null: the host's own. */
	public final String user_agent;
	/** For a URL: Set-Cookie values; null: none. */
	public final String[] cookies;

	private boolean opening; // under this; its thread then does what close() would
	private volatile boolean closed;
	private volatile boolean app_ended; // its MediaDataSource isn't called any more
	private File copy;

	private ATLMediaSource(ParcelFileDescriptor fd, long offset, long length, MediaDataSource data, String url, String userAgent, String[] cookies) {
		this.fd = fd;
		this.offset = offset;
		this.length = length;
		this.data = data;
		this.url = url;
		this.user_agent = userAgent;
		this.cookies = cookies;
		synchronized (swept) {
			File[] leftovers = swept.add(app) ? dir().listFiles() : null;
			if (leftovers != null)
				for (File leftover : leftovers)
					leftover.delete();
		}
		synchronized (live) {
			live.add(this);
		}
	}

	/** length may reach past the file's end. The caller's descriptor stays its own, and may be closed at once. */
	public static ATLMediaSource of(FileDescriptor fd, long offset, long length) throws IOException {
		long size = stat(fd).st_size;
		// MediaPlayerService's check, which also refuses a pipe
		if (offset >= size)
			throw new IOException("nothing at " + offset + " of " + size + " bytes");
		return new ATLMediaSource(ParcelFileDescriptor.dup(fd), offset, Math.min(length, size - offset), null, null, null, null);
	}

	public static ATLMediaSource of(MediaDataSource data) {
		return new ATLMediaSource(null, 0, 0, data, null, null, null);
	}

	/** Of the headers only User-Agent and Cookie are used (:=general-todo::ATL-390=:). headers and cookies may be null. */
	public static ATLMediaSource ofUrl(String url, Map<String, String> headers, List<HttpCookie> cookies) {
		String userAgent = null;
		List<String> set = new ArrayList<>();
		if (headers != null) {
			for (Map.Entry<String, String> header : headers.entrySet()) {
				String name = header.getKey(), value = header.getValue();
				if ("User-Agent".equalsIgnoreCase(name)) {
					userAgent = value;
				} else if ("Cookie".equalsIgnoreCase(name) && value != null) {
					for (String pair : value.split(";"))
						if (!pair.trim().isEmpty())
							set.add(pair.trim() + "; Path=/");
				} else if (ignored_headers.add(String.valueOf(name))) {
					Log.w(TAG, "not sending the http header " + name);
				}
			}
		}
		if (cookies != null)
			for (HttpCookie cookie : cookies)
				if (!cookie.hasExpired())
					set.add(setCookie(cookie));
		return new ATLMediaSource(null, 0, 0, null, url, userAgent, set.isEmpty() ? null : set.toArray(new String[0]));
	}

	private static String setCookie(HttpCookie cookie) {
		StringBuilder value = new StringBuilder(cookie.getName()).append('=').append(cookie.getValue());
		value.append("; Path=").append(cookie.getPath() != null ? cookie.getPath() : "/");
		if (cookie.getDomain() != null)
			value.append("; Domain=").append(cookie.getDomain());
		if (cookie.getSecure())
			value.append("; Secure");
		return value.toString();
	}

	private static StructStat stat(FileDescriptor fd) throws IOException {
		try {
			return Os.fstat(fd);
		} catch (ErrnoException e) {
			throw new IOException(e);
		}
	}

	private File dir() {
		return new File(app.dataDir(), "cache/" + DIR);
	}

	/**
	 * The path or URL, once. It may read all of the source, a MediaDataSource's through the app's code;
	 * a close() meanwhile ends that with an IOException.
	 */
	public String open() throws IOException {
		if (url != null) {
			String scheme = Uri.parse(url).getScheme();
			if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
				return url;
			throw new IOException("no player for " + scheme + ": URLs");
		}
		synchronized (this) {
			if (closed)
				throw new IOException("closed");
			opening = true;
		}
		try {
			return file();
		} finally {
			boolean dispose;
			synchronized (this) {
				opening = false;
				dispose = closed;
			}
			if (dispose)
				dispose();
			else
				closeFd();
		}
	}

	private String file() throws IOException {
		if (fd != null && offset == 0 && length >= stat(fd.getFileDescriptor()).st_size) {
			String path = ATLShell.nativeFdPath(fd.getFd());
			if (path != null)
				return path;
		}
		File dir = dir();
		dir.mkdirs();
		copy = File.createTempFile("source", null, dir);
		try (FileOutputStream out = new FileOutputStream(copy)) {
			long size = data != null ? data.getSize() : length;
			byte[] buffer = new byte[65536];
			for (long done = 0; size < 0 || done < size;) {
				if (closed)
					throw new IOException("closed");
				int want = size < 0 ? buffer.length : (int)Math.min(buffer.length, size - done);
				int n = data != null ? data.readAt(done, buffer, 0, want) : Os.pread(fd.getFileDescriptor(), buffer, 0, want, offset + done);
				if (n <= 0)
					break;
				out.write(buffer, 0, n);
				done += n;
			}
		} catch (ErrnoException e) {
			throw new IOException(e);
		}
		return copy.getPath();
	}

	/** Deletes the copy and closes a MediaDataSource. */
	public void close() {
		synchronized (this) {
			if (closed)
				return;
			closed = true;
			if (opening)
				return;
		}
		dispose();
	}

	/** From C, at app's end: stops its reads and deletes its copies. */
	public static void appEnded(ATLLoadedApp app) {
		List<ATLMediaSource> sources = new ArrayList<>();
		synchronized (live) {
			for (ATLMediaSource source : live)
				if (source.app == app)
					sources.add(source);
		}
		for (ATLMediaSource source : sources) {
			source.app_ended = true;
			source.close();
		}
	}

	private void dispose() {
		synchronized (live) {
			live.remove(this);
		}
		closeFd();
		if (copy != null)
			copy.delete();
		if (data != null && !app_ended) {
			try {
				data.close();
			} catch (IOException | RuntimeException e) {
				Log.w(TAG, "closing " + data, e);
			}
		}
	}

	private void closeFd() {
		try {
			if (fd != null)
				fd.close();
		} catch (IOException e) {
			Log.w(TAG, "closing a source", e);
		}
	}
}

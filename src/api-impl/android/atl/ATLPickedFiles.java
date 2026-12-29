/* Portions Copyright (C) 2013 The Android Open Source Project, from
 * core/java/android/provider/DocumentsProvider.java, core/java/android/content/ContentProvider.java and
 * services/core/java/com/android/server/uri/UriGrantsManagerService.java at android-security-10.0.0_r75,
 * Apache License 2.0; see licensing/AOSP.md. */
package android.atl;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.UriPermission;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.provider.DocumentsContract.Document;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The files that the person picked for the app: content://atl.picked/&lt;grant&gt;/&lt;file name&gt;, of
 * which only the number counts. src/shared/picked_files.c has the grants.
 */
public final class ATLPickedFiles extends ContentProvider {
	public static final String AUTHORITY = "atl.picked";
	private static final int READ = Intent.FLAG_GRANT_READ_URI_PERMISSION;
	private static final int WRITE = Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
	private static final String[] COLUMNS = {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE, Document.COLUMN_MIME_TYPE};

	private static final class Grant {
		final long id;
		final String path;
		final int modes;

		Grant(long id, String path, int modes) {
			this.id = id;
			this.path = path;
			this.modes = modes;
		}
	}

	// UriPermission's persistable and persisted modes
	private static final class Persistable {
		final Uri uri;
		int offered;
		int taken;
		long time;

		Persistable(Uri uri, int offered) {
			this.uri = uri;
			this.offered = offered;
		}
	}

	private final ATLLoadedApp app;
	private final Map<Long, Persistable> persistables = new HashMap<>(); // guarded by itself: by grant

	public ATLPickedFiles(ATLLoadedApp app) {
		this.app = app;
	}

	/** The path of app's grant, whose modes go to modes[0]; null when it has no such grant. */
	private static native String nativeFind(long app, long grant, int[] modes);
	/** Whether the host has a type registry, whose answer for the file goes to mime[0]. */
	private static native boolean nativeMimeOf(String path, String[] mime);

	public static Uri uriOf(long grant, String path) {
		return new Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(AUTHORITY).appendPath(Long.toString(grant)).appendPath(new File(path).getName()).build();
	}

	private Grant find(Uri uri) {
		if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()) || !AUTHORITY.equals(uri.getAuthority()))
			return null;
		List<String> segments = uri.getPathSegments();
		long id;
		try {
			id = segments.isEmpty() ? 0 : Long.parseLong(segments.get(0));
		} catch (NumberFormatException e) {
			return null;
		}
		int[] modes = new int[1];
		String path = nativeFind(ATLLoadedAppManager.nativeApp(app), id, modes);
		return path != null ? new Grant(id, path, modes[0]) : null;
	}

	/* Copyright (C) 2006 The Android Open Source Project: ContentProvider.enforceReadPermissionInner and
	 * enforceWritePermissionInner. */
	private Grant enforce(Uri uri, int mode) {
		Grant grant = find(uri);
		if (grant != null && (grant.modes & mode) != 0)
			return grant;
		throw new SecurityException("Permission Denial: " + (mode == READ ? "reading " : "writing ") + getClass().getName() + " uri " + uri +
		                            " from pid=" + Process.myPid() + ", uid=" + uid() +
		                            (mode == READ ? " requires that you obtain access using ACTION_OPEN_DOCUMENT or related APIs"
		                                          : " requires android.permission.MANAGE_DOCUMENTS, or grantUriPermission()"));
	}

	private int uid() {
		return app.pkg.applicationInfo.uid;
	}

	/* Copyright (C) 2017 The Android Open Source Project: the end of FileSystemProvider.getDocumentType */
	/** What the host says of the file's type, else its extension. */
	static String mimeOf(String path) {
		String[] mime = new String[1];
		if (nativeMimeOf(path, mime) && mime[0] != null)
			return mime[0];
		String name = new File(path).getName();
		int dot = name.lastIndexOf('.');
		String type = dot >= 0 ? MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase(Locale.ROOT)) : null;
		return type != null ? type : "application/octet-stream";
	}

	@Override
	public boolean onCreate() {
		return true;
	}

	@Override
	public String getType(Uri uri) {
		Grant grant = find(uri);
		return grant != null ? mimeOf(grant.path) : null;
	}

	@Override
	public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
		Grant grant = enforce(uri, mode.contains("w") ? WRITE : READ);
		return ParcelFileDescriptor.open(new File(grant.path), ParcelFileDescriptor.parseMode(mode));
	}

	@Override
	public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
		File file = new File(enforce(uri, READ).path);
		String[] columns = projection != null ? projection : COLUMNS;
		Object[] row = new Object[columns.length];
		for (int i = 0; i < columns.length; i++) {
			if (OpenableColumns.DISPLAY_NAME.equals(columns[i]))
				row[i] = file.getName();
			else if (OpenableColumns.SIZE.equals(columns[i]))
				row[i] = file.length();
			else if (Document.COLUMN_MIME_TYPE.equals(columns[i]))
				row[i] = mimeOf(file.getPath());
		}
		MatrixCursor cursor = new MatrixCursor(columns, 1);
		cursor.addRow(row);
		return cursor;
	}

	@Override
	public Uri insert(Uri uri, ContentValues values) {
		enforce(uri, WRITE);
		throw new UnsupportedOperationException("Insert not supported");
	}

	@Override
	public int delete(Uri uri, String selection, String[] selectionArgs) {
		enforce(uri, WRITE);
		throw new UnsupportedOperationException("Delete not supported");
	}

	@Override
	public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
		enforce(uri, WRITE);
		throw new UnsupportedOperationException("Update not supported");
	}

	/* Copyright (C) 2019 The Android Open Source Project: UriGrantsManagerService's checks and messages of
	 * takePersistableUriPermission and releasePersistableUriPermission. */

	private static void checkFlags(int flags) {
		if ((flags & (READ | WRITE)) != flags)
			throw new IllegalArgumentException("Requested flags 0x" + Integer.toHexString(flags) + ", but only 0x" + Integer.toHexString(READ | WRITE) + " are allowed");
	}

	// guarded by persistables; null for a grant the app doesn't have
	private Persistable persistable(Uri uri) {
		Grant grant = find(uri);
		if (grant == null)
			return null;
		int offered = (grant.modes & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0 ? grant.modes & (READ | WRITE) : 0;
		return persistables.computeIfAbsent(grant.id, id -> new Persistable(uri, offered));
	}

	public void takePersistable(Uri uri, int flags) {
		checkFlags(flags);
		synchronized (persistables) {
			Persistable persistable = persistable(uri);
			if (persistable == null || (persistable.offered & flags) != flags || persistable.offered == 0)
				throw new SecurityException("No persistable permission grants found for UID " + uid() + " and Uri " + uri.toSafeString() + " [user 0]");
			persistable.taken |= flags;
			persistable.time = System.currentTimeMillis();
		}
	}

	/** The grant itself stays; it can't be taken again. */
	public void releasePersistable(Uri uri, int flags) {
		checkFlags(flags);
		synchronized (persistables) {
			Persistable persistable = persistable(uri);
			if (persistable == null)
				throw new SecurityException("No permission grants found for UID " + uid() + " and Uri " + uri.toSafeString());
			persistable.offered &= ~flags;
			persistable.taken &= ~flags;
		}
	}

	public List<UriPermission> persisted() {
		List<UriPermission> permissions = new ArrayList<>();
		synchronized (persistables) {
			for (Persistable persistable : persistables.values())
				if (persistable.taken != 0)
					permissions.add(new UriPermission(persistable.uri, persistable.taken, persistable.time));
		}
		return permissions;
	}
}

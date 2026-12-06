/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/content/ContentProvider.java, core/java/android/provider/DocumentsProvider.java,
 * core/java/com/android/internal/util/Preconditions.java,
 * services/core/java/com/android/server/uri/UriGrantsManagerService.java and
 * services/core/java/com/android/server/uri/UriPermission.java at android-security-10.0.0_r75; the
 * rest is ATL's.
 */

package android.atl;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.content.UriPermission;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.webkit.MimeTypeMap;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * @hide The files the host's picker gave this app, as content://atl.picked/<grant>/<display name>:
 * only the app a grant went to opens it, with the grant's FLAG_GRANT_* modes, until the app ends.
 * Answers as AOSP 10's DocumentsProvider for a document the app was granted.
 */
public final class ATLPickedFiles extends ContentProvider {
	public static final String AUTHORITY = "atl.picked";
	private static final String DISPLAY_NAME = "_display_name"; // OpenableColumns
	private static final String SIZE = "_size";
	private static final String MIME_TYPE = "mime_type"; // DocumentsContract.Document.COLUMN_MIME_TYPE
	private static final String[] COLUMNS = {DISPLAY_NAME, SIZE, MIME_TYPE};
	private static final int ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;

	private final ATLLoadedApp app;
	// by grant id, made at the first persistable call; under its own lock (any thread)
	private final HashMap<Long, Persistable> persistables = new HashMap<>();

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

	// UriGrantsManagerService's persistable and persisted modes of a grant
	private static final class Persistable {
		final Uri uri;
		int modes;
		int persisted;
		long time = UriPermission.INVALID_TIME;

		Persistable(Uri uri, int modes) {
			this.uri = uri;
			this.modes = modes;
		}
	}

	public ATLPickedFiles(ATLLoadedApp app) {
		this.app = app;
	}

	public static Uri uriOf(long id, String path) {
		return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(Long.toString(id)).appendPath(new File(path).getName()).build();
	}

	private static native String nativeFind(long app, long id, int[] modes);
	private static native boolean nativeMimeOf(String path, String[] mime);

	// the app's own grant uri names; null for any other uri (the name segment isn't checked)
	private Grant find(Uri uri) {
		if (!"content".equals(uri.getScheme()) || !AUTHORITY.equals(uri.getAuthority()))
			return null;
		List<String> segments = uri.getPathSegments();
		long id;
		try {
			id = segments.isEmpty() ? 0 : Long.parseLong(segments.get(0));
		} catch (NumberFormatException e) {
			return null;
		}
		int[] modes = new int[1];
		String path = id != 0 ? nativeFind(app.native_app, id, modes) : null;
		return path != null ? new Grant(id, path, modes[0]) : null;
	}

	private int uid() {
		return app.pkg.applicationInfo.uid;
	}

	/* Copyright (C) 2006 The Android Open Source Project: ContentProvider.enforceReadPermissionInner's
	 * and enforceWritePermissionInner's denials, for a provider that wants MANAGE_DOCUMENTS */
	private Grant allowed(Uri uri, boolean write) {
		Grant grant = find(uri);
		int mode = write ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : Intent.FLAG_GRANT_READ_URI_PERMISSION;
		if (grant != null && (grant.modes & mode) != 0)
			return grant;
		String suffix = write ? " requires android.permission.MANAGE_DOCUMENTS, or grantUriPermission()"
		                      : " requires that you obtain access using ACTION_OPEN_DOCUMENT or related APIs";
		throw new SecurityException("Permission Denial: " + (write ? "writing " : "reading ") + getClass().getName() + " uri " + uri + " from pid=" + Process.myPid() + ", uid=" + uid() + suffix);
	}

	/* The host registry's type of the file; without one, MimeTypeMap's for its extension. Null:
	 * unknown. */
	private static String mimeOf(String path) {
		String[] mime = new String[1];
		if (nativeMimeOf(path, mime))
			return mime[0];
		String name = new File(path).getName();
		int dot = name.lastIndexOf('.');
		return dot >= 0 ? MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase(Locale.ROOT)) : null;
	}

	@Override
	public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
		Grant grant = allowed(uri, mode != null && mode.indexOf('w') != -1);
		return ParcelFileDescriptor.open(new File(grant.path), ParcelFileDescriptor.parseMode(mode));
	}

	@Override
	public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
		Grant grant = allowed(uri, false);
		File file = new File(grant.path);
		String[] columns = projection != null ? projection : COLUMNS;
		Object[] row = new Object[columns.length];
		for (int i = 0; i < columns.length; i++) {
			if (DISPLAY_NAME.equals(columns[i]))
				row[i] = file.getName();
			else if (SIZE.equals(columns[i]))
				row[i] = file.exists() ? file.length() : null;
			else if (MIME_TYPE.equals(columns[i]))
				row[i] = mimeOf(grant.path);
		}
		MatrixCursor cursor = new MatrixCursor(columns);
		cursor.addRow(row);
		return cursor;
	}

	// throws nothing, as AOSP's; unlike AOSP's, another app's grant answers null, keeping its type private
	@Override
	public String getType(Uri uri) {
		Grant grant = find(uri);
		return grant != null ? mimeOf(grant.path) : null;
	}

	/* Copyright (C) 2006 The Android Open Source Project: DocumentsProvider's */
	@Override
	public Uri insert(Uri uri, ContentValues values) {
		allowed(uri, true);
		throw new UnsupportedOperationException("Insert not supported");
	}

	/* Copyright (C) 2006 The Android Open Source Project: DocumentsProvider's */
	@Override
	public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
		allowed(uri, true);
		throw new UnsupportedOperationException("Update not supported");
	}

	/* Copyright (C) 2006 The Android Open Source Project: DocumentsProvider's */
	@Override
	public int delete(Uri uri, String selection, String[] selectionArgs) {
		allowed(uri, true);
		throw new UnsupportedOperationException("Delete not supported");
	}

	// under persistables' lock; null when the app has no grant for uri
	private Persistable persistable(Uri uri) {
		Grant grant = find(uri);
		if (grant == null)
			return null;
		Persistable persistable = persistables.get(grant.id);
		if (persistable == null) {
			int modes = (grant.modes & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0 ? grant.modes & ACCESS : 0;
			persistable = new Persistable(uriOf(grant.id, grant.path), modes);
			persistables.put(grant.id, persistable);
		}
		return persistable;
	}

	/* Copyright (C) 2006 The Android Open Source Project: Preconditions.checkFlagsArgument */
	private static void checkFlags(int modes) {
		if ((modes & ACCESS) != modes)
			throw new IllegalArgumentException("Requested flags 0x" + Integer.toHexString(modes) + ", but only 0x" + Integer.toHexString(ACCESS) + " are allowed");
	}

	/* Copyright (C) 2006 The Android Open Source Project: UriGrantsManagerService's and
	 * UriPermission's takePersistableUriPermission (GrantUri's toSafeString: user 0); kept while the
	 * app runs */
	public void takePersistable(Uri uri, int modes) {
		checkFlags(modes);
		synchronized (persistables) {
			Persistable persistable = persistable(uri);
			if (persistable == null || (modes & persistable.modes) != modes)
				throw new SecurityException("No persistable permission grants found for UID " + uid() + " and Uri " + uri.toSafeString() + " [user 0]");
			persistable.persisted |= modes;
			if (persistable.persisted != 0)
				persistable.time = System.currentTimeMillis();
		}
	}

	/* Copyright (C) 2006 The Android Open Source Project: UriGrantsManagerService's and
	 * UriPermission's releasePersistableUriPermission; the grant itself stays */
	public void releasePersistable(Uri uri, int modes) {
		checkFlags(modes);
		synchronized (persistables) {
			Persistable persistable = persistable(uri);
			if (persistable == null)
				throw new SecurityException("No permission grants found for UID " + uid() + " and Uri " + uri.toSafeString());
			persistable.modes &= ~modes;
			persistable.persisted &= ~modes;
			if (persistable.persisted == 0)
				persistable.time = UriPermission.INVALID_TIME;
		}
	}

	public List<UriPermission> persisted() {
		List<UriPermission> list = new ArrayList<>();
		synchronized (persistables) {
			for (Persistable persistable : persistables.values()) {
				if (persistable.persisted != 0)
					list.add(new UriPermission(persistable.uri, persistable.persisted, persistable.time));
			}
		}
		return list;
	}
}

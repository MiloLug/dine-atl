/* SPDX-License-Identifier: MIT */
package android.atl;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.MediaStore;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;

/** content://media as the one file the person picks when an app asks for the media there are. */
public class ATLMediaContentProvider extends ContentProvider {
	private static final long REUSE_MS = 1000; // an app's queries for one screen follow each other
	private static final String[] COLUMNS = {
		"_id", "_data", "_display_name", "_size", "title", "mime_type", "media_type", "date_added", "date_modified", "bucket_id", "bucket_display_name",
	};

	private static final class Picked {
		final long id;
		final File file;
		final long time = SystemClock.uptimeMillis();

		Picked(long id, File file) {
			this.id = id;
			this.file = file;
		}
	}

	private final ATLLoadedApp app;
	private final Object picking = new Object(); // held while the person picks: a second query takes the same file
	private volatile Picked picked;
	private long cancelled = -REUSE_MS; // guarded by picking: when the person last picked nothing

	public ATLMediaContentProvider(ATLLoadedApp app) {
		this.app = app;
	}

	private static boolean names(Uri uri, Picked file) {
		return file != null && Long.toString(file.id).equals(uri.getLastPathSegment());
	}

	private static boolean answers(Picked file, Uri uri, String[] selectionArgs) {
		return file != null && (names(uri, file) || (selectionArgs != null && selectionArgs.length > 0) || SystemClock.uptimeMillis() - file.time < REUSE_MS);
	}

	// null: cancelled, or the thread was interrupted
	private Picked pick() {
		CountDownLatch answered = new CountDownLatch(1);
		String[] path = new String[1];
		ATLShell.pickFile(app, app.main_looper, answer -> {
			path[0] = answer;
			answered.countDown();
		});
		try {
			answered.await();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		}
		if (path[0] == null) {
			cancelled = SystemClock.uptimeMillis();
			return null;
		}
		Picked last = picked;
		return picked = new Picked(last != null ? last.id + 1 : 1, new File(path[0]));
	}

	@Override
	public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
		Picked file = picked;
		if (!answers(file, uri, selectionArgs)) {
			if (Looper.myLooper() == app.main_looper) // the answer would come on this thread
				return null;
			long asked = SystemClock.uptimeMillis();
			synchronized (picking) {
				file = picked;
				if (!answers(file, uri, selectionArgs)) // a cancel answers the queries that waited for it too
					file = asked <= cancelled || SystemClock.uptimeMillis() - cancelled < REUSE_MS ? null : pick();
			}
			if (file == null)
				return null;
		}
		boolean album = uri.getQueryParameter("distinct") != null;
		String[] columns = projection != null ? projection : COLUMNS;
		Object[] row = new Object[columns.length];
		for (int i = 0; i < columns.length; i++)
			row[i] = album ? albumValue(file, columns[i]) : value(file, columns[i]);
		MatrixCursor cursor = new MatrixCursor(columns, 1);
		cursor.addRow(row);
		return cursor;
	}

	// as MediaProvider's computeBucketValues
	private static int bucketId(File file) {
		return String.valueOf(file.getParent()).toLowerCase(Locale.ROOT).hashCode();
	}

	private static String bucketName(File file) {
		File parent = file.getParentFile();
		return parent != null ? parent.getName() : null;
	}

	private static Object value(Picked picked, String column) {
		File file = picked.file;
		switch (column) {
			case "_id":
				return picked.id;
			case "_data":
				return file.getPath();
			case "_display_name":
			case "title":
				return file.getName();
			case "_size":
				return file.length();
			case "mime_type":
				return ATLPickedFiles.mimeOf(file.getPath());
			case "media_type":
				return mediaType(ATLPickedFiles.mimeOf(file.getPath()));
			case "date_added":
			case "date_modified":
				return file.lastModified() / 1000;
			case "datetaken":
				return file.lastModified();
			case "bucket_id":
				return bucketId(file);
			case "bucket_display_name":
				return bucketName(file);
			default:
				return null;
		}
	}

	private static Object albumValue(Picked picked, String column) {
		switch (column) {
			case "_id":
			case "album_id":
				return bucketId(picked.file);
			case "_display_name":
			case "title":
			case "album":
				return bucketName(picked.file);
			case "_count":
				return 1;
			default:
				return value(picked, column);
		}
	}

	private static int mediaType(String mime) {
		if (mime == null)
			return MediaStore.Files.FileColumns.MEDIA_TYPE_NONE;
		return mime.startsWith("image/") ? MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
		    : mime.startsWith("audio/")  ? MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO
		    : mime.startsWith("video/")  ? MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
		                                 : MediaStore.Files.FileColumns.MEDIA_TYPE_NONE;
	}

	@Override
	public String getType(Uri uri) {
		Picked file = picked;
		return names(uri, file) ? ATLPickedFiles.mimeOf(file.file.getPath()) : null;
	}

	@Override
	public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
		Picked file = picked;
		if (!names(uri, file))
			throw new FileNotFoundException("No picked file for " + uri);
		return ParcelFileDescriptor.open(file.file, ParcelFileDescriptor.parseMode(mode));
	}

	@Override
	public Uri insert(Uri uri, ContentValues values) {
		throw new UnsupportedOperationException("Insert not supported");
	}

	@Override
	public int delete(Uri uri, String selection, String[] selectionArgs) {
		throw new UnsupportedOperationException("Delete not supported");
	}

	@Override
	public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
		throw new UnsupportedOperationException("Update not supported");
	}
}

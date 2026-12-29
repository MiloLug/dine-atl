// SPDX-License-Identifier: MIT
package dev.dine.sharing;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/* The app's own files for the host to open and share: content://dev.dine.sharing.files/<name> is
 * <name> in the files dir; "pipe.txt", in any folder, is a pipe the provider writes, with no file
 * behind it. */
public class Files extends ContentProvider {
	static final String AUTHORITY = "dev.dine.sharing.files";
	static final String PIPED = "piped text";

	static Uri uri(String name) {
		return Uri.parse("content://" + AUTHORITY + "/" + name);
	}

	@Override
	public boolean onCreate() {
		return true;
	}

	@Override
	public String getType(Uri uri) {
		String name = uri.getLastPathSegment();
		return name.endsWith(".txt") ? "text/plain" : name.endsWith(".png") ? "image/png" : null;
	}

	@Override
	public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
		String name = uri.getLastPathSegment();
		if (!name.equals("pipe.txt"))
			return ParcelFileDescriptor.open(new File(getContext().getFilesDir(), name), ParcelFileDescriptor.MODE_READ_ONLY);
		try {
			ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
			new Thread(() -> {
				try (OutputStream out = new FileOutputStream(pipe[1].getFileDescriptor())) {
					out.write(PIPED.getBytes());
				} catch (IOException e) {
					e.printStackTrace();
				} finally {
					try {
						pipe[1].close();
					} catch (IOException e) {
						e.printStackTrace();
					}
				}
			}).start();
			return pipe[0];
		} catch (IOException e) {
			throw new FileNotFoundException(e.toString());
		}
	}

	@Override
	public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
		MatrixCursor cursor = new MatrixCursor(new String[] {"_display_name"});
		cursor.addRow(new Object[] {uri.getLastPathSegment()});
		return cursor;
	}

	@Override
	public Uri insert(Uri uri, ContentValues values) {
		return null;
	}

	@Override
	public int delete(Uri uri, String selection, String[] selectionArgs) {
		return 0;
	}

	@Override
	public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
		return 0;
	}
}

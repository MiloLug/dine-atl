// SPDX-License-Identifier: MIT
package dev.dine.appcode.sharing;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/* content://dev.dine.appcode.sharing.notes/<name>: <name> in the files dir, typed text/plain, one without an extension not
 * at all. The stream of UNREADABLE throws when it's made; PIPE, in any folder, is a pipe with PIPED and no file behind it. */
public class Notes extends ContentProvider {
	static final String UNREADABLE = "unreadable.txt", PIPE = "pipe.txt", PIPED = "piped text";

	static Uri uri(String name) {
		return Uri.parse("content://dev.dine.appcode.sharing.notes/" + name);
	}

	@Override
	public boolean onCreate() {
		return true;
	}

	@Override
	public String getType(Uri uri) {
		return uri.getLastPathSegment().contains(".") ? "text/plain" : null;
	}

	@Override
	public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
		if (uri.getLastPathSegment().equals(PIPE))
			return openPipeHelper(uri, "text/plain", null, PIPED, (output, of, type, opts, piped) -> {
				try (OutputStream out = new FileOutputStream(output.getFileDescriptor())) {
					out.write(piped.getBytes());
				} catch (IOException e) {
					throw new RuntimeException(e);
				}
			});
		return ParcelFileDescriptor.open(new File(getContext().getFilesDir(), uri.getLastPathSegment()), ParcelFileDescriptor.MODE_READ_ONLY);
	}

	@Override
	public AssetFileDescriptor openAssetFile(Uri uri, String mode) throws FileNotFoundException {
		if (!uri.getLastPathSegment().equals(UNREADABLE))
			return super.openAssetFile(uri, mode);
		return new AssetFileDescriptor(openFile(uri, mode), 1, 2) {
			@Override
			public FileInputStream createInputStream() {
				throw new IllegalStateException(UNREADABLE);
			}
		};
	}

	@Override
	public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
		return null;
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

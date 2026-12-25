// SPDX-License-Identifier: MIT
package dev.dine.framework.shell;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;

// content://dev.dine.framework.shell.notes/<name>: <name> in the files dir, typed text/plain; the
// stream of UNREADABLE throws when it's made
public class Notes extends ContentProvider {
	static final String UNREADABLE = "unreadable.txt";

	static Uri uri(String name) {
		return Uri.parse("content://dev.dine.framework.shell.notes/" + name);
	}

	@Override
	public boolean onCreate() {
		return true;
	}

	@Override
	public String getType(Uri uri) {
		return "text/plain";
	}

	@Override
	public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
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

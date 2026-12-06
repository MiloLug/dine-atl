package dev.dine.framework.intents;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.FileNotFoundException;

/** Types content URIs by path, for intents that carry no type of their own. */
public class TypedProvider extends ContentProvider {
	static final Uri NOTE = Uri.parse("content://dev.dine.framework.intents.typed/note");
	static final Uri PHOTO = Uri.parse("content://dev.dine.framework.intents.typed/photo");
	static final Uri UNTYPED = Uri.parse("content://dev.dine.framework.intents.typed/other");
	static final Uri BROKEN = Uri.parse("content://dev.dine.framework.intents.typed/broken");

	@Override
	public boolean onCreate() {
		return true;
	}

	@Override
	public String getType(Uri uri) {
		if (NOTE.equals(uri))
			return "text/plain";
		if (PHOTO.equals(uri))
			return "image/png";
		if (BROKEN.equals(uri))
			throw new IllegalArgumentException("no type for " + uri);
		return null;
	}

	// ATL's ContentProvider declares openFile abstract
	@Override
	public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
		throw new FileNotFoundException(uri.toString());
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

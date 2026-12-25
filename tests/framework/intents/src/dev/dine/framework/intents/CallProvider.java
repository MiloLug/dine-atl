// SPDX-License-Identifier: MIT
package dev.dine.framework.intents;

import android.content.ContentProvider;
import android.content.ContentUris;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Records what reaches it, for ProviderCallTest. */
public class CallProvider extends ContentProvider {
	static final String AUTHORITY = "dev.dine.framework.intents.call";
	static final Uri ROWS = Uri.parse("content://" + AUTHORITY + "/rows");
	static final Uri PIPE = Uri.parse("content://" + AUTHORITY + "/pipe");

	static final List<ContentValues> inserted = new ArrayList<>();
	static volatile String calledAuthority;
	static volatile String callingPackageInCall;
	static volatile String callingPackageCleared;
	static volatile String callingPackageRestored;

	@Override
	public boolean onCreate() {
		return true;
	}

	@Override
	public Bundle call(String authority, String method, String arg, Bundle extras) {
		calledAuthority = authority;
		return super.call(authority, method, arg, extras);
	}

	@Override
	public Bundle call(String method, String arg, Bundle extras) {
		callingPackageInCall = getCallingPackage();
		CallingIdentity identity = clearCallingIdentity();
		callingPackageCleared = getCallingPackage();
		restoreCallingIdentity(identity);
		callingPackageRestored = getCallingPackage();
		Bundle result = new Bundle();
		result.putString("method", method);
		result.putString("arg", arg);
		result.putString("extra", extras != null ? extras.getString("k") : null);
		return result;
	}

	@Override
	public Uri insert(Uri uri, ContentValues values) {
		synchronized (inserted) {
			inserted.add(values);
			return ContentUris.withAppendedId(uri, inserted.size());
		}
	}

	@Override
	public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
		return 0;
	}

	@Override
	public int delete(Uri uri, String selection, String[] selectionArgs) {
		return 0;
	}

	@Override
	public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
		MatrixCursor cursor = new MatrixCursor(new String[] {"n"});
		cursor.addRow(new Object[] {inserted.size()});
		return cursor;
	}

	@Override
	public String getType(Uri uri) {
		return PIPE.equals(uri) ? "text/plain" : null;
	}

	@Override
	public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
		if (!PIPE.equals(uri))
			return super.openFile(uri, mode);
		return openPipeHelper(uri, "text/plain", null, "piped", (output, u, mimeType, opts, text) -> {
			try (FileOutputStream out = new FileOutputStream(output.getFileDescriptor())) {
				out.write(text.getBytes(StandardCharsets.UTF_8));
			} catch (IOException e) {
				throw new RuntimeException(e);
			}
		});
	}
}

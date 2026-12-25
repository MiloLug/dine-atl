/*
 * Portions Copyright (C) 2009 The Android Open Source Project, from
 * core/java/android/content/ContentProviderClient.java at android-security-10.0.0_r75,
 * Apache License 2.0; see licensing/AOSP.md.
 */
package android.content;

import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Calls the provider on the caller's thread, with the calling package set for the call. */
public class ContentProviderClient implements AutoCloseable {
	private final ContentProvider mContentProvider;
	private final String mAuthority;
	private final String mPackageName;
	private final AtomicBoolean mClosed = new AtomicBoolean();

	ContentProviderClient(ContentProvider contentProvider, String authority, String packageName) {
		mContentProvider = contentProvider;
		mAuthority = authority;
		mPackageName = packageName;
	}

	/* Copyright (C) 2009 The Android Open Source Project: the public API of ContentProviderClient */
	public Cursor query(Uri url, String[] projection, String selection, String[] selectionArgs, String sortOrder) throws RemoteException {
		return query(url, projection, selection, selectionArgs, sortOrder, null);
	}

	public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder, CancellationSignal cancellationSignal) throws RemoteException {
		Bundle queryArgs = ContentResolver.createSqlQueryBundle(selection, selectionArgs, sortOrder);
		return query(uri, projection, queryArgs, cancellationSignal);
	}

	public Cursor query(Uri uri, String[] projection, Bundle queryArgs, CancellationSignal cancellationSignal) throws RemoteException {
		Objects.requireNonNull(uri, "url");
		String old = mContentProvider.setCallingPackage(mPackageName);
		try {
			return mContentProvider.query(uri, projection, queryArgs, cancellationSignal);
		} finally {
			mContentProvider.setCallingPackage(old);
		}
	}

	public String getType(Uri url) throws RemoteException {
		Objects.requireNonNull(url, "url");
		String old = mContentProvider.setCallingPackage(mPackageName);
		try {
			return mContentProvider.getType(url);
		} finally {
			mContentProvider.setCallingPackage(old);
		}
	}

	public String[] getStreamTypes(Uri url, String mimeTypeFilter) throws RemoteException {
		Objects.requireNonNull(url, "url");
		Objects.requireNonNull(mimeTypeFilter, "mimeTypeFilter");
		String old = mContentProvider.setCallingPackage(mPackageName);
		try {
			return mContentProvider.getStreamTypes(url, mimeTypeFilter);
		} finally {
			mContentProvider.setCallingPackage(old);
		}
	}

	public final Uri canonicalize(Uri url) throws RemoteException {
		Objects.requireNonNull(url, "url");
		String old = mContentProvider.setCallingPackage(mPackageName);
		try {
			return mContentProvider.canonicalize(url);
		} finally {
			mContentProvider.setCallingPackage(old);
		}
	}

	public final Uri uncanonicalize(Uri url) throws RemoteException {
		Objects.requireNonNull(url, "url");
		String old = mContentProvider.setCallingPackage(mPackageName);
		try {
			return mContentProvider.uncanonicalize(url);
		} finally {
			mContentProvider.setCallingPackage(old);
		}
	}

	public boolean refresh(Uri url, Bundle args, CancellationSignal cancellationSignal) throws RemoteException {
		Objects.requireNonNull(url, "url");
		String old = mContentProvider.setCallingPackage(mPackageName);
		try {
			return mContentProvider.refresh(url, args, cancellationSignal);
		} finally {
			mContentProvider.setCallingPackage(old);
		}
	}

	public Uri insert(Uri url, ContentValues initialValues) throws RemoteException {
		Objects.requireNonNull(url, "url");
		String old = mContentProvider.setCallingPackage(mPackageName);
		try {
			return mContentProvider.insert(url, initialValues);
		} finally {
			mContentProvider.setCallingPackage(old);
		}
	}

	public int bulkInsert(Uri url, ContentValues[] initialValues) throws RemoteException {
		Objects.requireNonNull(url, "url");
		Objects.requireNonNull(initialValues, "initialValues");
		String old = mContentProvider.setCallingPackage(mPackageName);
		try {
			return mContentProvider.bulkInsert(url, initialValues);
		} finally {
			mContentProvider.setCallingPackage(old);
		}
	}

	public int delete(Uri url, String selection, String[] selectionArgs) throws RemoteException {
		Objects.requireNonNull(url, "url");
		String old = mContentProvider.setCallingPackage(mPackageName);
		try {
			return mContentProvider.delete(url, selection, selectionArgs);
		} finally {
			mContentProvider.setCallingPackage(old);
		}
	}

	public int update(Uri url, ContentValues values, String selection, String[] selectionArgs) throws RemoteException {
		Objects.requireNonNull(url, "url");
		String old = mContentProvider.setCallingPackage(mPackageName);
		try {
			return mContentProvider.update(url, values, selection, selectionArgs);
		} finally {
			mContentProvider.setCallingPackage(old);
		}
	}

	public ParcelFileDescriptor openFile(Uri url, String mode) throws RemoteException, FileNotFoundException {
		return openFile(url, mode, null);
	}

	public ParcelFileDescriptor openFile(Uri url, String mode, CancellationSignal signal) throws RemoteException, FileNotFoundException {
		Objects.requireNonNull(url, "url");
		Objects.requireNonNull(mode, "mode");
		String old = mContentProvider.setCallingPackage(mPackageName);
		try {
			return mContentProvider.openFile(url, mode, signal);
		} finally {
			mContentProvider.setCallingPackage(old);
		}
	}

	public AssetFileDescriptor openAssetFile(Uri url, String mode) throws RemoteException, FileNotFoundException {
		return openAssetFile(url, mode, null);
	}

	public AssetFileDescriptor openAssetFile(Uri url, String mode, CancellationSignal signal) throws RemoteException, FileNotFoundException {
		Objects.requireNonNull(url, "url");
		Objects.requireNonNull(mode, "mode");
		String old = mContentProvider.setCallingPackage(mPackageName);
		try {
			return mContentProvider.openAssetFile(url, mode, signal);
		} finally {
			mContentProvider.setCallingPackage(old);
		}
	}

	public final AssetFileDescriptor openTypedAssetFileDescriptor(Uri uri, String mimeType, Bundle opts) throws RemoteException, FileNotFoundException {
		return openTypedAssetFileDescriptor(uri, mimeType, opts, null);
	}

	public final AssetFileDescriptor openTypedAssetFileDescriptor(Uri uri, String mimeType, Bundle opts, CancellationSignal signal) throws RemoteException, FileNotFoundException {
		Objects.requireNonNull(uri, "uri");
		Objects.requireNonNull(mimeType, "mimeType");
		String old = mContentProvider.setCallingPackage(mPackageName);
		try {
			return mContentProvider.openTypedAssetFile(uri, mimeType, opts, signal);
		} finally {
			mContentProvider.setCallingPackage(old);
		}
	}

	public ContentProviderResult[] applyBatch(ArrayList<ContentProviderOperation> operations) throws RemoteException, OperationApplicationException {
		return applyBatch(mAuthority, operations);
	}

	public ContentProviderResult[] applyBatch(String authority, ArrayList<ContentProviderOperation> operations) throws RemoteException, OperationApplicationException {
		Objects.requireNonNull(operations, "operations");
		String old = mContentProvider.setCallingPackage(mPackageName);
		try {
			return mContentProvider.applyBatch(authority, operations);
		} finally {
			mContentProvider.setCallingPackage(old);
		}
	}

	public Bundle call(String method, String arg, Bundle extras) throws RemoteException {
		return call(mAuthority, method, arg, extras);
	}

	public Bundle call(String authority, String method, String arg, Bundle extras) throws RemoteException {
		Objects.requireNonNull(method, "method");
		String old = mContentProvider.setCallingPackage(mPackageName);
		try {
			return mContentProvider.call(authority, method, arg, extras);
		} finally {
			mContentProvider.setCallingPackage(old);
		}
	}

	@Override
	public void close() {
		mClosed.set(true);
	}

	/** @deprecated use {@link #close()}; false when the client was already released. */
	@Deprecated
	public boolean release() {
		return mClosed.compareAndSet(false, true);
	}

	public ContentProvider getLocalContentProvider() {
		return mContentProvider;
	}
}

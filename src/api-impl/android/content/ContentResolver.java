/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/content/ContentResolver.java and core/java/android/content/ContentProvider.java
 * at android-security-10.0.0_r75; the rest is ATL's.
 */

package android.content;

import android.accounts.Account;
import android.atl.ATLLoadedApp;
import android.content.res.AssetFileDescriptor;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Objects;

public class ContentResolver {
	private static final String TAG = "ContentResolver";
	public static final String SCHEME_CONTENT = "content";
	public static final String SCHEME_ANDROID_RESOURCE = "android.resource";
	public static final String SCHEME_FILE = "file";
	public static final String QUERY_ARG_SQL_SELECTION = "android:query-arg-sql-selection";
	public static final String QUERY_ARG_SQL_SELECTION_ARGS = "android:query-arg-sql-selection-args";
	public static final String QUERY_ARG_SQL_SORT_ORDER = "android:query-arg-sql-sort-order";

	private final Context context;
	private final ATLLoadedApp app;

	public ContentResolver(Context context) {
		this.context = context;
		this.app = null;
	}

	/** @hide over app's own providers, for a caller with no Context */
	public ContentResolver(ATLLoadedApp app) {
		this.context = null;
		this.app = app;
	}

	private ATLLoadedApp processApp() {
		return context != null ? context.atl_process_app() : app;
	}

	public static final String SYNC_EXTRAS_IGNORE_SETTINGS = "ignore_settings";

	public final void registerContentObserver(Uri uri, boolean notifyForDescendants, ContentObserver observer) {
	}
	public final void unregisterContentObserver(ContentObserver observer) {
	}
	public void notifyChange(Uri uri, ContentObserver observer) {
	}
	public int getUserId() {
		return 0;
	}
	public final void registerContentObserver(Uri uri, boolean notifyForDescendants, ContentObserver observer, int userHandle) {
	}

	public ParcelFileDescriptor openFileDescriptor(Uri uri, String mode) throws FileNotFoundException {
		if ("file".equals(uri.getScheme())) {
			return ParcelFileDescriptor.open(new File(uri.getPath()), ParcelFileDescriptor.parseMode(mode));
		} else {
			ContentProvider provider = ContentProvider.atl_get_content_provider(processApp(), uri.getAuthority());
			if (provider != null)
				return provider.openFile(uri, mode);
			else
				return null;
		}
	}

	public ParcelFileDescriptor openFileDescriptor(Uri uri, String mode, CancellationSignal signal) throws FileNotFoundException {
		return openFileDescriptor(uri, mode);
	}

	public AssetFileDescriptor openAssetFileDescriptor(Uri uri, String mode) throws FileNotFoundException {
		if ("file".equals(uri.getScheme())) {
			return new AssetFileDescriptor(ParcelFileDescriptor.open(new File(uri.getPath()), ParcelFileDescriptor.parseMode(mode)), 0, AssetFileDescriptor.UNKNOWN_LENGTH);
		} else {
			ContentProvider provider = ContentProvider.atl_get_content_provider(processApp(), uri.getAuthority());
			if (provider != null)
				return provider.openAssetFile(uri, mode);
			else
				return null;
		}
	}

	public AssetFileDescriptor openAssetFileDescriptor(Uri uri, String mode, CancellationSignal signal) throws FileNotFoundException {
		return openAssetFileDescriptor(uri, mode);
	}

	/* Copyright (C) 2006 The Android Open Source Project: a provider of its own app, or none */
	public final AssetFileDescriptor openTypedAssetFileDescriptor(Uri uri, String mimeType, Bundle opts) throws FileNotFoundException {
		Objects.requireNonNull(uri, "uri");
		Objects.requireNonNull(mimeType, "mimeType");
		ContentProvider provider = ContentProvider.atl_get_content_provider(processApp(), uri.getAuthority());
		if (provider == null)
			throw new FileNotFoundException("No content provider: " + uri);
		return provider.openTypedAssetFile(uri, mimeType, opts);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public String[] getStreamTypes(Uri uri, String mimeTypeFilter) {
		Objects.requireNonNull(uri, "uri");
		Objects.requireNonNull(mimeTypeFilter, "mimeTypeFilter");
		ContentProvider provider = ContentProvider.atl_get_content_provider(processApp(), uri.getAuthority());
		return provider != null ? provider.getStreamTypes(uri, mimeTypeFilter) : null;
	}

	public final AssetFileDescriptor openTypedAssetFileDescriptor(Uri uri, String mimeType, Bundle opts, CancellationSignal cancellationSignal) throws FileNotFoundException {
		return openTypedAssetFileDescriptor(uri, mimeType, opts);
	}

	public InputStream openInputStream(Uri uri) throws FileNotFoundException {
		ParcelFileDescriptor fd = openFileDescriptor(uri, "r");
		return fd != null ? new ParcelFileDescriptor.AutoCloseInputStream(fd) : null;
	}

	public OutputStream openOutputStream(Uri uri) throws FileNotFoundException {
		ParcelFileDescriptor fd = openFileDescriptor(uri, "w");
		return fd != null ? new ParcelFileDescriptor.AutoCloseOutputStream(fd) : null;
	}

	/* Copyright (C) 2006 The Android Open Source Project: ContentProvider's query of a Bundle, for a
	 * provider that answers the SQL-style query (ATL's ContentProvider has only that one) */
	public Cursor query(Uri uri, String[] projection, Bundle queryArgs, CancellationSignal cancellationSignal) {
		queryArgs = queryArgs != null ? queryArgs : Bundle.EMPTY;
		return query(uri, projection, queryArgs.getString(QUERY_ARG_SQL_SELECTION), queryArgs.getStringArray(QUERY_ARG_SQL_SELECTION_ARGS),
		             queryArgs.getString(QUERY_ARG_SQL_SORT_ORDER));
	}

	// a file:// uri answers null, as AOSP 10's
	public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
		ContentProvider provider = ContentProvider.atl_get_content_provider(processApp(), uri.getAuthority());
		return provider != null ? provider.query(uri, projection, selection, selectionArgs, sortOrder) : null;
	}

	public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder, CancellationSignal cancellationSignal) {
		return query(uri, projection, selection, selectionArgs, sortOrder);
	}

	public int delete(Uri uri, String selection, String[] selectionArgs) {
		ContentProvider provider = ContentProvider.atl_get_content_provider(processApp(), uri.getAuthority());
		if (provider != null)
			return provider.delete(uri, selection, selectionArgs);
		else
			return 0;
	}

	public Uri insert(Uri uri, ContentValues values) {
		ContentProvider provider = ContentProvider.atl_get_content_provider(processApp(), uri.getAuthority());
		if (provider != null)
			return provider.insert(uri, values);
		else
			return null;
	}

	/* Copyright (C) 2006 The Android Open Source Project: the provider's failure answers null */
	public String getType(Uri uri) {
		ContentProvider provider = ContentProvider.atl_get_content_provider(processApp(), uri.getAuthority());
		if (provider == null)
			return null;
		try {
			return provider.getType(uri);
		} catch (java.lang.Exception e) {
			Log.w(TAG, "Failed to get type for: " + uri + " (" + e.getMessage() + ")");
			return null;
		}
	}

	public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
		ContentProvider provider = ContentProvider.atl_get_content_provider(processApp(), uri.getAuthority());
		if (provider != null)
			return provider.update(uri, values, selection, selectionArgs);
		else
			return 0;
	}

	/* Copyright (C) 2006 The Android Open Source Project: only the host picker's grants persist,
	 * and only while the app runs */
	public void takePersistableUriPermission(Uri uri, int modeFlags) {
		Objects.requireNonNull(uri, "uri");
		processApp().picked_files.takePersistable(uri, modeFlags);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public void releasePersistableUriPermission(Uri uri, int modeFlags) {
		Objects.requireNonNull(uri, "uri");
		processApp().picked_files.releasePersistable(uri, modeFlags);
	}

	public List<UriPermission> getPersistedUriPermissions() {
		return processApp().picked_files.persisted();
	}

	public final ContentProviderClient acquireContentProviderClient(Uri uri) {
		return acquireContentProviderClient(uri.getAuthority());
	}

	public final ContentProviderClient acquireContentProviderClient(String name) {
		ContentProvider provider = ContentProvider.atl_get_content_provider(processApp(), name);
		return provider != null ? new ContentProviderClient(provider) : null;
	}

	public final ContentProviderClient acquireUnstableContentProviderClient(Uri uri) {
		return acquireContentProviderClient(uri);
	}

	public final ContentProviderClient acquireUnstableContentProviderClient(String name) {
		return acquireContentProviderClient(name);
	}

	public static void requestSync(Account account, String authority, Bundle extras) {
	}

	public static void cancelSync(Account account, String authority) {
	}

	public static void setMasterSyncAutomatically(boolean sync) {
	}

	public static boolean isSyncActive(Account account, String authority) {
		return false;
	}
}

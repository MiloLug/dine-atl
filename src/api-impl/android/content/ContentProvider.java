/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/content/ContentProvider.java at android-security-10.0.0_r75,
 * Apache License 2.0; see doc/AOSP.md.
 */
package android.content;

import android.atl.ATLLoadedApp;
import android.atl.ATLMediaContentProvider;
import android.atl.ATLPickedFiles;
import android.atl.ATLProvider;
import android.content.pm.PackageParser;
import android.content.pm.PathPermission;
import android.content.pm.ProviderInfo;
import android.content.res.AssetFileDescriptor;
import android.content.res.Configuration;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.os.UserHandle;
import android.util.Log;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.HashMap;

/**
 * There is one process: a provider runs on its caller's thread, and only its own app looks it up
 * (ContentResolver).
 */
public abstract class ContentProvider implements ComponentCallbacks2 {
	private static final String TAG = "ContentProvider";

	private Context mContext;
	private String mReadPermission;
	private String mWritePermission;
	private PathPermission[] mPathPermissions;
	private final ThreadLocal<String> mCallingPackage = new ThreadLocal<>();

	public ContentProvider() {}

	/* Copyright (C) 2006 The Android Open Source Project: the public API of ContentProvider */
	public final Context getContext() {
		return mContext;
	}

	/* Copyright (C) 2006 The Android Open Source Project: CallingIdentity and its clear and restore */
	public final class CallingIdentity {
		public final long binderToken;
		public final String callingPackage;

		public CallingIdentity(long binderToken, String callingPackage) {
			this.binderToken = binderToken;
			this.callingPackage = callingPackage;
		}
	}

	public final CallingIdentity clearCallingIdentity() {
		return new CallingIdentity(Binder.clearCallingIdentity(), setCallingPackage(null));
	}

	public final void restoreCallingIdentity(CallingIdentity identity) {
		Binder.restoreCallingIdentity(identity.binderToken);
		mCallingPackage.set(identity.callingPackage);
	}

	/** The calling package during a call through a ContentResolver or client, else null. */
	public final String getCallingPackage() {
		return mCallingPackage.get();
	}

	String setCallingPackage(String callingPackage) {
		String old = mCallingPackage.get();
		mCallingPackage.set(callingPackage);
		return old;
	}

	protected final void setReadPermission(String permission) {
		mReadPermission = permission;
	}

	public final String getReadPermission() {
		return mReadPermission;
	}

	protected final void setWritePermission(String permission) {
		mWritePermission = permission;
	}

	public final String getWritePermission() {
		return mWritePermission;
	}

	protected final void setPathPermissions(PathPermission[] permissions) {
		mPathPermissions = permissions;
	}

	public final PathPermission[] getPathPermissions() {
		return mPathPermissions;
	}

	/** Concrete, unlike AOSP's: ATLPickedFiles, ATLMediaContentProvider and SearchRecentSuggestionsProvider have none. */
	public boolean onCreate() {
		return false;
	}

	public void onConfigurationChanged(Configuration newConfig) {}

	public void onLowMemory() {}

	public void onTrimMemory(int level) {}

	public abstract Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder);

	public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder, CancellationSignal cancellationSignal) {
		return query(uri, projection, selection, selectionArgs, sortOrder);
	}

	public Cursor query(Uri uri, String[] projection, Bundle queryArgs, CancellationSignal cancellationSignal) {
		queryArgs = queryArgs != null ? queryArgs : Bundle.EMPTY;
		String sortClause = queryArgs.getString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER);
		if (sortClause == null && queryArgs.containsKey(ContentResolver.QUERY_ARG_SORT_COLUMNS))
			sortClause = ContentResolver.createSqlSortClause(queryArgs);
		return query(uri, projection, queryArgs.getString(ContentResolver.QUERY_ARG_SQL_SELECTION),
		             queryArgs.getStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS), sortClause, cancellationSignal);
	}

	public abstract String getType(Uri uri);

	public Uri canonicalize(Uri url) {
		return null;
	}

	public Uri uncanonicalize(Uri url) {
		return url;
	}

	public boolean refresh(Uri uri, Bundle args, CancellationSignal cancellationSignal) {
		return false;
	}

	public abstract Uri insert(Uri uri, ContentValues values);

	public int bulkInsert(Uri uri, ContentValues[] values) {
		for (ContentValues value : values)
			insert(uri, value);
		return values.length;
	}

	public abstract int delete(Uri uri, String selection, String[] selectionArgs);

	public abstract int update(Uri uri, ContentValues values, String selection, String[] selectionArgs);

	public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
		throw new FileNotFoundException("No files supported by provider at " + uri);
	}

	public ParcelFileDescriptor openFile(Uri uri, String mode, CancellationSignal signal) throws FileNotFoundException {
		return openFile(uri, mode);
	}

	public AssetFileDescriptor openAssetFile(Uri uri, String mode) throws FileNotFoundException {
		ParcelFileDescriptor fd = openFile(uri, mode);
		return fd != null ? new AssetFileDescriptor(fd, 0, -1) : null;
	}

	public AssetFileDescriptor openAssetFile(Uri uri, String mode, CancellationSignal signal) throws FileNotFoundException {
		return openAssetFile(uri, mode);
	}

	protected final ParcelFileDescriptor openFileHelper(Uri uri, String mode) throws FileNotFoundException {
		Cursor c = query(uri, new String[] {"_data"}, null, null, null);
		int count = (c != null) ? c.getCount() : 0;
		if (count != 1) {
			if (c != null)
				c.close();
			if (count == 0)
				throw new FileNotFoundException("No entry for " + uri);
			throw new FileNotFoundException("Multiple items at " + uri);
		}
		c.moveToFirst();
		int i = c.getColumnIndex("_data");
		String path = (i >= 0 ? c.getString(i) : null);
		c.close();
		if (path == null)
			throw new FileNotFoundException("Column _data not found.");
		return ParcelFileDescriptor.open(new File(path), ParcelFileDescriptor.parseMode(mode));
	}

	public String[] getStreamTypes(Uri uri, String mimeTypeFilter) {
		return null;
	}

	public AssetFileDescriptor openTypedAssetFile(Uri uri, String mimeTypeFilter, Bundle opts) throws FileNotFoundException {
		if ("*/*".equals(mimeTypeFilter))
			return openAssetFile(uri, "r");
		String baseType = getType(uri);
		if (baseType != null && ClipDescription.compareMimeTypes(baseType, mimeTypeFilter))
			return openAssetFile(uri, "r");
		throw new FileNotFoundException("Can't open " + uri + " as type " + mimeTypeFilter);
	}

	public AssetFileDescriptor openTypedAssetFile(Uri uri, String mimeTypeFilter, Bundle opts, CancellationSignal signal) throws FileNotFoundException {
		return openTypedAssetFile(uri, mimeTypeFilter, opts);
	}

	public interface PipeDataWriter<T> {
		public void writeDataToPipe(ParcelFileDescriptor output, Uri uri, String mimeType, Bundle opts, T args);
	}

	/** The writer runs on a new thread of the caller's thread group (its app), not AsyncTask's pool. */
	public <T> ParcelFileDescriptor openPipeHelper(final Uri uri, final String mimeType, final Bundle opts, final T args, final PipeDataWriter<T> func) throws FileNotFoundException {
		final ParcelFileDescriptor[] fds;
		try {
			fds = ParcelFileDescriptor.createPipe();
		} catch (IOException e) {
			throw new FileNotFoundException("failure making pipe");
		}
		new Thread("ContentProvider.openPipeHelper") {
			@Override
			public void run() {
				try {
					func.writeDataToPipe(fds[1], uri, mimeType, opts, args);
				} finally {
					try {
						fds[1].close();
					} catch (IOException e) {
						Log.w(TAG, "Failure closing pipe", e);
					}
				}
			}
		}.start();
		return fds[0];
	}

	protected boolean isTemporary() {
		return false;
	}

	/** Stores the context and the info; unlike AOSP's, ATLProvider calls onCreate itself. */
	public void attachInfo(Context context, ProviderInfo info) {
		if (mContext != null)
			return;
		mContext = context;
		if (info != null) {
			setReadPermission(info.readPermission);
			setWritePermission(info.writePermission);
			setPathPermissions(info.pathPermissions);
		}
	}

	public ContentProviderResult[] applyBatch(String authority, ArrayList<ContentProviderOperation> operations) throws OperationApplicationException {
		return applyBatch(operations);
	}

	public ContentProviderResult[] applyBatch(ArrayList<ContentProviderOperation> operations) throws OperationApplicationException {
		final int numOperations = operations.size();
		final ContentProviderResult[] results = new ContentProviderResult[numOperations];
		for (int i = 0; i < numOperations; i++)
			results[i] = operations.get(i).apply(this, results, i);
		return results;
	}

	public Bundle call(String authority, String method, String arg, Bundle extras) {
		return call(method, arg, extras);
	}

	public Bundle call(String method, String arg, Bundle extras) {
		return null;
	}

	public void shutdown() {
		Log.w(TAG, "implement ContentProvider shutdown() to make sure all database connections are gracefully shutdown");
	}

	public void dump(FileDescriptor fd, PrintWriter writer, String[] args) {
		writer.println("nothing to dump");
	}

	/** @hide */
	public static String getAuthorityWithoutUserId(String auth) {
		if (auth == null)
			return null;
		return auth.substring(auth.lastIndexOf('@') + 1);
	}

	/** @hide */
	public static Uri maybeAddUserId(Uri uri, int userId) {
		if (uri == null)
			return null;
		if (userId != UserHandle.USER_CURRENT && ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
			String userInfo = uri.getUserInfo();
			if (userInfo == null || userInfo.isEmpty())
				return uri.buildUpon().encodedAuthority("" + userId + "@" + uri.getEncodedAuthority()).build();
		}
		return uri;
	}

	/**
	 * Fills the app's table: every manifest provider under each of its authorities, then the built-in
	 * {@code media} and {@link ATLPickedFiles#AUTHORITY}. Each is created now, as AOSP installs them
	 * before Application.onCreate; one in a private process ({@code :name}) on its first lookup.
	 */
	public static void createContentProviders(ATLLoadedApp app) {
		HashMap<String, ATLProvider> table = new HashMap<>();
		ArrayList<ATLProvider> created = new ArrayList<>();
		for (PackageParser.Provider provider : app.pkg.providers) {
			if (provider.info.authority == null)
				continue;
			ATLProvider atlProvider = new ATLProvider(app, provider);
			for (String authority : provider.info.authority.split(";"))
				table.put(authority, atlProvider);
			String process = provider.info.processName;
			if (process == null || process.indexOf(':') < 0)
				created.add(atlProvider);
		}
		table.put("media", new ATLProvider(new ATLMediaContentProvider(app)));
		table.put(ATLPickedFiles.AUTHORITY, new ATLProvider(app.picked_files));
		synchronized (app.providers) {
			app.providers.putAll(table);
		}
		for (ATLProvider atlProvider : created)
			load(atlProvider);
	}

	/** The app's provider for {@code authority}, created on first use; null when none. */
	static ContentProvider lookup(ATLLoadedApp app, String authority) {
		if (app == null || authority == null)
			return null;
		ATLProvider atlProvider;
		synchronized (app.providers) {
			atlProvider = app.providers.get(getAuthorityWithoutUserId(authority));
		}
		return atlProvider != null ? load(atlProvider) : null;
	}

	// ATLProvider's load has no lock of its own
	private static ContentProvider load(ATLProvider atlProvider) {
		synchronized (atlProvider) {
			return atlProvider.getContentProvider();
		}
	}
}

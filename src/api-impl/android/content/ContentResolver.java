/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/content/ContentResolver.java at android-security-10.0.0_r75,
 * Apache License 2.0; see licensing/AOSP.md.
 */
package android.content;

import android.accounts.Account;
import android.atl.ATLLoadedApp;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.content.res.AssetFileDescriptor;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.content.res.XmlResourceParser;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Log;
import android.util.Xml;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

/**
 * Concrete, unlike AOSP's: Context and PackageManager construct it. Every lookup goes to one app's
 * providers (the Context's process app, or the given app) and runs on the caller's thread.
 */
public class ContentResolver {
	private static final String TAG = "ContentResolver";
	private static final String SYNC_ADAPTER = "android.content.SyncAdapter";

	@Deprecated public static final String SYNC_EXTRAS_ACCOUNT = "account";
	public static final String SYNC_EXTRAS_EXPEDITED = "expedited";
	public static final String SYNC_EXTRAS_REQUIRE_CHARGING = "require_charging";
	@Deprecated public static final String SYNC_EXTRAS_FORCE = "force";
	public static final String SYNC_EXTRAS_IGNORE_SETTINGS = "ignore_settings";
	public static final String SYNC_EXTRAS_IGNORE_BACKOFF = "ignore_backoff";
	public static final String SYNC_EXTRAS_DO_NOT_RETRY = "do_not_retry";
	public static final String SYNC_EXTRAS_MANUAL = "force";
	public static final String SYNC_EXTRAS_UPLOAD = "upload";
	public static final String SYNC_EXTRAS_OVERRIDE_TOO_MANY_DELETIONS = "deletions_override";
	public static final String SYNC_EXTRAS_DISCARD_LOCAL_DELETIONS = "discard_deletions";
	public static final String SYNC_EXTRAS_EXPECTED_UPLOAD = "expected_upload";
	public static final String SYNC_EXTRAS_EXPECTED_DOWNLOAD = "expected_download";
	public static final String SYNC_EXTRAS_PRIORITY = "sync_priority";
	public static final String SYNC_EXTRAS_DISALLOW_METERED = "allow_metered";
	public static final String SYNC_EXTRAS_INITIALIZE = "initialize";
	public static final String SCHEME_CONTENT = "content";
	public static final String SCHEME_ANDROID_RESOURCE = "android.resource";
	public static final String SCHEME_FILE = "file";
	public static final String EXTRA_SIZE = "android.content.extra.SIZE";
	public static final String EXTRA_REFRESH_SUPPORTED = "android.content.extra.REFRESH_SUPPORTED";
	public static final String QUERY_ARG_SQL_SELECTION = "android:query-arg-sql-selection";
	public static final String QUERY_ARG_SQL_SELECTION_ARGS = "android:query-arg-sql-selection-args";
	public static final String QUERY_ARG_SQL_SORT_ORDER = "android:query-arg-sql-sort-order";
	public static final String QUERY_ARG_SQL_GROUP_BY = "android:query-arg-sql-group-by";
	public static final String QUERY_ARG_SQL_HAVING = "android:query-arg-sql-having";
	public static final String QUERY_ARG_SQL_LIMIT = "android:query-arg-sql-limit";
	public static final String QUERY_ARG_SORT_COLUMNS = "android:query-arg-sort-columns";
	public static final String QUERY_ARG_SORT_DIRECTION = "android:query-arg-sort-direction";
	public static final String QUERY_ARG_SORT_COLLATION = "android:query-arg-sort-collation";
	public static final String EXTRA_HONORED_ARGS = "android.content.extra.HONORED_ARGS";
	public static final int QUERY_SORT_DIRECTION_ASCENDING = 0;
	public static final int QUERY_SORT_DIRECTION_DESCENDING = 1;
	public static final String QUERY_ARG_OFFSET = "android:query-arg-offset";
	public static final String QUERY_ARG_LIMIT = "android:query-arg-limit";
	public static final String EXTRA_TOTAL_COUNT = "android.content.extra.TOTAL_COUNT";
	public static final String CURSOR_ITEM_BASE_TYPE = "vnd.android.cursor.item";
	public static final String CURSOR_DIR_BASE_TYPE = "vnd.android.cursor.dir";
	public static final String ANY_CURSOR_ITEM_TYPE = "vnd.android.cursor.item/*";
	public static final String MIME_TYPE_DEFAULT = "application/octet-stream";
	public static final int SYNC_ERROR_SYNC_ALREADY_IN_PROGRESS = 1;
	public static final int SYNC_ERROR_AUTHENTICATION = 2;
	public static final int SYNC_ERROR_IO = 3;
	public static final int SYNC_ERROR_PARSE = 4;
	public static final int SYNC_ERROR_CONFLICT = 5;
	public static final int SYNC_ERROR_TOO_MANY_DELETIONS = 6;
	public static final int SYNC_ERROR_TOO_MANY_RETRIES = 7;
	public static final int SYNC_ERROR_INTERNAL = 8;
	public static final int SYNC_OBSERVER_TYPE_SETTINGS = 1<<0;
	public static final int SYNC_OBSERVER_TYPE_PENDING = 1<<1;
	public static final int SYNC_OBSERVER_TYPE_ACTIVE = 1<<2;
	public static final int SYNC_OBSERVER_TYPE_STATUS = 1<<3;
	public static final int SYNC_OBSERVER_TYPE_ALL = 0x7fffffff;
	public static final int NOTIFY_SYNC_TO_NETWORK = 1<<0;
	public static final int NOTIFY_SKIP_NOTIFY_FOR_DESCENDANTS = 1<<1;

	private final Context mContext;
	private final ATLLoadedApp mApp;

	public ContentResolver(Context context) {
		mContext = context;
		mApp = null;
	}

	public ContentResolver(ATLLoadedApp app) {
		mContext = null;
		mApp = app;
	}

	private ATLLoadedApp app() {
		if (mApp != null)
			return mApp;
		return mContext != null ? mContext.atl_process_app() : null;
	}

	/** @hide */
	public int getUserId() {
		return UserHandle.myUserId();
	}

	private ContentProviderClient client(String authority) {
		ATLLoadedApp app = app();
		ContentProvider provider = ContentProvider.lookup(app, authority);
		return provider != null ? new ContentProviderClient(provider, authority, app.pkg.packageName) : null;
	}

	private ContentProviderClient client(Uri uri) {
		return SCHEME_CONTENT.equals(uri.getScheme()) ? client(uri.getAuthority()) : null;
	}

	/* Copyright (C) 2006 The Android Open Source Project: the public API of ContentResolver */
	public final String getType(Uri url) {
		Objects.requireNonNull(url, "url");
		ContentProviderClient client = client(url);
		if (client == null)
			return null;
		try {
			return client.getType(url);
		} catch (Exception e) {
			Log.w(TAG, "Failed to get type for: " + url + " (" + e.getMessage() + ")");
			return null;
		} finally {
			client.release();
		}
	}

	public String[] getStreamTypes(Uri url, String mimeTypeFilter) {
		Objects.requireNonNull(url, "url");
		Objects.requireNonNull(mimeTypeFilter, "mimeTypeFilter");
		ContentProviderClient client = client(url);
		if (client == null)
			return null;
		try {
			return client.getStreamTypes(url, mimeTypeFilter);
		} catch (RemoteException e) {
			return null;
		} finally {
			client.release();
		}
	}

	public final Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
		return query(uri, projection, selection, selectionArgs, sortOrder, null);
	}

	public final Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder, CancellationSignal cancellationSignal) {
		Bundle queryArgs = createSqlQueryBundle(selection, selectionArgs, sortOrder);
		return query(uri, projection, queryArgs, cancellationSignal);
	}

	public final Cursor query(Uri uri, String[] projection, Bundle queryArgs, CancellationSignal cancellationSignal) {
		Objects.requireNonNull(uri, "uri");
		ContentProviderClient client = client(uri);
		if (client == null)
			return null;
		try {
			return client.query(uri, projection, queryArgs, cancellationSignal);
		} catch (RemoteException e) {
			return null;
		} finally {
			client.release();
		}
	}

	public final Uri canonicalize(Uri url) {
		Objects.requireNonNull(url, "url");
		ContentProviderClient client = client(url);
		if (client == null)
			return null;
		try {
			return client.canonicalize(url);
		} catch (RemoteException e) {
			return null;
		} finally {
			client.release();
		}
	}

	public final Uri uncanonicalize(Uri url) {
		Objects.requireNonNull(url, "url");
		ContentProviderClient client = client(url);
		if (client == null)
			return null;
		try {
			return client.uncanonicalize(url);
		} catch (RemoteException e) {
			return null;
		} finally {
			client.release();
		}
	}

	public final boolean refresh(Uri url, Bundle args, CancellationSignal cancellationSignal) {
		Objects.requireNonNull(url, "url");
		ContentProviderClient client = client(url);
		if (client == null)
			return false;
		try {
			return client.refresh(url, args, cancellationSignal);
		} catch (RemoteException e) {
			return false;
		} finally {
			client.release();
		}
	}

	public final InputStream openInputStream(Uri uri) throws FileNotFoundException {
		Objects.requireNonNull(uri, "uri");
		String scheme = uri.getScheme();
		if (SCHEME_ANDROID_RESOURCE.equals(scheme)) {
			OpenResourceIdResult r = getResourceId(uri);
			try {
				return r.r.openRawResource(r.id);
			} catch (Resources.NotFoundException ex) {
				throw new FileNotFoundException("Resource does not exist: " + uri);
			}
		} else if (SCHEME_FILE.equals(scheme)) {
			return new FileInputStream(uri.getPath());
		} else {
			AssetFileDescriptor fd = openAssetFileDescriptor(uri, "r", null);
			try {
				return fd != null ? fd.createInputStream() : null;
			} catch (IOException e) {
				throw new FileNotFoundException("Unable to create stream");
			}
		}
	}

	public final OutputStream openOutputStream(Uri uri) throws FileNotFoundException {
		return openOutputStream(uri, "w");
	}

	public final OutputStream openOutputStream(Uri uri, String mode) throws FileNotFoundException {
		AssetFileDescriptor fd = openAssetFileDescriptor(uri, mode, null);
		try {
			return fd != null ? fd.createOutputStream() : null;
		} catch (IOException e) {
			throw new FileNotFoundException("Unable to create stream");
		}
	}

	public final ParcelFileDescriptor openFile(Uri uri, String mode, CancellationSignal signal) throws FileNotFoundException {
		return openFileDescriptor(uri, mode, signal);
	}

	public final ParcelFileDescriptor openFileDescriptor(Uri uri, String mode) throws FileNotFoundException {
		return openFileDescriptor(uri, mode, null);
	}

	public final ParcelFileDescriptor openFileDescriptor(Uri uri, String mode, CancellationSignal cancellationSignal) throws FileNotFoundException {
		AssetFileDescriptor afd = openAssetFileDescriptor(uri, mode, cancellationSignal);
		if (afd == null)
			return null;
		if (afd.getDeclaredLength() < 0)
			return afd.getParcelFileDescriptor();
		try {
			afd.close();
		} catch (IOException e) {
		}
		throw new FileNotFoundException("Not a whole file");
	}

	public final AssetFileDescriptor openAssetFile(Uri uri, String mode, CancellationSignal signal) throws FileNotFoundException {
		return openAssetFileDescriptor(uri, mode, signal);
	}

	public final AssetFileDescriptor openAssetFileDescriptor(Uri uri, String mode) throws FileNotFoundException {
		return openAssetFileDescriptor(uri, mode, null);
	}

	public final AssetFileDescriptor openAssetFileDescriptor(Uri uri, String mode, CancellationSignal cancellationSignal) throws FileNotFoundException {
		Objects.requireNonNull(uri, "uri");
		Objects.requireNonNull(mode, "mode");
		String scheme = uri.getScheme();
		if (SCHEME_ANDROID_RESOURCE.equals(scheme)) {
			if (!"r".equals(mode))
				throw new FileNotFoundException("Can't write resources: " + uri);
			OpenResourceIdResult r = getResourceId(uri);
			try {
				return r.r.openRawResourceFd(r.id);
			} catch (Resources.NotFoundException ex) {
				throw new FileNotFoundException("Resource does not exist: " + uri);
			}
		} else if (SCHEME_FILE.equals(scheme)) {
			ParcelFileDescriptor pfd = ParcelFileDescriptor.open(new File(uri.getPath()), ParcelFileDescriptor.parseMode(mode));
			return new AssetFileDescriptor(pfd, 0, -1);
		} else if ("r".equals(mode)) {
			return openTypedAssetFileDescriptor(uri, "*/*", null, cancellationSignal);
		}
		ContentProviderClient client = client(uri);
		if (client == null)
			throw new FileNotFoundException("No content provider: " + uri);
		try {
			return client.openAssetFile(uri, mode, cancellationSignal);
		} catch (RemoteException e) {
			throw new FileNotFoundException("Failed opening content provider: " + uri);
		} finally {
			client.release();
		}
	}

	public final AssetFileDescriptor openTypedAssetFile(Uri uri, String mimeTypeFilter, Bundle opts, CancellationSignal signal) throws FileNotFoundException {
		return openTypedAssetFileDescriptor(uri, mimeTypeFilter, opts, signal);
	}

	public final AssetFileDescriptor openTypedAssetFileDescriptor(Uri uri, String mimeType, Bundle opts) throws FileNotFoundException {
		return openTypedAssetFileDescriptor(uri, mimeType, opts, null);
	}

	public final AssetFileDescriptor openTypedAssetFileDescriptor(Uri uri, String mimeType, Bundle opts, CancellationSignal cancellationSignal) throws FileNotFoundException {
		Objects.requireNonNull(uri, "uri");
		Objects.requireNonNull(mimeType, "mimeType");
		ContentProviderClient client = client(uri);
		if (client == null)
			throw new FileNotFoundException("No content provider: " + uri);
		try {
			return client.openTypedAssetFileDescriptor(uri, mimeType, opts, cancellationSignal);
		} catch (RemoteException e) {
			throw new FileNotFoundException("Failed opening content provider: " + uri);
		} finally {
			client.release();
		}
	}

	/** @hide */
	public class OpenResourceIdResult {
		public Resources r;
		public int id;
	}

	/** @hide */
	public OpenResourceIdResult getResourceId(Uri uri) throws FileNotFoundException {
		String authority = uri.getAuthority();
		if (authority == null || authority.isEmpty())
			throw new FileNotFoundException("No authority: " + uri);
		Resources r;
		try {
			PackageManager pm = mContext != null ? mContext.getPackageManager() : app().getPackageManager();
			r = pm.getResourcesForApplication(authority);
		} catch (PackageManager.NameNotFoundException ex) {
			throw new FileNotFoundException("No package found for authority: " + uri);
		}
		List<String> path = uri.getPathSegments();
		if (path == null)
			throw new FileNotFoundException("No path: " + uri);
		int len = path.size();
		int id;
		if (len == 1) {
			try {
				id = Integer.parseInt(path.get(0));
			} catch (NumberFormatException e) {
				throw new FileNotFoundException("Single path segment is not a resource ID: " + uri);
			}
		} else if (len == 2) {
			id = r.getIdentifier(path.get(1), path.get(0), authority);
		} else {
			throw new FileNotFoundException("More than two path segments: " + uri);
		}
		if (id == 0)
			throw new FileNotFoundException("No resource found for: " + uri);
		OpenResourceIdResult res = new OpenResourceIdResult();
		res.r = r;
		res.id = id;
		return res;
	}

	public final Uri insert(Uri url, ContentValues values) {
		Objects.requireNonNull(url, "url");
		ContentProviderClient client = client(url);
		if (client == null)
			throw new IllegalArgumentException("Unknown URL " + url);
		try {
			return client.insert(url, values);
		} catch (RemoteException e) {
			return null;
		} finally {
			client.release();
		}
	}

	public ContentProviderResult[] applyBatch(String authority, ArrayList<ContentProviderOperation> operations) throws RemoteException, OperationApplicationException {
		Objects.requireNonNull(authority, "authority");
		Objects.requireNonNull(operations, "operations");
		ContentProviderClient client = client(authority);
		if (client == null)
			throw new IllegalArgumentException("Unknown authority " + authority);
		try {
			return client.applyBatch(operations);
		} finally {
			client.release();
		}
	}

	public final int bulkInsert(Uri url, ContentValues[] values) {
		Objects.requireNonNull(url, "url");
		Objects.requireNonNull(values, "values");
		ContentProviderClient client = client(url);
		if (client == null)
			throw new IllegalArgumentException("Unknown URL " + url);
		try {
			return client.bulkInsert(url, values);
		} catch (RemoteException e) {
			return 0;
		} finally {
			client.release();
		}
	}

	public final int delete(Uri url, String where, String[] selectionArgs) {
		Objects.requireNonNull(url, "url");
		ContentProviderClient client = client(url);
		if (client == null)
			throw new IllegalArgumentException("Unknown URL " + url);
		try {
			return client.delete(url, where, selectionArgs);
		} catch (RemoteException e) {
			return -1;
		} finally {
			client.release();
		}
	}

	public final int update(Uri uri, ContentValues values, String where, String[] selectionArgs) {
		Objects.requireNonNull(uri, "uri");
		ContentProviderClient client = client(uri);
		if (client == null)
			throw new IllegalArgumentException("Unknown URI " + uri);
		try {
			return client.update(uri, values, where, selectionArgs);
		} catch (RemoteException e) {
			return -1;
		} finally {
			client.release();
		}
	}

	public final Bundle call(Uri uri, String method, String arg, Bundle extras) {
		return call(uri.getAuthority(), method, arg, extras);
	}

	public final Bundle call(String authority, String method, String arg, Bundle extras) {
		Objects.requireNonNull(authority, "authority");
		Objects.requireNonNull(method, "method");
		ContentProviderClient client = client(authority);
		if (client == null)
			throw new IllegalArgumentException("Unknown authority " + authority);
		try {
			return client.call(authority, method, arg, extras);
		} catch (RemoteException e) {
			return null;
		} finally {
			client.release();
		}
	}

	public final ContentProviderClient acquireContentProviderClient(Uri uri) {
		Objects.requireNonNull(uri, "uri");
		return client(uri);
	}

	public final ContentProviderClient acquireContentProviderClient(String name) {
		Objects.requireNonNull(name, "name");
		return client(name);
	}

	public final ContentProviderClient acquireUnstableContentProviderClient(Uri uri) {
		return acquireContentProviderClient(uri);
	}

	public final ContentProviderClient acquireUnstableContentProviderClient(String name) {
		return acquireContentProviderClient(name);
	}

	// Observers are never called (:=general-todo::ATL-313=:).

	public final void registerContentObserver(Uri uri, boolean notifyForDescendants, ContentObserver observer) {
		Objects.requireNonNull(uri, "uri");
		Objects.requireNonNull(observer, "observer");
	}

	/** @hide */
	public final void registerContentObserver(Uri uri, boolean notifyForDescendents, ContentObserver observer, int userHandle) {
		registerContentObserver(uri, notifyForDescendents, observer);
	}

	public final void unregisterContentObserver(ContentObserver observer) {
		Objects.requireNonNull(observer, "observer");
	}

	public void notifyChange(Uri uri, ContentObserver observer) {
		notifyChange(uri, observer, true);
	}

	public void notifyChange(Uri uri, ContentObserver observer, boolean syncToNetwork) {
		notifyChange(uri, observer, syncToNetwork ? NOTIFY_SYNC_TO_NETWORK : 0);
	}

	public void notifyChange(Uri uri, ContentObserver observer, int flags) {
		Objects.requireNonNull(uri, "uri");
	}

	public void takePersistableUriPermission(Uri uri, int modeFlags) {
		Objects.requireNonNull(uri, "uri");
		app().picked_files.takePersistable(uri, modeFlags);
	}

	public void releasePersistableUriPermission(Uri uri, int modeFlags) {
		Objects.requireNonNull(uri, "uri");
		app().picked_files.releasePersistable(uri, modeFlags);
	}

	public List<UriPermission> getPersistedUriPermissions() {
		return app().picked_files.persisted();
	}

	/** @deprecated use {@link #requestSync(Account, String, Bundle)} */
	@Deprecated
	public void startSync(Uri uri, Bundle extras) {
		Account account = null;
		if (extras != null) {
			String accountName = extras.getString(SYNC_EXTRAS_ACCOUNT);
			if (accountName != null && !accountName.isEmpty())
				account = new Account(accountName, "com.google");
			extras.remove(SYNC_EXTRAS_ACCOUNT);
		}
		requestSync(account, uri != null ? uri.getAuthority() : null, extras);
	}

	/**
	 * Binds the calling app's sync adapter service for {@code authority} and the account's type,
	 * runs {@code onPerformSync} on the adapter's thread, then unbinds. Errors are logged.
	 */
	public static void requestSync(Account account, String authority, Bundle extras) {
		if (extras == null)
			throw new IllegalArgumentException("Must specify extras.");
		if (authority != null && authority.length() == 0)
			throw new IllegalArgumentException("Authority must be non-empty");
		validateSyncExtrasBundle(extras);
		ATLLoadedApp app = ATLLoadedApp.ofCurrentThread();
		if (app == null) {
			Log.w(TAG, "requestSync off an app's threads: not synced");
			return;
		}
		if (account == null || authority == null) {
			Log.w(TAG, "requestSync for every account or authority: not synced (:=general-todo::ATL-311=:)");
			return;
		}
		SyncBinding.start(app, account, authority, new Bundle(extras));
	}

	public static void validateSyncExtrasBundle(Bundle extras) {
		try {
			for (String key : extras.keySet()) {
				Object value = extras.get(key);
				if (value == null) continue;
				if (value instanceof Long) continue;
				if (value instanceof Integer) continue;
				if (value instanceof Boolean) continue;
				if (value instanceof Float) continue;
				if (value instanceof Double) continue;
				if (value instanceof String) continue;
				if (value instanceof Account) continue;
				throw new IllegalArgumentException("unexpected value type: "
						+ value.getClass().getName());
			}
		} catch (IllegalArgumentException e) {
			throw e;
		} catch (RuntimeException exc) {
			throw new IllegalArgumentException("error unparceling Bundle", exc);
		}
	}

	// Automatic and periodic sync, and sync state, are stubs (:=general-todo::ATL-312=:).

	/** @deprecated use {@link #cancelSync(Account, String)} */
	@Deprecated
	public void cancelSync(Uri uri) {
		cancelSync(null, uri != null ? uri.getAuthority() : null);
	}

	public static void cancelSync(Account account, String authority) {}

	public static boolean getSyncAutomatically(Account account, String authority) {
		return false;
	}

	public static void setSyncAutomatically(Account account, String authority, boolean sync) {}

	public static void addPeriodicSync(Account account, String authority, Bundle extras, long pollFrequency) {
		validateSyncExtrasBundle(extras);
		if (invalidPeriodicExtras(extras))
			throw new IllegalArgumentException("illegal extras were set");
	}

	/** @hide */
	public static boolean invalidPeriodicExtras(Bundle extras) {
		return extras.getBoolean(SYNC_EXTRAS_MANUAL, false)
		    || extras.getBoolean(SYNC_EXTRAS_DO_NOT_RETRY, false)
		    || extras.getBoolean(SYNC_EXTRAS_IGNORE_BACKOFF, false)
		    || extras.getBoolean(SYNC_EXTRAS_IGNORE_SETTINGS, false)
		    || extras.getBoolean(SYNC_EXTRAS_INITIALIZE, false)
		    || extras.getBoolean(SYNC_EXTRAS_FORCE, false)
		    || extras.getBoolean(SYNC_EXTRAS_EXPEDITED, false);
	}

	public static void removePeriodicSync(Account account, String authority, Bundle extras) {
		validateSyncExtrasBundle(extras);
	}

	public static int getIsSyncable(Account account, String authority) {
		return 1;
	}

	public static void setIsSyncable(Account account, String authority, int syncable) {}

	public static boolean getMasterSyncAutomatically() {
		return true;
	}

	public static void setMasterSyncAutomatically(boolean sync) {}

	public static boolean isSyncActive(Account account, String authority) {
		if (account == null)
			throw new IllegalArgumentException("account must not be null");
		if (authority == null)
			throw new IllegalArgumentException("authority must not be null");
		return false;
	}

	public static boolean isSyncPending(Account account, String authority) {
		return false;
	}

	/** @hide */
	public static Bundle createSqlQueryBundle(String selection, String[] selectionArgs, String sortOrder) {
		if (selection == null && selectionArgs == null && sortOrder == null)
			return null;
		Bundle queryArgs = new Bundle();
		if (selection != null)
			queryArgs.putString(QUERY_ARG_SQL_SELECTION, selection);
		if (selectionArgs != null)
			queryArgs.putStringArray(QUERY_ARG_SQL_SELECTION_ARGS, selectionArgs);
		if (sortOrder != null)
			queryArgs.putString(QUERY_ARG_SQL_SORT_ORDER, sortOrder);
		return queryArgs;
	}

	/** @hide */
	public static String createSqlSortClause(Bundle queryArgs) {
		String[] columns = queryArgs.getStringArray(QUERY_ARG_SORT_COLUMNS);
		if (columns == null || columns.length == 0)
			throw new IllegalArgumentException("Can't create sort clause without columns.");
		String query = String.join(", ", columns);
		int collation = queryArgs.getInt(QUERY_ARG_SORT_COLLATION, java.text.Collator.IDENTICAL);
		if (collation == java.text.Collator.PRIMARY || collation == java.text.Collator.SECONDARY)
			query += " COLLATE NOCASE";
		int sortDir = queryArgs.getInt(QUERY_ARG_SORT_DIRECTION, Integer.MIN_VALUE);
		if (sortDir != Integer.MIN_VALUE) {
			switch (sortDir) {
				case QUERY_SORT_DIRECTION_ASCENDING:
					query += " ASC";
					break;
				case QUERY_SORT_DIRECTION_DESCENDING:
					query += " DESC";
					break;
				default:
					throw new IllegalArgumentException("Unsupported sort direction value. See ContentResolver documentation for details.");
			}
		}
		return query;
	}

	/** One requestSync: bound with the adapter service's real name, unbound when the sync ends. */
	private static final class SyncBinding implements ServiceConnection, AbstractThreadedSyncAdapter.SyncCallback {
		private final ATLLoadedApp app;
		private final Account account;
		private final String authority;
		private final Bundle extras;

		private SyncBinding(ATLLoadedApp app, Account account, String authority, Bundle extras) {
			this.app = app;
			this.account = account;
			this.authority = authority;
			this.extras = extras;
		}

		static void start(ATLLoadedApp app, Account account, String authority, Bundle extras) {
			String className = adapterService(app, account.type, authority);
			if (className == null) {
				Log.w(TAG, "requestSync: no sync adapter for " + authority + " and account type " + account.type);
				return;
			}
			Intent intent = new Intent(SYNC_ADAPTER).setComponent(new ComponentName(app.pkg.packageName, className));
			if (app.bindServiceLoggingFailures(intent, new SyncBinding(app, account, authority, extras)) == null)
				Log.w(TAG, "requestSync: can't bind " + className);
		}

		private static String adapterService(ATLLoadedApp app, String accountType, String authority) {
			PackageManager pm = app.getPackageManager();
			for (PackageParser.Service service : app.pkg.services) {
				boolean filtered = false;
				for (PackageParser.ServiceIntentInfo filter : service.intents)
					filtered |= filter.matchAction(SYNC_ADAPTER);
				if (!filtered)
					continue;
				XmlResourceParser parser = service.info.loadXmlMetaData(pm, SYNC_ADAPTER);
				if (parser == null)
					continue;
				try {
					int type;
					while ((type = parser.next()) != XmlPullParser.END_DOCUMENT && type != XmlPullParser.START_TAG) {}
					if (!"sync-adapter".equals(parser.getName())) {
						Log.w(TAG, service.className + ": sync adapter meta-data must start with sync-adapter");
						continue;
					}
					Resources res = pm.getResourcesForApplication(service.info.applicationInfo);
					TypedArray sa = res.obtainAttributes(Xml.asAttributeSet(parser), com.android.internal.R.styleable.SyncAdapter);
					try {
						if (authority.equals(sa.getString(com.android.internal.R.styleable.SyncAdapter_contentAuthority))
						    && accountType.equals(sa.getString(com.android.internal.R.styleable.SyncAdapter_accountType)))
							return service.className;
					} finally {
						sa.recycle();
					}
				} catch (XmlPullParserException | IOException | PackageManager.NameNotFoundException e) {
					Log.w(TAG, "reading " + service.className + "'s sync adapter meta-data", e);
				} finally {
					parser.close();
				}
			}
			return null;
		}

		@Override
		public void onServiceConnected(ComponentName name, IBinder binder) {
			if (!(binder instanceof AbstractThreadedSyncAdapter.SyncAdapterBinder)) {
				Log.w(TAG, name.flattenToShortString() + " gave no getSyncAdapterBinder(): not synced");
				app.unbindService(this);
				return;
			}
			try {
				((AbstractThreadedSyncAdapter.SyncAdapterBinder)binder).startSync(this, authority, account, extras);
			} catch (RuntimeException e) {
				Log.e(TAG, "starting the sync of " + authority, e);
				app.unbindService(this);
			}
		}

		@Override
		public void onServiceDisconnected(ComponentName name) {}

		@Override
		public void onFinished(SyncResult result) {
			Log.i(TAG, "sync of " + authority + " finished: " + result);
			app.unbindService(this);
		}
	}
}

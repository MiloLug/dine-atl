/*
 * Portions Copyright (C) 2006 The Android Open Source Project, from
 * core/java/android/content/ContentProvider.java at android-security-10.0.0_r75; the rest is ATL's.
 */

package android.content;

import android.atl.ATLLoadedApp;
import android.atl.ATLMediaContentProvider;
import android.atl.ATLPickedFiles;
import android.atl.ATLProvider;
import android.content.pm.PackageParser;
import android.content.pm.ProviderInfo;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import java.io.FileNotFoundException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

public abstract class ContentProvider {
	private Context context;

	/** @hide the app's own providers, at its start */
	public static void createContentProviders(ATLLoadedApp app) {
		HashMap<String, ATLProvider> atl_providers = app.providers;
		atl_providers.put("media", new ATLProvider(new ATLMediaContentProvider(app)));
		atl_providers.put(ATLPickedFiles.AUTHORITY, new ATLProvider(app.picked_files));
		for (PackageParser.Provider provider_parsed : app.pkg.providers) {
			String process_name = provider_parsed.info.processName;
			if (process_name != null && process_name.contains(":")) {
				/* NOTE: even if it doesn't contain `:`, if it's not null we probably
				 * need to check what it's requesting; `:` means it wants us to spawn
				 * a new process, which we currently don't support */
				System.out.println("not creating provider " + provider_parsed.className + ", it wants to be started in a new process (" + process_name + ")");
				continue;
			}
			if (provider_parsed.info.authority == null)
				continue;
			// android:authorities is a ';'-separated list
			ATLProvider provider = new ATLProvider(app, provider_parsed);
			for (String authority : provider_parsed.info.authority.split(";"))
				atl_providers.put(authority, provider);
		}
		// getContentProvider() initializes the content providers,
		// we also opportunistically remove the ones that failed to load
		atl_providers.values().removeIf(new Predicate<ATLProvider>() {
			@Override
			public boolean test(ATLProvider atlProvider) {
				return atlProvider.getContentProvider() == null;
			}
		});
	}

	// the app's own providers
	static ContentProvider atl_get_content_provider(ATLLoadedApp app, String authority) {
		ATLProvider atlProvider = app.providers.get(authority);
		return atlProvider == null ? null : atlProvider.getContentProvider();
	}

	public boolean onCreate() { return false; }

	public Context getContext() {
		return context;
	}

	public abstract Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder);

	public abstract Uri insert(Uri uri, ContentValues values);

	public abstract int update(Uri uri, ContentValues values, String selection, String[] selectionArgs);

	public abstract int delete(Uri uri, String selection, String[] selectionArgs);

	public abstract String getType(Uri uri);

	public abstract ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException;

	public AssetFileDescriptor openAssetFile(Uri uri, String mode) throws FileNotFoundException {
		ParcelFileDescriptor fd = openFile(uri, mode);
		return fd != null ? new AssetFileDescriptor(fd, 0, -1) : null;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public String[] getStreamTypes(Uri uri, String mimeTypeFilter) {
		return null;
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public AssetFileDescriptor openTypedAssetFile(Uri uri, String mimeTypeFilter, Bundle opts) throws FileNotFoundException {
		if ("*/*".equals(mimeTypeFilter)) {
			// If they can take anything, the untyped open call is good enough.
			return openAssetFile(uri, "r");
		}
		String baseType = getType(uri);
		if (baseType != null && ClipDescription.compareMimeTypes(baseType, mimeTypeFilter)) {
			// Use old untyped open call if this provider has a type for this
			// URI and it matches the request.
			return openAssetFile(uri, "r");
		}
		throw new FileNotFoundException("Can't open " + uri + " as type " + mimeTypeFilter);
	}

	/* Copyright (C) 2006 The Android Open Source Project */
	public AssetFileDescriptor openTypedAssetFile(Uri uri, String mimeTypeFilter, Bundle opts, CancellationSignal signal) throws FileNotFoundException {
		return openTypedAssetFile(uri, mimeTypeFilter, opts);
	}

	public void attachInfo(Context context, ProviderInfo provider) {
		this.context = context;
	}

	// calls come only from the provider's own app
	public String getCallingPackage() {
		return context != null ? context.getPackageName() : null;
	}
}

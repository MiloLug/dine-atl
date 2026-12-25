// SPDX-License-Identifier: MIT
package android.atl;

import android.content.ContentProvider;
import android.content.pm.PackageParser;
import android.util.Log;

/** A content provider of a loaded app, made at its first use. */
public final class ATLProvider {
	private static final String TAG = "ATLProvider";

	private final ATLLoadedApp app;
	private final PackageParser.Provider declared;
	private ContentProvider provider;
	private boolean made;

	public ATLProvider(ATLLoadedApp app, PackageParser.Provider declared) {
		this.app = app;
		this.declared = declared;
	}

	/** For a provider that is ready. */
	public ATLProvider(ContentProvider provider) {
		this.app = null;
		this.declared = null;
		this.provider = provider;
		this.made = true;
	}

	/** Null when it couldn't be made; it isn't tried again. */
	public synchronized ContentProvider getContentProvider() {
		if (!made) {
			made = true; // before onCreate, which may ask for its own provider
			try {
				ContentProvider created = (ContentProvider)app.loadClass(declared.className).getConstructor().newInstance();
				provider = created;
				created.attachInfo(app.getApplication(), declared.info);
				created.onCreate();
			} catch (Exception | Error e) {
				provider = null;
				Log.e(TAG, "Unable to get provider " + declared.className, e);
			}
		}
		return provider;
	}
}

/* SPDX-License-Identifier: MIT */
package android.media;

import android.content.Context;
import android.net.Uri;

/** There is no media store: no scan runs and no listener hears of one. */
public class MediaScannerConnection {
	public static void scanFile(Context context, String[] paths, String[] mimeTypes, OnScanCompletedListener callback) {
	}

	public interface OnScanCompletedListener {
		void onScanCompleted(String path, Uri uri);
	}

	public interface MediaScannerConnectionClient extends OnScanCompletedListener {
		void onMediaScannerConnected();
	}
}

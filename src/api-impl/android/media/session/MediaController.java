/* SPDX-License-Identifier: MIT */
package android.media.session;

import android.content.Context;
import android.media.MediaMetadata;

public final class MediaController {
	public MediaController(Context context, MediaSession.Token token) {
		if (context == null)
			throw new IllegalArgumentException("context shouldn't be null");
		if (token == null)
			throw new IllegalArgumentException("token shouldn't be null");
	}

	public MediaMetadata getMetadata() {
		return null;
	}

	public CharSequence getQueueTitle() {
		return null;
	}
}

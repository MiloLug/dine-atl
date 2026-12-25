/* SPDX-License-Identifier: MIT */
package android.service.media;

import android.app.Service;
import android.content.Intent;
import android.media.session.MediaSession;
import android.os.IBinder;

/** No browser can connect. */
public abstract class MediaBrowserService extends Service {
	private MediaSession.Token mSessionToken;

	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}

	public void setSessionToken(MediaSession.Token token) {
		if (token != null && mSessionToken != null)
			throw new IllegalStateException("The session token has already been set.");
		mSessionToken = token;
	}

	public MediaSession.Token getSessionToken() {
		return mSessionToken;
	}

	public void notifyChildrenChanged(String parentId) {
		if (parentId == null)
			throw new IllegalArgumentException("parentId cannot be null in notifyChildrenChanged");
	}
}

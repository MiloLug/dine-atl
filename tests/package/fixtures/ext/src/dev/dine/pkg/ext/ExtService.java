// SPDX-License-Identifier: MIT
package dev.dine.pkg.ext;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

public class ExtService extends Service {
	public static volatile Service started;

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		started = this;
		return START_NOT_STICKY;
	}

	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}
}

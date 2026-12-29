// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

public class BindService extends Service {
	@Override
	public IBinder onBind(Intent intent) {
		throw new IllegalStateException("crash in onBind");
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		throw new IllegalStateException("crash in onStartCommand");
	}

	@Override
	public String toString() {
		return "BindService";
	}
}

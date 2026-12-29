// SPDX-License-Identifier: MIT
package dev.dine.crashes;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

public class CreateService extends Service {
	@Override
	public void onCreate() {
		super.onCreate();
		throw new IllegalStateException("crash in a service");
	}

	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}
}

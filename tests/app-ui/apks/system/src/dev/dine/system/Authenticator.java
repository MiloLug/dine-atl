// SPDX-License-Identifier: MIT
package dev.dine.system;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** Declares the account type; never bound. */
public class Authenticator extends Service {
	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}
}

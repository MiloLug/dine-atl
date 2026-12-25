// SPDX-License-Identifier: MIT
package dev.dine.framework.system;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

// Declares the suite's account types; ATL reads its meta-data and never binds to it.
public class AuthenticatorService extends Service {
	public static class CustomTokens extends AuthenticatorService {}

	@Override
	public IBinder onBind(Intent intent) {
		throw new IllegalStateException("authenticators don't run");
	}
}

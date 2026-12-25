// SPDX-License-Identifier: MIT
package dev.dine.pkg.acct;

/** Declares the account type; never bound. */
public class Authenticator extends android.app.Service {
	@Override
	public android.os.IBinder onBind(android.content.Intent intent) {
		return null;
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.accounts;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.content.Context;
import android.os.SystemClock;

/* An account of the APK's own type, added, read and removed. */
final class Accounts implements Runnable {
	private static final String TYPE = "dev.dine.accounts.account";

	private final Context context;
	private final Runnable next;

	Accounts(Context context, Runnable next) {
		this.context = context;
		this.next = next;
	}

	private static void log(String line) {
		MainActivity.log("accounts " + line);
	}

	@Override
	public void run() {
		AccountManager manager = AccountManager.get(context);
		long start = SystemClock.elapsedRealtime();
		manager.getAccounts();
		log("first-list ms " + (SystemClock.elapsedRealtime() - start));
		Account ada = new Account("ada", TYPE);
		start = SystemClock.elapsedRealtime();
		manager.removeAccountExplicitly(ada);
		log("first-remove ms " + (SystemClock.elapsedRealtime() - start));

		log("add " + manager.addAccountExplicitly(ada, "pw", null) + " again " + manager.addAccountExplicitly(ada, "pw", null));
		manager.setAuthToken(ada, "read", "t1");
		Account[] listed = manager.getAccountsByType(TYPE);
		log("list " + listed.length + " same " + (listed.length == 1 && listed[0].equals(ada)));
		log("password same " + "pw".equals(manager.getPassword(ada)) + " token same " + "t1".equals(manager.peekAuthToken(ada, "read")));
		log("remove " + manager.removeAccountExplicitly(ada) + " left " + manager.getAccountsByType(TYPE).length);
		next.run();
	}
}

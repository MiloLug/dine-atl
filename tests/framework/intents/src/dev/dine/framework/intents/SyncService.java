// SPDX-License-Identifier: MIT
package dev.dine.framework.intents;

import android.accounts.Account;
import android.app.Service;
import android.content.AbstractThreadedSyncAdapter;
import android.content.ContentProviderClient;
import android.content.Intent;
import android.content.SyncResult;
import android.os.Bundle;
import android.os.IBinder;
import java.util.concurrent.CountDownLatch;

/** A sync adapter's service, as an app declares one; SyncTest reads what reached it. */
public class SyncService extends Service {
	static final class Sync {
		final String service;
		final Account account;
		final Bundle extras;
		final String authority;
		final ContentProviderClient provider;

		Sync(String service, Account account, Bundle extras, String authority, ContentProviderClient provider) {
			this.service = service;
			this.account = account;
			this.extras = extras;
			this.authority = authority;
			this.provider = provider;
		}
	}

	static volatile CountDownLatch performed = new CountDownLatch(1);
	static volatile CountDownLatch destroyed = new CountDownLatch(1);
	static volatile Sync last;

	private AbstractThreadedSyncAdapter adapter;

	@Override
	public void onCreate() {
		String service = getClass().getSimpleName();
		adapter = new AbstractThreadedSyncAdapter(this, false) {
			@Override
			public void onPerformSync(Account account, Bundle extras, String authority, ContentProviderClient provider, SyncResult syncResult) {
				last = new Sync(service, account, extras, authority, provider);
				performed.countDown();
			}
		};
	}

	@Override
	public IBinder onBind(Intent intent) {
		return adapter.getSyncAdapterBinder();
	}

	@Override
	public void onDestroy() {
		destroyed.countDown();
	}

	/** Declared for another account type: never the one a request for SyncTest's account binds. */
	public static class Other extends SyncService {}
}

// SPDX-License-Identifier: MIT
package dev.dine.framework.intents;

import android.accounts.Account;
import android.content.ContentResolver;
import android.os.Bundle;
import android.test.AndroidTestCase;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** requestSync binds the app's adapter for the account type and authority, runs it, then unbinds. */
public class SyncTest extends AndroidTestCase {
	private static final String TYPE = "dev.dine.framework.intents.account";
	// -Xint with every suite running at once
	private static final int WAIT_S = 30;

	public void testRequestSyncRunsTheMatchingAdapter() throws Exception {
		SyncService.performed = new CountDownLatch(1);
		SyncService.destroyed = new CountDownLatch(1);
		SyncService.last = null;
		Account account = new Account("someone", TYPE);
		Bundle extras = new Bundle();
		extras.putString("k", "v");
		extras.putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true);
		ContentResolver.requestSync(account, CallProvider.AUTHORITY, extras);
		assertTrue("onPerformSync wasn't called", SyncService.performed.await(WAIT_S, TimeUnit.SECONDS));
		SyncService.Sync sync = SyncService.last;
		assertEquals("SyncService", sync.service);
		assertEquals("someone", sync.account.name);
		assertEquals(TYPE, sync.account.type);
		assertEquals(CallProvider.AUTHORITY, sync.authority);
		assertEquals("v", sync.extras.getString("k"));
		assertTrue(sync.extras.getBoolean(ContentResolver.SYNC_EXTRAS_MANUAL));
		assertNotNull(sync.provider);
		assertTrue(sync.provider.getLocalContentProvider() instanceof CallProvider);
		assertTrue("the adapter's service wasn't unbound", SyncService.destroyed.await(WAIT_S, TimeUnit.SECONDS));
	}

	public void testRequestSyncChecksItsArguments() {
		Account account = new Account("someone", TYPE);
		try {
			ContentResolver.requestSync(account, CallProvider.AUTHORITY, null);
			fail("null extras");
		} catch (IllegalArgumentException e) {
		}
		Bundle wrongType = new Bundle();
		wrongType.putIntArray("k", new int[] {1});
		try {
			ContentResolver.requestSync(account, CallProvider.AUTHORITY, wrongType);
			fail("an extra of a type a sync can't carry");
		} catch (IllegalArgumentException e) {
		}
	}

	public void testTheSyncSettingsAnswerAsStubs() {
		Account account = new Account("someone", TYPE);
		assertTrue(ContentResolver.getMasterSyncAutomatically());
		assertEquals(1, ContentResolver.getIsSyncable(account, CallProvider.AUTHORITY));
		assertFalse(ContentResolver.getSyncAutomatically(account, CallProvider.AUTHORITY));
		assertFalse(ContentResolver.isSyncActive(account, CallProvider.AUTHORITY));
		assertFalse(ContentResolver.isSyncPending(account, CallProvider.AUTHORITY));
		Bundle manual = new Bundle();
		manual.putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true);
		try {
			ContentResolver.addPeriodicSync(account, CallProvider.AUTHORITY, manual, 3600);
			fail("a periodic sync with SYNC_EXTRAS_MANUAL");
		} catch (IllegalArgumentException e) {
		}
		ContentResolver.addPeriodicSync(account, CallProvider.AUTHORITY, new Bundle(), 3600);
		ContentResolver.removePeriodicSync(account, CallProvider.AUTHORITY, new Bundle());
	}
}

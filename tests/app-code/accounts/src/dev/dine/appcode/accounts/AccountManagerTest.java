// SPDX-License-Identifier: MIT
package dev.dine.appcode.accounts;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.accounts.AccountManagerFuture;
import android.accounts.AuthenticatorDescription;
import android.accounts.AuthenticatorException;
import android.accounts.OnAccountsUpdateListener;
import android.atl.ATLLoadedApp;
import android.atl.ATLLoadedAppManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import dev.dine.appcode.helpers.OneVm;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

// Accounts as AOSP's AccountManagerService keeps them for the app that declares their type, and
// with --one-vm for another app, screen.
public class AccountManagerTest extends android.test.InstrumentationTestCase {
	private static final String TYPE = "dev.dine.appcode.accounts";
	private static final String CUSTOM = "dev.dine.appcode.accounts.custom";
	private static final String OTHER = "dev.dine.appcode.screen";
	private static final int WAIT_S = 10;

	private final Account ada = new Account("ada", TYPE);
	private final Account bob = new Account("bob", TYPE);
	private Context context;
	private AccountManager manager;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		manager = AccountManager.get(context);
		removeAll();
	}

	@Override
	protected void tearDown() throws Exception {
		removeAll();
		super.tearDown();
	}

	private void removeAll() {
		for (String type : new String[] {TYPE, CUSTOM})
			for (Account account : manager.getAccountsByType(type))
				manager.removeAccountExplicitly(account);
	}

	private static void assertAccounts(Account[] actual, Account... expected) {
		assertEquals(Arrays.asList(expected), Arrays.asList(actual));
	}

	private static void assertSecurity(String what, Runnable call) {
		try {
			call.run();
		} catch (SecurityException e) {
			return;
		}
		fail(what + ": no SecurityException");
	}

	public void testTheServiceIsOnePerApp() throws Exception {
		assertNotNull(manager);
		assertSame(manager, context.getSystemService(Context.ACCOUNT_SERVICE));
		assertSame(manager, context.getSystemService(AccountManager.class));
		assertSame(manager, AccountManager.get(context.getApplicationContext()));
	}

	public void testAnAccountIsListedByItsType() {
		assertTrue(manager.addAccountExplicitly(ada, "pw", null));
		assertTrue(manager.addAccountExplicitly(bob, null, null));
		assertAccounts(manager.getAccountsByType(TYPE), ada, bob);
		assertTrue(Arrays.asList(manager.getAccounts()).containsAll(Arrays.asList(ada, bob)));
		assertAccounts(manager.getAccountsByType(CUSTOM));
		assertTrue(manager.removeAccountExplicitly(ada));
		assertFalse(manager.removeAccountExplicitly(ada));
		assertAccounts(manager.getAccountsByType(TYPE), bob);
	}

	public void testASecondAddChangesNothing() {
		assertTrue(manager.addAccountExplicitly(ada, "first", null));
		assertFalse(manager.addAccountExplicitly(ada, "second", null));
		assertEquals("first", manager.getPassword(ada));
	}

	// AOSP asks the person which one; an app handles AuthenticatorException, a checked one
	public void testAChoiceBetweenAccountsIsAnAuthenticatorException() throws Exception {
		assertTrue(manager.addAccountExplicitly(ada, "pw", null));
		assertTrue(manager.addAccountExplicitly(bob, "pw", null));
		AccountManagerFuture<Bundle> token = manager.getAuthTokenByFeatures(TYPE, "read", null, null, null, null, null, null);
		try {
			fail("got " + token.getResult(WAIT_S, TimeUnit.SECONDS));
		} catch (AuthenticatorException e) {
			assertEquals("no way to ask which account to use", e.getMessage());
		}
	}

	public void testAnAddOfAnUndeclaredTypeThrows() {
		assertSecurity("add", () -> manager.addAccountExplicitly(new Account("ada", "dev.dine.nowhere"), null, null));
	}

	public void testANameOver200CharactersIsRefused() {
		assertFalse(manager.addAccountExplicitly(new Account(new String(new char[201]).replace('\0', 'n'), TYPE), null, null));
	}

	public void testTheDescriptionComesFromTheManifest() {
		AuthenticatorDescription own = null;
		for (AuthenticatorDescription type : manager.getAuthenticatorTypes())
			if (type.type.equals(TYPE))
				own = type;
		assertNotNull(own);
		assertEquals(context.getPackageName(), own.packageName);
		assertEquals("accounts", context.getString(own.labelId));
		assertFalse(own.customTokens);
	}

	public void testUserDataAndPasswordReadBack() {
		Bundle data = new Bundle();
		data.putString("k", "v");
		assertTrue(manager.addAccountExplicitly(ada, "pw", data));
		assertEquals("pw", manager.getPassword(ada));
		assertEquals("v", manager.getUserData(ada, "k"));
		assertNull(manager.getUserData(ada, "other"));
		manager.setUserData(ada, "k", "v2");
		assertEquals("v2", manager.getUserData(ada, "k"));
		manager.setUserData(ada, "k", null);
		assertNull(manager.getUserData(ada, "k"));
		manager.clearPassword(ada);
		assertNull(manager.getPassword(ada));
		manager.setUserData(bob, "k", "v");
		assertNull(manager.getUserData(bob, "k"));
	}

	public void testTokensArePeekedInvalidatedAndDroppedByANewPassword() {
		assertTrue(manager.addAccountExplicitly(ada, "pw", null));
		assertNull(manager.peekAuthToken(ada, "read"));
		manager.setAuthToken(ada, "read", "t1");
		manager.setAuthToken(ada, "write", "t2");
		assertEquals("t1", manager.peekAuthToken(ada, "read"));
		manager.invalidateAuthToken(TYPE, "t1");
		assertNull(manager.peekAuthToken(ada, "read"));
		assertEquals("t2", manager.peekAuthToken(ada, "write"));
		manager.setPassword(ada, "pw2");
		assertNull(manager.peekAuthToken(ada, "write"));
		assertEquals("pw2", manager.getPassword(ada));
	}

	private static void assertNoAuthenticator(AccountManagerFuture<?> future) throws Exception {
		try {
			future.getResult(WAIT_S, TimeUnit.SECONDS);
		} catch (AuthenticatorException e) {
			assertEquals("bind failure", e.getMessage());
			return;
		}
		fail("no AuthenticatorException");
	}

	public void testGetAuthTokenAnswersAStoredTokenOnly() throws Exception {
		Account custom = new Account("ada", CUSTOM);
		assertTrue(manager.addAccountExplicitly(ada, null, null));
		assertTrue(manager.addAccountExplicitly(custom, null, null));
		assertNoAuthenticator(manager.getAuthToken(ada, "read", null, false, null, null));
		manager.setAuthToken(ada, "read", "t1");
		Bundle result = manager.getAuthToken(ada, "read", null, false, null, null).getResult(WAIT_S, TimeUnit.SECONDS);
		assertEquals("t1", result.getString(AccountManager.KEY_AUTHTOKEN));
		assertEquals("ada", result.getString(AccountManager.KEY_ACCOUNT_NAME));
		assertEquals("t1", manager.blockingGetAuthToken(ada, "read", false));
		manager.setAuthToken(custom, "read", "t1");
		assertNoAuthenticator(manager.getAuthToken(custom, "read", null, false, null, null));
	}

	public void testWhatNeedsAnAuthenticatorFails() throws Exception {
		assertTrue(manager.addAccountExplicitly(ada, null, null));
		assertNoAuthenticator(manager.addAccount(TYPE, null, null, null, null, null, null));
		assertNoAuthenticator(manager.confirmCredentials(ada, null, null, null, null));
		assertNoAuthenticator(manager.updateCredentials(ada, "read", null, null, null, null));
		assertFalse(manager.hasFeatures(ada, new String[] {"f"}, null, null).getResult(WAIT_S, TimeUnit.SECONDS));
		assertAccounts(manager.getAccountsByTypeAndFeatures(TYPE, null, null, null).getResult(WAIT_S, TimeUnit.SECONDS), ada);
		assertAccounts(manager.getAccountsByTypeAndFeatures(TYPE, new String[] {"f"}, null, null).getResult(WAIT_S, TimeUnit.SECONDS));
	}

	public void testRemoveAccountAnswersThroughItsFutureAndCallback() throws Exception {
		assertTrue(manager.addAccountExplicitly(ada, null, null));
		BlockingQueue<AccountManagerFuture<Boolean>> called = new LinkedBlockingQueue<>();
		Looper[] looper = new Looper[1];
		AccountManagerFuture<Boolean> future = manager.removeAccount(ada, done -> {
			looper[0] = Looper.myLooper();
			called.add(done);
		}, null);
		assertTrue(future.getResult(WAIT_S, TimeUnit.SECONDS));
		assertSame(future, called.poll(WAIT_S, TimeUnit.SECONDS));
		assertSame(context.getMainLooper(), looper[0]);
		assertAccounts(manager.getAccountsByType(TYPE));
	}

	public void testARenameKeepsTheRestAndRefusesATakenName() throws Exception {
		assertTrue(manager.addAccountExplicitly(ada, "pw", null));
		assertTrue(manager.addAccountExplicitly(bob, null, null));
		try {
			manager.renameAccount(ada, "bob", null, null).getResult(WAIT_S, TimeUnit.SECONDS);
			fail("renamed onto bob");
		} catch (IllegalArgumentException expected) {
		}
		Account eve = manager.renameAccount(ada, "eve", null, null).getResult(WAIT_S, TimeUnit.SECONDS);
		assertEquals(new Account("eve", TYPE), eve);
		assertEquals(new HashSet<>(Arrays.asList(eve, bob)), new HashSet<>(Arrays.asList(manager.getAccountsByType(TYPE))));
		assertEquals("pw", manager.getPassword(eve));
		assertEquals("ada", manager.getPreviousName(eve));
		assertNull(manager.getPassword(ada));
	}

	private static Account[] next(BlockingQueue<Account[]> updates) throws InterruptedException {
		Account[] accounts = updates.poll(WAIT_S, TimeUnit.SECONDS);
		assertNotNull("no update in " + WAIT_S + " s", accounts);
		return accounts;
	}

	public void testAListenerHearsChangesUntilItIsRemoved() throws Exception {
		BlockingQueue<Account[]> updates = new LinkedBlockingQueue<>();
		AtomicInteger removedCalls = new AtomicInteger();
		OnAccountsUpdateListener listener = updates::add, removed = accounts -> removedCalls.incrementAndGet();
		manager.addOnAccountsUpdatedListener(removed, null, false);
		manager.addOnAccountsUpdatedListener(listener, null, false, new String[] {TYPE});
		try {
			manager.removeOnAccountsUpdatedListener(removed);
			assertTrue(manager.addAccountExplicitly(ada, null, null));
			assertAccounts(next(updates), ada);
			assertTrue(manager.removeAccountExplicitly(ada));
			assertAccounts(next(updates));
			// a call to it would have been posted along with those
			assertEquals(0, removedCalls.get());
		} finally {
			manager.removeOnAccountsUpdatedListener(listener);
		}
	}

	public void testARemovalIsBroadcast() throws Exception {
		getInstrumentation().waitForIdleSync(); // setUp's removals are broadcast too
		BlockingQueue<String> removed = new LinkedBlockingQueue<>();
		CountDownLatch changed = new CountDownLatch(2);
		BroadcastReceiver receiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				if (AccountManager.LOGIN_ACCOUNTS_CHANGED_ACTION.equals(intent.getAction()))
					changed.countDown();
				else
					removed.add(intent.getStringExtra(AccountManager.KEY_ACCOUNT_NAME) + " " + intent.getStringExtra(AccountManager.KEY_ACCOUNT_TYPE));
			}
		};
		IntentFilter filter = new IntentFilter(AccountManager.LOGIN_ACCOUNTS_CHANGED_ACTION);
		filter.addAction(AccountManager.ACTION_ACCOUNT_REMOVED);
		context.registerReceiver(receiver, filter);
		try {
			manager.addAccountExplicitly(ada, null, null);
			manager.removeAccountExplicitly(ada);
			assertEquals("ada " + TYPE, removed.poll(WAIT_S, TimeUnit.SECONDS));
			assertTrue(changed.await(WAIT_S, TimeUnit.SECONDS));
		} finally {
			context.unregisterReceiver(receiver);
		}
	}

	public void testAnAccountSurvivesAParcel() {
		Parcel parcel = Parcel.obtain();
		try {
			ada.writeToParcel(parcel, 0);
			parcel.setDataPosition(0);
			Account read = Account.CREATOR.createFromParcel(parcel);
			assertEquals(ada, read);
			assertEquals(ada.hashCode(), read.hashCode());
			assertEquals(TYPE, read.type);
		} finally {
			parcel.recycle();
		}
		assertFalse(ada.equals(bob));
		assertFalse(ada.equals(new Account("ada", CUSTOM)));
	}

	public void testVisibilityStartsFromTheDefaults() {
		assertTrue(manager.addAccountExplicitly(ada, null, null, Collections.singletonMap(context.getPackageName(), AccountManager.VISIBILITY_NOT_VISIBLE)));
		assertEquals("the owner always sees its account", AccountManager.VISIBILITY_VISIBLE,
		             manager.getAccountVisibility(ada, context.getPackageName()));
		assertAccounts(manager.getAccountsByType(TYPE), ada);
		assertEquals(AccountManager.VISIBILITY_NOT_VISIBLE, manager.getAccountVisibility(ada, "dev.dine.nowhere"));
		assertFalse(manager.setAccountVisibility(ada, "dev.dine.nowhere", AccountManager.VISIBILITY_VISIBLE));
		String key = AccountManager.PACKAGE_NAME_KEY_LEGACY_NOT_VISIBLE;
		assertEquals(AccountManager.VISIBILITY_USER_MANAGED_NOT_VISIBLE, manager.getAccountVisibility(ada, key));
		assertTrue(manager.setAccountVisibility(ada, key, AccountManager.VISIBILITY_VISIBLE));
		Map<String, Integer> stored = manager.getPackagesAndVisibilityForAccount(ada);
		assertEquals(Integer.valueOf(AccountManager.VISIBILITY_VISIBLE), stored.get(key));
	}

	// screen in this VM, which ends long after this app; null in a run without it
	private static ATLLoadedApp otherApp() throws InterruptedException {
		ATLLoadedApp otherApp = ATLLoadedAppManager.peekAppFromPackageName(OTHER);
		long end = System.currentTimeMillis() + 60_000;
		while (otherApp != null && !(otherApp.started && otherApp.main_looper != null)) {
			assertTrue("the other app never started", System.currentTimeMillis() < end);
			Thread.sleep(50);
		}
		assertTrue("the other app has ended", otherApp != null || !OneVm.started(OTHER));
		return otherApp;
	}

	public void testAnotherAppGetsNoSecretsAndSeesNothing() throws Exception {
		ATLLoadedApp app = otherApp();
		if (app == null)
			return;
		AccountManager other = app.accountManager();
		assertNotSame(manager, other);
		assertTrue(manager.addAccountExplicitly(ada, "pw", null));
		manager.setAuthToken(ada, "read", "t1");
		assertAccounts(other.getAccountsByType(TYPE));
		assertSecurity("getPassword", () -> other.getPassword(ada));
		assertSecurity("getUserData", () -> other.getUserData(ada, "k"));
		assertSecurity("peekAuthToken", () -> other.peekAuthToken(ada, "read"));
		assertSecurity("setPassword", () -> other.setPassword(ada, "x"));
		assertSecurity("setAuthToken", () -> other.setAuthToken(ada, "read", "x"));
		assertSecurity("addAccountExplicitly", () -> other.addAccountExplicitly(bob, null, null));
		assertSecurity("removeAccountExplicitly", () -> other.removeAccountExplicitly(ada));
		assertSecurity("setAccountVisibility", () -> other.setAccountVisibility(ada, OTHER, AccountManager.VISIBILITY_VISIBLE));
		assertNoAuthenticator(other.getAuthToken(ada, "read", null, false, null, null));
		other.invalidateAuthToken(TYPE, "t1");
		assertNull(manager.peekAuthToken(ada, "read"));
	}

	// a context of another package acts as the app that made it
	public void testAPackageContextIsNoWayIn() throws Exception {
		ATLLoadedApp app = otherApp();
		if (app == null)
			return;
		assertSame(manager, AccountManager.get(context.createPackageContext(OTHER, 0)));
	}

	public void testAGrantedAppSeesTheAccountAndHearsOfIt() throws Exception {
		ATLLoadedApp app = otherApp();
		if (app == null)
			return;
		AccountManager other = app.accountManager();
		BlockingQueue<Account[]> updates = new LinkedBlockingQueue<>();
		OnAccountsUpdateListener listener = updates::add;
		HandlerOwner here = new HandlerOwner();
		other.addOnAccountsUpdatedListener(listener, here.handler, false, new String[] {TYPE});
		try {
			assertTrue(manager.addAccountExplicitly(ada, "pw", null));
			assertTrue(manager.setAccountVisibility(ada, OTHER, AccountManager.VISIBILITY_VISIBLE));
			assertAccounts(other.getAccountsByType(TYPE), ada);
			assertAccounts(next(updates), ada);
			assertSecurity("getPassword", () -> other.getPassword(ada));
			assertTrue(manager.removeAccountExplicitly(ada));
			assertAccounts(next(updates));
		} finally {
			other.removeOnAccountsUpdatedListener(listener);
			here.quit();
		}
	}

	private static final class HandlerOwner {
		final android.os.HandlerThread thread = new android.os.HandlerThread("accounts");
		final Handler handler;

		HandlerOwner() {
			thread.start();
			handler = new Handler(thread.getLooper());
		}

		void quit() {
			thread.quit();
		}
	}
}

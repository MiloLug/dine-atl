// SPDX-License-Identifier: MIT
package dev.dine.pkg.tests;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.accounts.OnAccountsUpdateListener;
import android.atl.ATLInstaller;
import android.atl.ATLLoadedApp;
import android.atl.ATLPaths;
import android.atl.ATLRegistry;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.database.Cursor;
import android.database.SQLException;
import android.database.sqlite.SQLiteDatabase;
import android.system.Os;
import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

// Accounts across packages, updates and removals. acct, acctpeer (acct's certificate) and acctrival
// (another one) declare one account type; each test acts as them through a record of its own.
public class AccountTest extends android.test.InstrumentationTestCase {
	private static final String TYPE = "dev.dine.pkg.account";
	private static final String ACCT = "dev.dine.pkg.acct";
	private static final String PEER = "dev.dine.pkg.acctpeer";
	private static final String RIVAL = "dev.dine.pkg.acctrival";
	private static final String SECRET = "hunter2-secret";
	private static final String[] TABLES = {"accounts", "account_data", "account_tokens", "account_visibility"};

	private final Account ada = new Account("ada", TYPE);

	@Override
	protected void tearDown() throws Exception {
		sql("DROP TRIGGER IF EXISTS planted");
		for (String pkg : new String[] {ACCT, PEER, RIVAL})
			if (ATLRegistry.get().row(pkg) != null)
				assertEquals(PackageInstaller.STATUS_SUCCESS, ATLInstaller.uninstall(pkg).status);
		sql("DELETE FROM accounts");
		super.tearDown();
	}

	private static ATLInstaller.Result commit(String fixture) throws Exception {
		return ATLInstaller.commit(ATLInstaller.stage(Fixtures.apk(fixture)), false, false, null);
	}

	private static void install(String... fixtures) throws Exception {
		for (String fixture : fixtures)
			assertEquals(PackageInstaller.STATUS_SUCCESS, commit(fixture).status);
	}

	private static void uninstall(String pkg) {
		assertEquals(PackageInstaller.STATUS_SUCCESS, ATLInstaller.uninstall(pkg).status);
	}

	/** The installed package's manager, as a process started now would have it. */
	private static AccountManager as(String pkg) {
		return ATLLoadedApp.load(ATLRegistry.get().pkg(pkg)).accountManager();
	}

	private static SQLiteDatabase open() {
		return SQLiteDatabase.openDatabase(new File(ATLPaths.prefix_dir, "registry.sqlite").getPath(), null,
		                                   SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING);
	}

	private void sql(String statement) {
		AccountManager.get(getInstrumentation().getTargetContext()).getAccounts(); // makes the tables
		try (SQLiteDatabase db = open()) {
			db.execSQL(statement);
		}
	}

	private static int rows(String table) {
		try (SQLiteDatabase db = open(); Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + table, null)) {
			c.moveToFirst();
			return c.getInt(0);
		}
	}

	private void addFull(AccountManager manager) {
		assertTrue(manager.addAccountExplicitly(ada, SECRET, null));
		manager.setUserData(ada, "k", "v");
		manager.setAuthToken(ada, "read", SECRET);
	}

	private static void assertAccounts(AccountManager manager, Account... expected) {
		assertEquals(Arrays.asList(expected), Arrays.asList(manager.getAccountsByType(TYPE)));
	}

	private static void assertSecurity(Runnable call) {
		try {
			call.run();
		} catch (SecurityException e) {
			assertFalse(e.toString().contains(SECRET));
			return;
		}
		fail("no SecurityException");
	}

	public void testTheSameCertificateCountsAsTheOwner() throws Exception {
		install("acct", "acctpeer", "acctrival");
		addFull(as(ACCT));
		assertEquals(ACCT, as(PEER).getAuthenticatorTypes()[0].packageName);
		assertEquals(SECRET, as(PEER).getPassword(ada));
		assertAccounts(as(PEER), ada);
		AccountManager rival = as(RIVAL);
		assertAccounts(rival);
		assertSecurity(() -> rival.getPassword(ada));
		assertSecurity(() -> rival.setPassword(ada, SECRET));
		assertSecurity(() -> rival.addAccountExplicitly(new Account("eve", TYPE), SECRET, null));
	}

	public void testTheFirstInstalledHoldsTheType() throws Exception {
		install("acctrival", "acct");
		assertSecurity(() -> as(ACCT).addAccountExplicitly(ada, null, null));
		addFull(as(RIVAL));
		assertSecurity(() -> as(ACCT).getPassword(ada));
		uninstall(RIVAL);
		assertAccounts(as(ACCT));
		assertTrue(as(ACCT).addAccountExplicitly(ada, null, null));
	}

	public void testAnUpdateKeepsTheAccounts() throws Exception {
		install("acct");
		addFull(as(ACCT));
		assertAccounts(as(ACCT), ada);
		install("acct-v2");
		assertAccounts(as(ACCT), ada);
		assertEquals(SECRET, as(ACCT).getPassword(ada));
		assertEquals(SECRET, as(ACCT).peekAuthToken(ada, "read"));
	}

	public void testAnUpdateThatDeclaresTheTypeLateDoesNotTakeIt() throws Exception {
		install("acct-v3", "acctrival");
		addFull(as(RIVAL));
		install("acct-v4");
		assertSecurity(() -> as(ACCT).getPassword(ada));
		assertAccounts(as(ACCT));
		assertEquals(SECRET, as(RIVAL).getPassword(ada));
	}

	public void testAccountsWaitForTheirTypeToBeDeclaredAgain() throws Exception {
		install("acct", "acctrival");
		addFull(as(ACCT));
		install("acct-v3");
		assertAccounts(as(ACCT));
		assertSecurity(() -> as(ACCT).getPassword(ada));
		assertSecurity(() -> as(RIVAL).addAccountExplicitly(ada, null, null));
		install("acct-v4");
		assertAccounts(as(ACCT), ada);
		assertEquals(SECRET, as(ACCT).getPassword(ada));
	}

	public void testAViewerHearsOfAnUninstall() throws Exception {
		install("acct");
		addFull(as(ACCT));
		Context context = getInstrumentation().getTargetContext();
		assertTrue(as(ACCT).setAccountVisibility(ada, context.getPackageName(), AccountManager.VISIBILITY_VISIBLE));
		AccountManager viewer = AccountManager.get(context);
		assertAccounts(viewer, ada);
		getInstrumentation().waitForIdleSync(); // the notices so far
		BlockingQueue<Account[]> updates = new LinkedBlockingQueue<>();
		BlockingQueue<String> removed = new LinkedBlockingQueue<>();
		OnAccountsUpdateListener listener = updates::add;
		BroadcastReceiver receiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				removed.add(intent.getStringExtra(AccountManager.KEY_ACCOUNT_NAME));
			}
		};
		viewer.addOnAccountsUpdatedListener(listener, null, false);
		context.registerReceiver(receiver, new IntentFilter(AccountManager.ACTION_ACCOUNT_REMOVED));
		try {
			uninstall(ACCT);
			Account[] left = updates.poll(10, TimeUnit.SECONDS);
			assertNotNull("the listener heard nothing", left);
			assertEquals(0, left.length);
			assertEquals("ada", removed.poll(10, TimeUnit.SECONDS));
		} finally {
			context.unregisterReceiver(receiver);
			viewer.removeOnAccountsUpdatedListener(listener);
		}
	}

	public void testAnUninstallTakesTheAccounts() throws Exception {
		install("acct", "acctrival");
		addFull(as(ACCT));
		assertTrue(as(ACCT).setAccountVisibility(ada, RIVAL, AccountManager.VISIBILITY_VISIBLE));
		for (String table : TABLES)
			assertEquals(table, 1, rows(table));
		uninstall(ACCT);
		for (String table : TABLES)
			assertEquals(table, 0, rows(table));
	}

	public void testAViewersUninstallTakesWhatItWasShown() throws Exception {
		install("acct", "acctrival");
		addFull(as(ACCT));
		assertTrue(as(ACCT).setAccountVisibility(ada, RIVAL, AccountManager.VISIBILITY_VISIBLE));
		assertAccounts(as(RIVAL), ada);
		uninstall(RIVAL);
		assertEquals(0, rows("account_visibility"));
		assertAccounts(as(ACCT), ada);
	}

	// as an uninstall by a build without the tables leaves accounts
	public void testANewInstallClearsOrphans() throws Exception {
		install("acct");
		addFull(as(ACCT));
		sql("UPDATE accounts SET owner = '" + RIVAL + "'");
		install("acctrival");
		for (String table : TABLES)
			assertEquals(table, 0, rows(table));
	}

	public void testAFailedDeleteFailsTheUninstallWhole() throws Exception {
		install("acct");
		addFull(as(ACCT));
		sql("CREATE TRIGGER planted BEFORE DELETE ON accounts BEGIN SELECT RAISE(ABORT, 'planted'); END");
		assertEquals(PackageInstaller.STATUS_FAILURE, ATLInstaller.uninstall(ACCT).status);
		ATLRegistry.Row row = ATLRegistry.get().row(ACCT);
		assertNotNull(row);
		assertTrue(ATLRegistry.get().file(row.apks[0]).isFile());
		assertEquals(SECRET, as(ACCT).getPassword(ada));
		assertEquals(SECRET, as(ACCT).peekAuthToken(ada, "read"));
		sql("DROP TRIGGER planted");
		uninstall(ACCT);
	}

	public void testAFailedDeleteFailsTheInstallWhole() throws Exception {
		install("acct");
		addFull(as(ACCT));
		sql("UPDATE accounts SET owner = '" + RIVAL + "'");
		sql("CREATE TRIGGER planted BEFORE DELETE ON accounts BEGIN SELECT RAISE(ABORT, 'planted'); END");
		assertEquals(PackageInstaller.STATUS_FAILURE, commit("acctrival").status);
		assertNull(ATLRegistry.get().row(RIVAL));
		String[] versions = ATLRegistry.get().file("apps/" + RIVAL).list();
		assertTrue(versions == null || versions.length == 0);
		sql("DROP TRIGGER planted");
		install("acctrival");
	}

	public void testAFailedWriteNamesNoSecret() throws Exception {
		install("acct");
		addFull(as(ACCT));
		sql("CREATE TRIGGER planted BEFORE UPDATE ON accounts BEGIN SELECT RAISE(ABORT, 'planted'); END");
		try {
			as(ACCT).setPassword(ada, SECRET + "2");
			fail("the write passed");
		} catch (SQLException e) {
			for (Throwable t = e; t != null; t = t.getCause())
				assertFalse(t.toString().contains(SECRET));
		}
		assertEquals(SECRET, as(ACCT).getPassword(ada));
		assertEquals("the tokens' delete rolled back", SECRET, as(ACCT).peekAuthToken(ada, "read"));
	}

	public void testAnAppThatOutlivesItsPackageManagesNothing() throws Exception {
		install("acct");
		AccountManager stale = as(ACCT);
		uninstall(ACCT);
		assertSecurity(() -> stale.addAccountExplicitly(ada, null, null));
		install("acct");
		addFull(as(ACCT));
		assertSecurity(() -> stale.getPassword(ada));
	}

	/** ATLAccountStore's only method of the name, on the store. */
	private static Object store(String name, Object... args) throws Exception {
		Class<?> store = Class.forName("android.atl.ATLAccountStore");
		Method get = store.getDeclaredMethod("get");
		get.setAccessible(true);
		for (Method method : store.getDeclaredMethods()) {
			if (!method.getName().equals(name) || method.getParameterCount() != args.length)
				continue;
			method.setAccessible(true);
			try {
				return method.invoke(get.invoke(null), args);
			} catch (InvocationTargetException e) {
				throw new AssertionError(e.getCause());
			}
		}
		throw new NoSuchMethodException(name);
	}

	private static boolean insert(String owner, int uid) throws Exception {
		return (boolean)store("insert", "eve", TYPE, owner, uid, null, Collections.emptyMap(), Collections.emptyMap(), 100);
	}

	// what a write looked up may be gone by its transaction, and a like account in its place
	public void testAWriteToAGoneAccountMissesItsSuccessor() throws Exception {
		install("acct");
		addFull(as(ACCT));
		Object stale = store("account", "ada", TYPE);
		assertTrue(as(ACCT).removeAccountExplicitly(ada));
		addFull(as(ACCT));
		assertFalse((boolean)store("setPassword", stale, "other"));
		assertFalse((boolean)store("rename", stale, "eve"));
		assertAccounts(as(ACCT), ada);
		assertEquals(SECRET, as(ACCT).getPassword(ada));
	}

	public void testAPreinstalledStandInGetsNoAccounts() throws Exception {
		ATLRegistry.Row gms = ATLRegistry.get().row("com.google.android.gms");
		assertTrue(gms.generated);
		assertFalse(insert(gms.name, gms.uid));
	}

	// what the owner check read may be stale by the insert's transaction
	public void testAnInsertChecksItsOwnerAgain() throws Exception {
		install("acct", "acctrival");
		int uid = ATLRegistry.get().row(ACCT).uid;
		addFull(as(ACCT));
		assertFalse("another package holds the type", insert(RIVAL, ATLRegistry.get().row(RIVAL).uid));
		uninstall(ACCT);
		assertFalse("uninstalled", insert(ACCT, uid));
		install("acct");
		assertFalse("installed anew", insert(ACCT, uid));
		assertEquals(0, rows("accounts"));
		assertTrue(insert(ACCT, ATLRegistry.get().row(ACCT).uid));
	}

	public void testTheDatabaseIsTheHostUsersAlone() throws Exception {
		as(getInstrumentation().getTargetContext().getPackageName()).getAccounts();
		for (String suffix : new String[] {"", "-wal", "-shm"})
			assertEquals(suffix, 0600, Os.stat(new File(ATLPaths.prefix_dir, "registry.sqlite").getPath() + suffix).st_mode & 0777);
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.appcode.intents;

import android.atl.ATLLoadedApp;
import android.atl.ATLLoadedAppManager;
import android.content.ContentProviderClient;
import android.content.ContentProviderOperation;
import android.content.ContentProviderResult;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.OperationApplicationException;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.test.AndroidTestCase;
import dev.dine.appcode.helpers.OneVm;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.Callable;

/** ContentResolver's calls into this app's providers, and what it answers for an authority it lacks. */
public class ProviderCallTest extends AndroidTestCase {
	private static final String PKG = "dev.dine.appcode.intents";
	private static final Uri NOWHERE = Uri.parse("content://dev.dine.appcode.intents.nowhere/x");

	private ContentResolver resolver() {
		return getContext().getContentResolver();
	}

	private static void assertIllegalArgument(String what, Callable<?> call) throws Exception {
		try {
			call.call();
			fail(what + " didn't throw");
		} catch (IllegalArgumentException e) {
		}
	}

	public void testCallReachesTheProviderByEveryForm() throws Exception {
		Bundle extras = new Bundle();
		extras.putString("k", "v");
		CallProvider.calledAuthority = null;
		Bundle byUri = resolver().call(CallProvider.ROWS, "m1", "a1", extras);
		assertEquals("m1", byUri.getString("method"));
		assertEquals("a1", byUri.getString("arg"));
		assertEquals("v", byUri.getString("extra"));
		assertEquals(CallProvider.AUTHORITY, CallProvider.calledAuthority);

		CallProvider.calledAuthority = null;
		Bundle byAuthority = resolver().call(CallProvider.AUTHORITY, "m2", null, null);
		assertEquals("m2", byAuthority.getString("method"));
		assertNull(byAuthority.getString("extra"));
		assertEquals(CallProvider.AUTHORITY, CallProvider.calledAuthority);

		CallProvider.calledAuthority = null;
		try (ContentProviderClient client = resolver().acquireContentProviderClient(CallProvider.AUTHORITY)) {
			assertNotNull(client);
			assertEquals("m3", client.call("m3", "a3", null).getString("method"));
		}
		assertEquals(CallProvider.AUTHORITY, CallProvider.calledAuthority);
	}

	public void testTheCallingPackageIsSetOnlyDuringACall() throws Exception {
		CallProvider.callingPackageInCall = null;
		CallProvider.callingPackageCleared = "unset";
		CallProvider.callingPackageRestored = null;
		resolver().call(CallProvider.ROWS, "m", null, null);
		assertEquals(PKG, CallProvider.callingPackageInCall);
		assertNull(CallProvider.callingPackageCleared);
		assertEquals(PKG, CallProvider.callingPackageRestored);
		try (ContentProviderClient client = resolver().acquireContentProviderClient(CallProvider.ROWS)) {
			assertNull(client.getLocalContentProvider().getCallingPackage());
		}
	}

	public void testApplyBatchAppliesEachOperation() throws Exception {
		ArrayList<ContentProviderOperation> ops = new ArrayList<>();
		ops.add(ContentProviderOperation.newInsert(CallProvider.ROWS).withValue("name", "first").build());
		ops.add(ContentProviderOperation.newInsert(CallProvider.ROWS).withValue("name", "second").build());
		int before = CallProvider.inserted.size();
		ContentProviderResult[] results = resolver().applyBatch(CallProvider.AUTHORITY, ops);
		assertEquals(2, results.length);
		assertEquals(ContentUris.withAppendedId(CallProvider.ROWS, before + 1), results[0].uri);
		assertEquals(ContentUris.withAppendedId(CallProvider.ROWS, before + 2), results[1].uri);
		assertEquals("second", CallProvider.inserted.get(before + 1).getAsString("name"));
		try (Cursor cursor = resolver().query(CallProvider.ROWS, null, null, null, null)) {
			assertTrue(cursor.moveToFirst());
			assertEquals(before + 2, cursor.getInt(0));
		}
	}

	public void testApplyBatchStopsAtAFailingOperation() throws Exception {
		ArrayList<ContentProviderOperation> ops = new ArrayList<>();
		ops.add(ContentProviderOperation.newUpdate(CallProvider.ROWS).withValue("name", "x").withExpectedCount(1).build());
		try {
			resolver().applyBatch(CallProvider.AUTHORITY, ops);
			fail("an update of 0 rows passed its expected count of 1");
		} catch (OperationApplicationException e) {
		}
	}

	public void testBulkInsertInsertsEachRow() {
		int before = CallProvider.inserted.size();
		ContentValues a = new ContentValues();
		a.put("name", "a");
		ContentValues b = new ContentValues();
		b.put("name", "b");
		assertEquals(2, resolver().bulkInsert(CallProvider.ROWS, new ContentValues[] {a, b}));
		assertEquals(before + 2, CallProvider.inserted.size());
	}

	public void testAPipeReadsBack() throws Exception {
		try (InputStream in = resolver().openInputStream(CallProvider.PIPE)) {
			byte[] buf = new byte[64];
			int n = 0;
			for (int r; (r = in.read(buf, n, buf.length - n)) > 0;)
				n += r;
			assertEquals("piped", new String(buf, 0, n, StandardCharsets.UTF_8));
		}
	}

	public void testAnUnknownAuthorityAnswersAsAosp() throws Exception {
		ContentValues values = new ContentValues();
		values.put("k", 1);
		assertIllegalArgument("insert", () -> resolver().insert(NOWHERE, values));
		assertIllegalArgument("bulkInsert", () -> resolver().bulkInsert(NOWHERE, new ContentValues[] {values}));
		assertIllegalArgument("update", () -> resolver().update(NOWHERE, values, null, null));
		assertIllegalArgument("delete", () -> resolver().delete(NOWHERE, null, null));
		assertIllegalArgument("call", () -> resolver().call(NOWHERE, "m", null, null));
		assertIllegalArgument("applyBatch", () -> resolver().applyBatch(NOWHERE.getAuthority(), new ArrayList<>()));
		assertNull(resolver().query(NOWHERE, null, null, null, null));
		assertNull(resolver().getType(NOWHERE));
		assertNull(resolver().acquireContentProviderClient(NOWHERE));
	}

	// one that isn't exported; beside its app an expected failure (:=bug-tracker::ATL-521=:)
	public void testAnotherAppsProviderIsNotReachable() throws Exception {
		Uri other = Uri.parse("content://dev.dine.appcode.installer.one/x");
		ATLLoadedApp installer = ATLLoadedAppManager.peekAppFromPackageName("dev.dine.appcode.installer");
		assertTrue("installer has ended", installer != null || !OneVm.started("dev.dine.appcode.installer"));
		if (installer != null) {
			// --one-vm: wait until installer has published its providers, so the lookup below could find them
			long end = System.currentTimeMillis() + 60_000;
			while (true) {
				synchronized (installer.providers) {
					if (installer.providers.containsKey(other.getAuthority()))
						break;
				}
				assertTrue("installer never published " + other.getAuthority(), System.currentTimeMillis() < end);
				Thread.sleep(50);
			}
		}
		if (installer == null) { // not installed
			assertNull(resolver().query(other, null, null, null, null));
			assertIllegalArgument("call", () -> resolver().call(other, "m", null, null));
			return;
		}
		assertDenied("query", () -> resolver().query(other, null, null, null, null));
		assertDenied("call", () -> resolver().call(other, "m", null, null));
	}

	private static void assertDenied(String what, Runnable call) {
		try {
			call.run();
		} catch (SecurityException e) {
			assertTrue(e.getMessage(), e.getMessage().startsWith("Permission Denial: opening provider "));
			return;
		}
		fail(what + ": no SecurityException");
	}

	public void testTypesComeFromTheProvider() {
		assertEquals("text/plain", resolver().getType(CallProvider.PIPE));
		assertNull(resolver().getType(CallProvider.ROWS));
	}
}

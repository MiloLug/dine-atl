// SPDX-License-Identifier: MIT
package dev.dine.appcode.sharing;

import android.atl.ATLTestHooks;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.webkit.MimeTypeMap;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

// The host picker's grants as content://atl.picked URIs: only the app a grant went to opens it, with
// its modes; AOSP's persistable permissions over them; the types of the files and MimeTypeMap.
public class PickedFilesTest extends android.test.InstrumentationTestCase {
	private static final int READ = Intent.FLAG_GRANT_READ_URI_PERMISSION;
	private static final int WRITE = Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
	private static final int PERSISTABLE = Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;
	private static final byte[] PNG = {(byte)0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R',
	                                   0, 0, 0, 1, 0, 0, 0, 1, 8, 6, 0, 0, 0, 0x1f, 0x15, (byte)0xc4, (byte)0x89};
	// NULs make it binary to a content sniffer, which then knows no type for it
	private static final byte[] BINARY = {0, 1, 2, 0, (byte)0xfe, (byte)0xff, 0, 3};

	private Context context;
	private ContentResolver resolver;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		resolver = context.getContentResolver();
	}

	private File write(String name, byte[] bytes) throws IOException {
		File file = new File(context.getFilesDir(), name);
		try (OutputStream out = new FileOutputStream(file)) {
			out.write(bytes);
		}
		return file;
	}

	private Uri grant(String name, byte[] bytes, int modes) throws IOException {
		return ATLTestHooks.grantPicked(context, write(name, bytes).getPath(), modes);
	}

	private static String read(InputStream in) throws IOException {
		try (InputStream stream = in) {
			StringBuilder text = new StringBuilder();
			for (int c; (c = stream.read()) != -1;)
				text.append((char)c);
			return text.toString();
		}
	}

	private String denial(String what, Uri uri, String suffix) {
		return "Permission Denial: " + what + " android.atl.ATLPickedFiles uri " + uri + " from pid=" + Process.myPid() + ", uid=" +
		    context.getApplicationInfo().uid + suffix;
	}

	private String readDenial(Uri uri) {
		return denial("reading", uri, " requires that you obtain access using ACTION_OPEN_DOCUMENT or related APIs");
	}

	private interface Call {
		void run() throws Exception;
	}

	private static void assertThrows(Class<? extends Exception> type, String message, Call call) throws Exception {
		try {
			call.run();
		} catch (Exception e) {
			if (!type.isInstance(e))
				throw e;
			assertEquals(message, e.getMessage());
			return;
		}
		fail("no " + type.getSimpleName() + ": " + message);
	}

	public void testTheUriNamesTheFile() throws Exception {
		Uri uri = grant("named.txt", "named".getBytes(), READ);
		assertEquals("content", uri.getScheme());
		assertEquals("atl.picked", uri.getAuthority());
		assertEquals("named.txt", uri.getLastPathSegment());
		assertEquals(2, uri.getPathSegments().size());
		assertEquals("named", read(resolver.openInputStream(uri)));
	}

	public void testAnotherAppsGrantIsDenied() throws Exception {
		Uri uri = ATLTestHooks.grantPicked(null, write("other.txt", "other".getBytes()).getPath(), READ | WRITE | PERSISTABLE);
		assertThrows(SecurityException.class, readDenial(uri), () -> resolver.openInputStream(uri));
		assertThrows(SecurityException.class, readDenial(uri), () -> resolver.query(uri, null, null, null, null));
		assertNull(resolver.getType(uri));
		assertThrows(SecurityException.class, "No persistable permission grants found for UID " + context.getApplicationInfo().uid + " and Uri " + uri.toSafeString() + " [user 0]",
		             () -> resolver.takePersistableUriPermission(uri, READ));
		assertThrows(SecurityException.class, "No permission grants found for UID " + context.getApplicationInfo().uid + " and Uri " + uri.toSafeString(),
		             () -> resolver.releasePersistableUriPermission(uri, READ));
	}

	public void testUrisOfNoGrantAreDenied() throws Exception {
		Uri malformed = Uri.parse("content://atl.picked/abc/x.txt"), bare = Uri.parse("content://atl.picked"),
		    // the ids start from the clock in microseconds
		    old = Uri.parse("content://atl.picked/1/x.txt");
		for (Uri uri : new Uri[] {malformed, bare, old}) {
			assertThrows(SecurityException.class, readDenial(uri), () -> resolver.openFileDescriptor(uri, "r"));
			assertThrows(SecurityException.class, readDenial(uri), () -> resolver.query(uri, null, null, null, null));
			assertNull(uri.toString(), resolver.getType(uri));
		}
	}

	public void testAReadGrantDoesntWrite() throws Exception {
		Uri uri = grant("read.txt", "read".getBytes(), READ);
		assertThrows(SecurityException.class, denial("writing", uri, " requires android.permission.MANAGE_DOCUMENTS, or grantUriPermission()"),
		             () -> resolver.openFileDescriptor(uri, "w"));
		assertThrows(SecurityException.class, denial("writing", uri, " requires android.permission.MANAGE_DOCUMENTS, or grantUriPermission()"),
		             () -> resolver.openOutputStream(uri));
		assertEquals("read", read(resolver.openInputStream(uri)));
	}

	public void testAWriteGrantWritesTheFile() throws Exception {
		File file = write("write.txt", "old".getBytes());
		Uri uri = ATLTestHooks.grantPicked(context, file.getPath(), WRITE);
		try (OutputStream out = resolver.openOutputStream(uri)) {
			out.write("new".getBytes());
		}
		assertEquals("new", read(new FileInputStream(file)));
		assertThrows(SecurityException.class, readDenial(uri), () -> resolver.openInputStream(uri));
		assertThrows(UnsupportedOperationException.class, "Delete not supported", () -> resolver.delete(uri, null, null));
	}

	public void testTheQueryColumns() throws Exception {
		Uri uri = grant("columns.txt", "columns".getBytes(), READ);
		try (Cursor cursor = resolver.query(uri, null, null, null, null)) {
			assertEquals("[_display_name, _size, mime_type]", java.util.Arrays.toString(cursor.getColumnNames()));
			assertEquals(1, cursor.getCount());
			cursor.moveToFirst();
			assertEquals("columns.txt", cursor.getString(0));
			assertEquals(7, cursor.getLong(1));
			assertEquals("text/plain", cursor.getString(2));
		}
		try (Cursor cursor = resolver.query(uri, new String[] {"mime_type", "nope", "_display_name"}, null, null, null)) {
			cursor.moveToFirst();
			assertEquals("text/plain", cursor.getString(0));
			assertTrue(cursor.isNull(1));
			assertEquals("columns.txt", cursor.getString(2));
		}
		try (Cursor cursor = resolver.query(uri, new String[] {"_display_name"}, (Bundle)null, null)) {
			cursor.moveToFirst();
			assertEquals("columns.txt", cursor.getString(0));
		}
	}

	public void testTheTypesOfTheFiles() throws Exception {
		assertEquals("image/png", resolver.getType(grant("a.png", PNG, READ)));
		assertEquals("text/plain", resolver.getType(grant("b.txt", "dine text\n".getBytes(), READ)));
		assertEquals("application/vnd.cinderella", resolver.getType(grant("d.cdy", BINARY, READ))); // only MimeTypeMap knows it
		assertEquals("application/octet-stream", resolver.getType(grant("c.zzz", BINARY, READ)));
		assertEquals("application/octet-stream", resolver.getType(grant("noname", BINARY, READ)));
	}

	public void testAFileUriQueriesNull() throws Exception {
		Uri uri = Uri.fromFile(write("plain.txt", "plain".getBytes()));
		assertNull(resolver.query(uri, null, null, null, null));
		assertNull(resolver.query(uri, null, (Bundle)null, null));
	}

	private List<UriPermission> persisted() {
		return resolver.getPersistedUriPermissions();
	}

	public void testAPersistableGrantPersistsUntilReleased() throws Exception {
		Uri uri = grant("persist.txt", "persist".getBytes(), READ | PERSISTABLE);
		int before = persisted().size();
		long start = System.currentTimeMillis();
		resolver.takePersistableUriPermission(uri, READ);
		UriPermission permission = null;
		for (UriPermission each : persisted()) {
			if (each.getUri().equals(uri))
				permission = each;
		}
		assertNotNull(permission);
		assertEquals(before + 1, persisted().size());
		assertTrue(permission.isReadPermission());
		assertFalse(permission.isWritePermission());
		assertTrue(permission.getPersistedTime() >= start);

		String noPersistable = "No persistable permission grants found for UID " + context.getApplicationInfo().uid + " and Uri " + uri.toSafeString() + " [user 0]";
		assertThrows(SecurityException.class, noPersistable, () -> resolver.takePersistableUriPermission(uri, WRITE));
		assertThrows(IllegalArgumentException.class, "Requested flags 0x40, but only 0x3 are allowed",
		             () -> resolver.takePersistableUriPermission(uri, PERSISTABLE));

		resolver.releasePersistableUriPermission(uri, READ);
		assertEquals(before, persisted().size());
		assertEquals("persist", read(resolver.openInputStream(uri)));
		assertThrows(SecurityException.class, noPersistable, () -> resolver.takePersistableUriPermission(uri, READ));
	}

	public void testOnlyThePickedAuthorityNamesAGrant() throws Exception {
		Uri uri = grant("mine.txt", "mine".getBytes(), READ | PERSISTABLE);
		for (Uri other : new Uri[] {uri.buildUpon().authority("dev.dine.appcode.sharing.notes").build(), uri.buildUpon().scheme("file").build()})
			assertThrows(SecurityException.class, "No persistable permission grants found for UID " + context.getApplicationInfo().uid + " and Uri " + other.toSafeString() + " [user 0]",
			             () -> resolver.takePersistableUriPermission(other, READ));
		resolver.takePersistableUriPermission(uri, READ);
		resolver.releasePersistableUriPermission(uri, READ);
	}

	public void testAGrantWithoutPersistableDoesntPersist() throws Exception {
		Uri uri = grant("once.txt", "once".getBytes(), READ | WRITE);
		assertThrows(SecurityException.class, "No persistable permission grants found for UID " + context.getApplicationInfo().uid + " and Uri " + uri.toSafeString() + " [user 0]",
		             () -> resolver.takePersistableUriPermission(uri, READ));
		resolver.releasePersistableUriPermission(uri, READ);
		assertEquals("once", read(resolver.openInputStream(uri)));
	}

	public void testMimeTypeMap() {
		MimeTypeMap map = MimeTypeMap.getSingleton();
		assertEquals("image/png", map.getMimeTypeFromExtension("png"));
		assertEquals("text/plain", map.getMimeTypeFromExtension("txt"));
		assertNull(map.getMimeTypeFromExtension("zzz"));
		assertEquals("png", map.getExtensionFromMimeType("image/png"));
		assertTrue(map.hasExtension("txt"));
		assertTrue(map.hasMimeType("text/plain"));
		assertEquals("png", MimeTypeMap.getFileExtensionFromUrl("https://dine.example/a.b.png?q=1"));
		assertEquals("png", MimeTypeMap.getFileExtensionFromUrl("https://dine.example/a.png#f"));
		assertEquals("", MimeTypeMap.getFileExtensionFromUrl("https://dine.example/a b.png"));
	}
}

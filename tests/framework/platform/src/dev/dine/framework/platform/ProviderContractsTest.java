// SPDX-License-Identifier: MIT
package dev.dine.framework.platform;

import android.atl.ATLTestHooks;
import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Environment;
import android.provider.CalendarContract;
import android.provider.Contacts;
import android.provider.ContactsContract;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.Telephony;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class ProviderContractsTest extends android.test.InstrumentationTestCase {
	public void testUris() {
		assertEquals("content://contacts/people", Contacts.People.CONTENT_URI.toString());
		assertEquals("content://com.android.contacts/contacts", ContactsContract.Contacts.CONTENT_URI.toString());
		assertEquals("content://com.android.contacts/data/phones", ContactsContract.CommonDataKinds.Phone.CONTENT_URI.toString());
		assertEquals("content://com.android.calendar/events", CalendarContract.Events.CONTENT_URI.toString());
		assertEquals("content://media/external/images/media", MediaStore.Images.Media.EXTERNAL_CONTENT_URI.toString());
		assertEquals("content://media/external/file/3", MediaStore.Files.getContentUri("external", 3).toString());
		assertEquals("content://sms/inbox", Telephony.Sms.Inbox.CONTENT_URI.toString());
	}

	public void testDocumentUris() {
		Context context = getInstrumentation().getTargetContext();
		Uri document = DocumentsContract.buildDocumentUri("a.provider", "dir:one/two");
		assertEquals("content://a.provider/document/dir%3Aone%2Ftwo", document.toString());
		assertEquals("dir:one/two", DocumentsContract.getDocumentId(document));
		Uri tree = DocumentsContract.buildTreeDocumentUri("a.provider", "root");
		assertTrue(DocumentsContract.isTreeUri(tree));
		assertEquals("root", DocumentsContract.getTreeDocumentId(tree));
		assertEquals("child", DocumentsContract.getDocumentId(DocumentsContract.buildDocumentUriUsingTree(tree, "child")));

		Uri picked = Uri.parse("content://atl.picked/1/photo.jpg");
		assertFalse(DocumentsContract.isDocumentUri(context, picked));
		assertFalse(DocumentsContract.isDocumentUri(context, null));
		try {
			DocumentsContract.getDocumentId(picked);
		} catch (IllegalArgumentException e) {
			return;
		}
		fail("a document id");
	}

	private static Bitmap thumbnail(ContentResolver resolver, File file) throws Exception {
		Class<?> type = Class.forName("android.provider.MediaStore$InternalThumbnails");
		Method method = type.getDeclaredMethod("getThumbnail", ContentResolver.class, Uri.class, int.class,
		                                       BitmapFactory.Options.class, boolean.class);
		method.setAccessible(true);
		return (Bitmap)method.invoke(null, resolver, Uri.fromFile(file), MediaStore.Images.Thumbnails.MINI_KIND, null, false);
	}

	// a file: URI stands in for the media one, whose file only a picker gives
	public void testThumbnailIsScaled() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		File file = new File(context.getCacheDir(), "drawing.png");
		try (FileOutputStream out = new FileOutputStream(file)) {
			assertTrue(Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out));
		}
		Bitmap thumbnail = thumbnail(context.getContentResolver(), file);
		assertEquals(600, thumbnail.getWidth());
		assertEquals(450, thumbnail.getHeight());
	}

	public void testThumbnailIsUpright() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		File file = new File(context.getCacheDir(), "photo.jpg"); // 1200x900, its EXIF orientation is 6
		try (InputStream in = getInstrumentation().getContext().getResources().openRawResource(R.raw.turned);
		     FileOutputStream out = new FileOutputStream(file)) {
			byte[] buffer = new byte[8192];
			for (int n; (n = in.read(buffer)) > 0;)
				out.write(buffer, 0, n);
		}
		Bitmap thumbnail = thumbnail(context.getContentResolver(), file);
		assertEquals(450, thumbnail.getWidth());
		assertEquals(600, thumbnail.getHeight());
	}

	// a query of this authority opens the file picker, which the test shell logs
	public void testThumbnailsAskNobody() throws Exception {
		ContentResolver resolver = getInstrumentation().getTargetContext().getContentResolver();
		ATLTestHooks.takeShell();
		try {
			ATLTestHooks.shellLog();
			ExecutorService asker = Executors.newSingleThreadExecutor();
			try {
				Future<?> silent = asker.submit(() -> {
					askNobody();
					return null;
				});
				assertEquals("", picks(silent));
				silent.get();
				Future<Cursor> asking = asker.submit(() -> resolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, null, null, null, null));
				String log = picks(asking);
				assertTrue(log, log.startsWith("pick open "));
				asking.get();
			} finally {
				asker.shutdown();
			}
		} finally {
			ATLTestHooks.releaseShell();
		}
	}

	// cancels each pick the task waits for
	private static String picks(Future<?> task) throws InterruptedException {
		StringBuilder log = new StringBuilder();
		long end = System.currentTimeMillis() + 10000;
		while (!task.isDone()) {
			assertTrue("still asking: " + log, System.currentTimeMillis() < end);
			ATLTestHooks.shellAnswerPick(new String[0]);
			log.append(ATLTestHooks.shellLog());
			Thread.sleep(10);
		}
		return log.append(ATLTestHooks.shellLog()).toString();
	}

	private void askNobody() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		ContentResolver resolver = context.getContentResolver();
		Uri media = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;

		assertNull(MediaStore.Images.Thumbnails.queryMiniThumbnail(resolver, 1, MediaStore.Images.Thumbnails.MINI_KIND, null));
		assertNull(MediaStore.Images.Thumbnails.getThumbnail(resolver, 1, MediaStore.Images.Thumbnails.MINI_KIND, null));
		assertNull(MediaStore.Video.Thumbnails.getThumbnail(resolver, 1, MediaStore.Video.Thumbnails.MINI_KIND, null));
		assertNull(MediaStore.Images.Thumbnails.query(resolver, media, null));
		assertNull(MediaStore.Images.Thumbnails.queryMiniThumbnails(resolver, media, MediaStore.Images.Thumbnails.MINI_KIND, null));
		assertNull(MediaStore.Images.Media.insertImage(resolver, Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888), "a", "b"));
		File file = new File(context.getCacheDir(), "inserted");
		file.createNewFile();
		assertNull(MediaStore.Images.Media.insertImage(resolver, file.getPath(), "a", "b"));
		file.delete();
		try {
			MediaStore.Images.Media.insertImage(resolver, file.getPath(), "a", "b");
			fail("inserted a missing file");
		} catch (FileNotFoundException e) {
		}
		assertNull(MediaStore.getDocumentUri(context, media));
		assertNull(MediaStore.getMediaUri(context, DocumentsContract.buildDocumentUri("a.provider", "1")));
		assertEquals(Collections.singleton(MediaStore.VOLUME_EXTERNAL_PRIMARY), MediaStore.getExternalVolumeNames(context));
		String version = MediaStore.getVersion(context);
		assertNotNull(version);
		assertEquals(version, MediaStore.getVersion(context, MediaStore.VOLUME_INTERNAL));
		try {
			MediaStore.getVersion(context, "no volume");
			fail("a version");
		} catch (IllegalArgumentException e) {
		}
		File storage = Environment.getExternalStorageDirectory();
		assertEquals(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, MediaStore.Audio.Media.getContentUriForPath(storage + "/a.ogg"));
		assertEquals(MediaStore.Audio.Media.INTERNAL_CONTENT_URI, MediaStore.Audio.Media.getContentUriForPath(storage + "-b/a.ogg"));
	}

	private static void asked(String expected, Cursor cursor) {
		assertTrue(cursor.moveToFirst());
		assertEquals(expected, cursor.getString(0));
		cursor.close();
	}

	// here the app itself asks
	public void testQueriesAreForwarded() {
		ContentResolver resolver = getInstrumentation().getTargetContext().getContentResolver();
		Uri echo = Uri.parse("content://dev.dine.framework.platform.echo/x");
		String[] columns = {"c"};
		String[] args = {"1"};
		asked("x [c] null null bucket_display_name", MediaStore.Images.Media.query(resolver, echo, columns));
		asked("x [c] a = 1 null bucket_display_name", MediaStore.Images.Media.query(resolver, echo, columns, "a = 1", null));
		asked("x [c] a = ? [1] o", MediaStore.Images.Media.query(resolver, echo, columns, "a = ?", args, "o"));
		asked("x [c] null null _display_name", MediaStore.Video.query(resolver, echo, columns));
	}
}

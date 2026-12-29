// SPDX-License-Identifier: MIT
package dev.dine.appcode.sharing;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import android.atl.ATLTestHooks;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

// The host's atl.picker on a test shell: the document actions resolve to it as DocumentsUI's
// filters take them, before the app's own; its answer reaches the caller once, posted.
public class PickTest extends android.test.InstrumentationTestCase {
	private static final String PICKER = "atl/atl.picker";
	private static final int WAIT_MS = 5000;

	private Context context;
	private boolean took;
	private Caller caller;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		ATLTestHooks.takeShell();
		took = true;
	}

	@Override
	protected void tearDown() throws Exception {
		try {
			if (caller != null)
				caller.finish();
		} finally {
			if (took)
				ATLTestHooks.releaseShell();
		}
		super.tearDown();
	}

	private static void waitFor(String what, BooleanSupplier ok) throws InterruptedException {
		long end = System.currentTimeMillis() + WAIT_MS;
		while (!ok.getAsBoolean()) {
			if (System.currentTimeMillis() > end)
				fail("no " + what + " in " + WAIT_MS + " ms");
			Thread.sleep(10);
		}
	}

	private String resolved(Intent intent) {
		ComponentName name = intent.resolveActivity(context.getPackageManager());
		return name != null ? name.flattenToString() : null;
	}

	private static Intent openable(String action, String type) {
		return new Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType(type);
	}

	public void testTheDocumentActionsResolveAsDocumentsUi() {
		assertEquals(PICKER, resolved(openable(Intent.ACTION_OPEN_DOCUMENT, "*/*")));
		assertEquals(PICKER, resolved(openable(Intent.ACTION_CREATE_DOCUMENT, "text/plain")));
		assertEquals(PICKER, resolved(openable(Intent.ACTION_GET_CONTENT, "image/*")));
		assertEquals(PICKER, resolved(new Intent(Intent.ACTION_GET_CONTENT).setType("audio/mpeg")));
		assertEquals(PICKER, resolved(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)));
		Intent untyped = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
		assertNull("a document action with no type", resolved(untyped));
		try {
			context.startActivity(untyped.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
			fail("started " + untyped);
		} catch (ActivityNotFoundException e) {
			assertTrue(e.getMessage(), e.getMessage().startsWith("No Activity found to handle "));
		}
	}

	// the host's picker plays DocumentsUI, which an app's own picker never shadows
	public void testThePickerComesBeforeTheAppsOwn() throws Exception {
		List<String> names = new ArrayList<>();
		for (ResolveInfo info : context.getPackageManager().queryIntentActivities(openable(Intent.ACTION_OPEN_DOCUMENT, "*/*"), PackageManager.MATCH_DEFAULT_ONLY))
			names.add(info.activityInfo.packageName + "/" + info.activityInfo.name);
		assertEquals("[" + PICKER + ", dev.dine.appcode.sharing/dev.dine.appcode.sharing.Target]", names.toString());

		Target.started = null;
		caller = (Caller)getInstrumentation().startActivitySync(new Intent(context, Caller.class));
		getInstrumentation().runOnMainSync(() -> {
			caller.startActivityForResult(openable(Intent.ACTION_OPEN_DOCUMENT, "*/*"), 3);
			assertTrue("no result inside the start", caller.results.isEmpty());
		});
		assertEquals("pick open */* null one\n", ATLTestHooks.shellLog());
		assertTrue(ATLTestHooks.shellAnswerPick(new String[0]));
		waitFor("result", () -> caller.results.size() == 1);
		assertEquals("3 0 null", caller.results.get(0));
		assertFalse("one pick, one answer", ATLTestHooks.shellAnswerPick(new String[0]));
		Thread.sleep(300);
		assertEquals("one result", 1, caller.results.size());
		assertNull("the app's own picker never started", Target.started);
	}

	private static Future<Boolean> queriesNothing(Context context) {
		FutureTask<Boolean> query = new FutureTask<>(() -> context.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, null, null, null, null) == null);
		new Thread(query, "media query").start();
		return query;
	}

	// on Android a query answers from the media library and asks nobody: goes with :=general-todo::ATL-103=:
	public void testACancelAnswersTheMediaQueriesAroundIt() throws Exception {
		Future<Boolean> first = queriesNothing(context);
		StringBuilder log = new StringBuilder();
		waitFor("pick", () -> log.append(ATLTestHooks.shellLog()).toString().startsWith("pick "));
		Future<Boolean> waiting = queriesNothing(context);
		Thread.sleep(300);
		assertTrue(ATLTestHooks.shellAnswerPick(new String[0]));
		assertTrue(first.get(WAIT_MS, TimeUnit.MILLISECONDS));
		assertTrue(waiting.get(WAIT_MS, TimeUnit.MILLISECONDS));
		assertTrue(queriesNothing(context).get(WAIT_MS, TimeUnit.MILLISECONDS));
		assertEquals("no second pick", "", ATLTestHooks.shellLog());
	}

	// an extra that isn't a String[] counts as absent; null types are left out
	public void testBadMimeTypesAreLeftOut() throws Exception {
		caller = (Caller)getInstrumentation().startActivitySync(new Intent(context, Caller.class));
		getInstrumentation().runOnMainSync(() -> {
			caller.startActivityForResult(openable(Intent.ACTION_OPEN_DOCUMENT, "text/plain").putExtra(Intent.EXTRA_MIME_TYPES, "image/png"), 4);
			caller.startActivityForResult(openable(Intent.ACTION_OPEN_DOCUMENT, "*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[] {null, "image/png"}), 5);
		});
		assertEquals("pick open text/plain null one\npick open image/png null one\n", ATLTestHooks.shellLog());
	}

	private static final int OPENED = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
	                                  | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;

	private String file(String name) throws Exception {
		Path path = context.getFilesDir().toPath().resolve(name);
		Files.write(path, name.getBytes());
		return path.toString();
	}

	private String read(Uri uri) throws Exception {
		assertEquals("atl.picked", uri.getAuthority());
		try (InputStream in = context.getContentResolver().openInputStream(uri)) {
			byte[] bytes = new byte[64];
			int n = in.read(bytes);
			return uri.getLastPathSegment() + " " + new String(bytes, 0, Math.max(n, 0));
		}
	}

	// what the host is asked, and the result of its answer with these paths; null data comes back as null
	private Intent picked(Intent intent, String asked, String... paths) throws Exception {
		caller = (Caller)getInstrumentation().startActivitySync(new Intent(context, Caller.class));
		getInstrumentation().runOnMainSync(() -> caller.startActivityForResult(intent, 6));
		assertEquals("pick " + asked + "\n", ATLTestHooks.shellLog());
		assertTrue(ATLTestHooks.shellAnswerPick(paths));
		waitFor("result", () -> caller.results.size() == 1);
		assertTrue(caller.results.get(0), caller.results.get(0).startsWith("6 -1 "));
		return caller.data.get(0);
	}

	public void testOneFile() throws Exception {
		Intent data = picked(openable(Intent.ACTION_OPEN_DOCUMENT, "text/plain"), "open text/plain null one", file("a.txt"));
		assertEquals("a.txt a.txt", read(data.getData()));
		assertEquals(OPENED, data.getFlags());
		assertNull(data.getClipData());
	}

	public void testSeveralFiles() throws Exception {
		Intent data = picked(openable(Intent.ACTION_OPEN_DOCUMENT, "*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"text/plain", "image/png"})
		                         .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true),
		                     "open text/plain,image/png null multiple", file("a.txt"), file("b.txt"));
		assertNull(data.getData());
		assertEquals(OPENED, data.getFlags());
		ClipData clip = data.getClipData();
		assertEquals(2, clip.getDescription().getMimeTypeCount());
		assertEquals("text/plain", clip.getDescription().getMimeType(0));
		assertEquals("image/png", clip.getDescription().getMimeType(1));
		assertEquals(2, clip.getItemCount());
		assertEquals("a.txt a.txt", read(clip.getItemAt(0).getUri()));
		assertEquals("b.txt b.txt", read(clip.getItemAt(1).getUri()));
	}

	public void testGetContentGivesReadOnly() throws Exception {
		Intent data = picked(openable(Intent.ACTION_GET_CONTENT, "*/*"), "open */* null one", file("a.txt"));
		assertEquals("a.txt a.txt", read(data.getData()));
		assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, data.getFlags());
		try {
			context.getContentResolver().openOutputStream(data.getData()).close();
			fail("wrote to a read-only pick");
		} catch (SecurityException expected) {
		}
	}

	public void testACreatedDocumentIsWritten() throws Exception {
		Path made = context.getFilesDir().toPath().resolve("made.txt");
		Files.deleteIfExists(made);
		Intent data = picked(openable(Intent.ACTION_CREATE_DOCUMENT, "text/plain").putExtra(Intent.EXTRA_TITLE, "made.txt"),
		                     "create text/plain made.txt one", made.toString());
		assertEquals(OPENED, data.getFlags());
		try (OutputStream out = context.getContentResolver().openOutputStream(data.getData())) {
			out.write("dine".getBytes());
		}
		assertEquals("made.txt dine", read(data.getData()));
		assertEquals("dine", new String(Files.readAllBytes(made)));
	}

	// until ATL-103
	public void testAFolderPickWaitsForThePerson() throws Exception {
		caller = (Caller)getInstrumentation().startActivitySync(new Intent(context, Caller.class));
		getInstrumentation().runOnMainSync(() -> caller.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 7));
		Thread.sleep(500);
		assertEquals("an answer nobody gave", "[]", caller.results.toString());
	}

	public void testAPickNobodyAskedForIsReleased() throws Exception {
		context.startActivity(openable(Intent.ACTION_OPEN_DOCUMENT, "*/*").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
		StringBuilder log = new StringBuilder();
		waitFor("pick", () -> log.append(ATLTestHooks.shellLog()).toString().equals("pick open */* null one\n"));
		assertTrue(ATLTestHooks.shellAnswerPick(new String[] {file("a.txt")}));
		log.setLength(0);
		waitFor("release", () -> log.append(ATLTestHooks.shellLog()).toString().startsWith("release "));
	}

	public void testARecreatedActivityGetsTheResult() throws Exception {
		Caller first = (Caller)getInstrumentation().startActivitySync(new Intent(context, Caller.class));
		caller = first;
		getInstrumentation().runOnMainSync(() -> {
			first.startActivityForResult(openable(Intent.ACTION_OPEN_DOCUMENT, "*/*"), 5);
			first.recreate();
		});
		waitFor("new instance", () -> Caller.latest != first);
		caller = Caller.latest;
		assertTrue(ATLTestHooks.shellAnswerPick(new String[] {file("b.txt")}));
		waitFor("result", () -> caller.results.size() == 1);
		assertEquals("b.txt b.txt", read(caller.data.get(0).getData()));
		assertTrue("the old instance", first.results.isEmpty());
	}

}

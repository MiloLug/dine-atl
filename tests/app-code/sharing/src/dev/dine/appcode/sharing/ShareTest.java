// SPDX-License-Identifier: MIT
package dev.dine.appcode.sharing;

import android.atl.ATLTestHooks;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.text.SpannableString;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

// The host's atl.share on a test shell: SEND and SEND_MULTIPLE go to it before the app's own
// targets, and the shell gets the text, the subject and each file's path, type and name.
public class ShareTest extends android.test.InstrumentationTestCase {
	private static final String PKG = "dev.dine.appcode.sharing";
	private static final String SHARE = "atl/atl.share";
	private static final String OWN_TYPE = "application/x-dine-app-code";
	private static final int WAIT_MS = 5000;
	// longer than a posted call through the main loop takes
	private static final int SETTLE_MS = 300;

	private Context context;
	private boolean took;
	private Caller caller;
	private final StringBuilder calls = new StringBuilder();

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

	// waits for the host's calls to be wanted (the share is posted to the main thread); "" waits a settle
	private void assertCalls(String wanted) throws InterruptedException {
		if (wanted.isEmpty())
			Thread.sleep(SETTLE_MS);
		else
			waitFor("host calls " + wanted, () -> calls.append(ATLTestHooks.shellLog()).toString().equals(wanted));
		calls.append(ATLTestHooks.shellLog());
		assertEquals(wanted, calls.toString());
		calls.setLength(0);
	}

	private PackageManager pm() {
		return context.getPackageManager();
	}

	private static Intent send(String type, CharSequence text) {
		Intent send = new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, text);
		return type != null ? send.setType(type) : send;
	}

	// the entries startActivity can start, in its order: this app's and the host's
	private List<String> all(Intent intent) {
		List<String> names = new ArrayList<>();
		for (ResolveInfo info : pm().queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)) {
			if (info.activityInfo.packageName.equals(PKG) || info.activityInfo.packageName.equals("atl"))
				names.add(info.activityInfo.packageName + "/" + info.activityInfo.name);
		}
		return names;
	}

	private static Intent inNewTask(Intent intent) {
		return new Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
	}

	private void start(Intent intent) {
		context.startActivity(inNewTask(intent));
	}

	private File file(String name) throws Exception {
		File file = new File(context.getFilesDir(), name);
		try (OutputStream out = new FileOutputStream(file)) {
			out.write(name.getBytes());
		}
		return file;
	}

	public void testWithoutASheetASendThrows() throws Exception {
		Intent text = send("text/plain", "a");
		assertEquals(Arrays.asList(), all(text));
		assertNull(text.resolveActivity(pm()));
		try {
			start(text);
			fail("started " + text);
		} catch (ActivityNotFoundException e) {
			assertEquals("No Activity found to handle " + inNewTask(text), e.getMessage());
		}
		assertCalls("");
	}

	public void testTheTextAndSubject() throws Exception {
		ATLTestHooks.shellShares(true);
		Intent text = send("text/plain", "one\ntwo \\ three").putExtra(Intent.EXTRA_SUBJECT, "a subject");
		assertEquals(new ComponentName("atl", "atl.share"), text.resolveActivity(pm()));
		start(text);
		assertCalls("share subject a subject\nshare text one\\ntwo \\\\ three\n");
		start(send("text/plain", new SpannableString("spanned")).putExtra(Intent.EXTRA_SUBJECT, new SpannableString("styled")));
		assertCalls("share subject styled\nshare text spanned\n");
		// SEND_MULTIPLE's text per item
		start(new Intent(Intent.ACTION_SEND_MULTIPLE).setType("text/plain")
		          .putStringArrayListExtra(Intent.EXTRA_TEXT, new ArrayList<>(Arrays.asList("first", "second"))));
		assertCalls("share subject null\nshare text first\\nsecond\n");
	}

	// the host's sheet plays Android's chooser: an app that is its own target still reaches it
	public void testTheSheetComesBeforeTheAppsOwnTarget() throws Exception {
		Intent own = send(OWN_TYPE, "own");
		assertEquals(Arrays.asList(PKG + "/" + PKG + ".Target"), all(own));
		ATLTestHooks.shellShares(true);
		assertEquals(Arrays.asList(SHARE, PKG + "/" + PKG + ".Target"), all(own));
		Target.started = null;
		start(own);
		assertCalls("share subject null\nshare text own\n");
		assertNull(Target.started);
		ATLTestHooks.shellShares(false);
		start(own);
		waitFor("own target", () -> Target.started != null);
		assertEquals(OWN_TYPE, Target.started.getType());
	}

	public void testFilesTheirPathsTypesAndNames() throws Exception {
		ATLTestHooks.shellShares(true);
		File note = file("note.txt"), bin = file("dine-share.bin"), png = file("dine-share.png");
		// the last three don't open: a provider's missing file, a missing path, a file URI with no path
		ArrayList<Uri> streams = new ArrayList<>(Arrays.asList(Notes.uri("note.txt"), Uri.parse("file://" + bin.getPath()), Notes.uri("missing.txt"),
		                                                       Uri.parse("file:///nonexistent/dine-share.bin"), Uri.parse("file:dine-share.bin")));
		Intent multiple = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("text/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, streams);
		assertEquals(Arrays.asList(SHARE), all(multiple));
		start(multiple);
		assertCalls("share subject null\nshare file " + note.getCanonicalPath() + " text/plain note.txt\n"
		            + "share file " + bin.getPath() + " null dine-share.bin\nshare text null\n");
		Intent image = new Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, Uri.parse("file://" + png.getPath()))
		                   .putExtra(Intent.EXTRA_TEXT, "with text");
		start(image);
		assertCalls("share subject null\nshare file " + png.getPath() + " image/png dine-share.png\nshare text with text\n");
	}

	public void testAProvidersExceptionLeavesItsFileOut() throws Exception {
		ATLTestHooks.shellShares(true);
		File note = file("note.txt");
		file(Notes.UNREADABLE);
		start(new Intent(Intent.ACTION_SEND_MULTIPLE).setType("text/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM,
		          new ArrayList<>(Arrays.asList(Notes.uri(Notes.UNREADABLE), Notes.uri("note.txt")))));
		assertCalls("share subject null\nshare file " + note.getCanonicalPath() + " text/plain note.txt\nshare text null\n");
	}

	public void testNothingToShareCallsNoSheet() throws Exception {
		ATLTestHooks.shellShares(true);
		start(new Intent(Intent.ACTION_SEND).setType("text/plain"));
		start(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, Notes.uri("missing.txt")));
		assertCalls("");
	}

	// ATL unwraps a chooser; Android's starts for a SEND of any type
	public void testAnUntypedSendAndChoosers() throws Exception {
		ATLTestHooks.shellShares(true);
		Intent untyped = send(null, "untyped");
		assertEquals(Arrays.asList(SHARE), all(untyped));
		start(untyped);
		assertCalls("share subject null\nshare text untyped\n");
		start(Intent.createChooser(send("text/plain", "chosen"), "title"));
		assertCalls("share subject null\nshare text chosen\n");
		start(new Intent(Intent.ACTION_CHOOSER).putExtra(Intent.EXTRA_INTENT, send(null, "built")));
		assertCalls("share subject null\nshare text built\n");
	}

	// an app that built its own chooser from queryIntentActivities names the host's entry
	public void testTheSheetByComponent() throws Exception {
		ATLTestHooks.shellShares(true);
		start(send("text/plain", "named").setClassName("atl", "atl.share"));
		assertCalls("share subject null\nshare text named\n");
	}

	// the host's sheet runs in another task: the wait for a result ends at once, posted
	public void testAShareForAResultIsCanceled() throws Exception {
		ATLTestHooks.shellShares(true);
		caller = (Caller)getInstrumentation().startActivitySync(new Intent(context, Caller.class));
		getInstrumentation().runOnMainSync(() -> caller.startActivityForResult(send("text/plain", "result"), 8));
		waitFor("result", () -> caller.results.size() == 1);
		assertEquals("8 0 null", caller.results.get(0));
		assertCalls("share subject null\nshare text result\n");
	}

	private String sharedFiles() throws Exception {
		waitFor("share", () -> calls.append(ATLTestHooks.shellLog()).toString().contains("share text "));
		String copies = context.getCacheDir().getCanonicalPath() + "/atl-shell/";
		String shared = calls.toString().replaceAll(java.util.regex.Pattern.quote(copies) + "\\d+/", "<copies>/")
		                    .replace(context.getFilesDir().getCanonicalPath(), "<files>");
		calls.setLength(0);
		return shared;
	}

	// two of one name get two; a missing one is left out
	public void testPipedFilesAreCopiedUnderTheirNames() throws Exception {
		ATLTestHooks.shellShares(true);
		file("raw");
		ArrayList<Uri> streams = new ArrayList<>(Arrays.asList(Notes.uri(Notes.PIPE), Notes.uri("raw"), Notes.uri("missing.txt"),
		                                                       Notes.uri("two/" + Notes.PIPE)));
		start(new Intent(Intent.ACTION_SEND_MULTIPLE).setType("text/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, streams));
		assertEquals("share subject null\nshare file <copies>/pipe.txt text/plain pipe.txt\nshare file <files>/raw null raw\n"
		             + "share file <copies>/pipe (1).txt text/plain pipe (1).txt\nshare text null\n", sharedFiles());
	}

	public void testASendsTypeIsForFilesWithoutOne() throws Exception {
		ATLTestHooks.shellShares(true);
		file("raw");
		for (String name : new String[] {"raw", Notes.PIPE})
			start(new Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, Notes.uri(name)));
		StringBuilder shared = new StringBuilder(sharedFiles());
		if (!shared.toString().contains(Notes.PIPE))
			shared.append(sharedFiles());
		assertEquals("share subject null\nshare file <files>/raw application/octet-stream raw\nshare text null\n"
		             + "share subject null\nshare file <copies>/pipe.txt text/plain pipe.txt\nshare text null\n", shared.toString());
	}
}

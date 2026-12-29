// SPDX-License-Identifier: MIT
package dev.dine.appcode.sharing;

import android.app.PendingIntent;
import android.atl.ATLTestHooks;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// The host's activities (ATLShell) on the test shell: the app's own activities first, then the
// host's; what neither takes throws with AOSP's checkStartActivityResult messages.
public class ResolutionTest extends android.test.InstrumentationTestCase {
	private static final String PKG = "dev.dine.appcode.sharing";
	private static final String BROWSER = "atl/atl.browser";
	private static final String VIEWER = "atl/atl.viewer";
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

	// the host's calls since the last read, once the wanted ones came (the open is posted to the main thread)
	private String calls(String wanted) throws InterruptedException {
		waitFor("host call " + wanted, () -> calls.append(ATLTestHooks.shellLog()).toString().equals(wanted));
		String got = calls.toString();
		calls.setLength(0);
		return got;
	}

	private static void opens(boolean files, String... schemes) {
		ATLTestHooks.shellOpens(schemes, files);
	}

	private PackageManager pm() {
		return context.getPackageManager();
	}

	private static Intent view(String uri) {
		return new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
	}

	private static String name(ResolveInfo info) {
		return info.activityInfo.packageName + "/" + info.activityInfo.name;
	}

	// the entries startActivity can start: this app's and the host's (other apps' wait for :=multi-app::MA7=:)
	private List<String> all(Intent intent) {
		List<String> names = new ArrayList<>();
		for (ResolveInfo info : pm().queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY))
			if (info.activityInfo.packageName.equals(PKG) || info.activityInfo.packageName.equals("atl"))
				names.add(name(info));
		return names;
	}

	// what startActivity starts
	private String resolved(Intent intent) {
		List<String> names = all(intent);
		return names.isEmpty() ? null : names.get(0);
	}

	private static Intent inNewTask(Intent intent) {
		return new Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
	}

	private void start(Intent intent) {
		context.startActivity(inNewTask(intent));
	}

	private ActivityNotFoundException startFails(Intent intent) {
		try {
			start(intent);
		} catch (ActivityNotFoundException e) {
			return e;
		}
		fail("started " + intent);
		return null;
	}

	public void testALinkTheHostOpensGoesToTheBrowser() throws Exception {
		opens(false, "https");
		Intent link = view("https://example.com/a");
		assertEquals(BROWSER, resolved(link));
		assertEquals(new ComponentName("atl", "atl.browser"), link.resolveActivity(pm()));
		start(link);
		assertEquals("links open https://example.com/a\n", calls("links open https://example.com/a\n"));
	}

	public void testALinkTheHostDoesntOpenThrows() throws Exception {
		Intent https = view("https://example.com/a");
		assertNull(resolved(https));
		assertEquals("No Activity found to handle " + inNewTask(https), startFails(https).getMessage());
		opens(false, "https");
		Intent market = view("market://details?id=dev.dine");
		assertNull(resolved(market));
		assertEquals("No Activity found to handle " + inNewTask(market), startFails(market).getMessage());
		Thread.sleep(SETTLE_MS);
		assertEquals("", ATLTestHooks.shellLog());
	}

	// even below the host's priority, as the host follows every package's activities
	public void testTheAppsOwnLinkComesFirst() throws Exception {
		opens(false, "https", "dineappcode");
		Intent own = view("https://own.dine.example/x");
		assertEquals(Arrays.asList(PKG + "/" + PKG + ".Links", BROWSER), all(own));
		Links.started = null;
		start(own);
		waitFor("own link", () -> Links.started != null);
		assertEquals(new ComponentName(PKG, PKG + ".Links"), Links.started.getComponent());
		assertEquals(Uri.parse("https://own.dine.example/x"), Links.started.getData());
		Links.started = null;
		start(view("dineappcode:y"));
		waitFor("own scheme", () -> Links.started != null);
		Thread.sleep(SETTLE_MS);
		assertEquals("", ATLTestHooks.shellLog());
	}

	public void testTheOtherActionsOnTheHostsSchemes() throws Exception {
		opens(false, "mailto", "tel");
		Intent mail = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:a@dine.example"));
		assertEquals(BROWSER, resolved(mail));
		assertEquals(BROWSER, resolved(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:123"))));
		assertEquals(BROWSER, resolved(view("tel:123")));
		assertNull(resolved(new Intent(Intent.ACTION_CALL, Uri.parse("tel:123"))));
		assertNull(resolved(new Intent(Intent.ACTION_EDIT, Uri.parse("mailto:a@dine.example"))));
		start(mail);
		assertEquals("links open mailto:a@dine.example\n", calls("links open mailto:a@dine.example\n"));
	}

	public void testASendToLinkCarriesTheExtras() throws Exception {
		opens(false, "mailto", "sms");
		start(new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:a@dine.example"))
		          .putExtra(Intent.EXTRA_CC, new String[] {"b@dine.example"})
		          .putExtra(Intent.EXTRA_SUBJECT, "a & b")
		          .putExtra(Intent.EXTRA_TEXT, "text"));
		String mail = "links open mailto:a@dine.example?cc=b%40dine.example&subject=a%20%26%20b&body=text\n";
		assertEquals(mail, calls(mail));
		start(new Intent(Intent.ACTION_SENDTO, Uri.parse("sms:123")).putExtra("sms_body", "hi"));
		assertEquals("links open sms:123?body=hi\n", calls("links open sms:123?body=hi\n"));
	}

	// AOSP Browser2's typed filter
	public void testTypedLinks() {
		opens(false, "https");
		assertEquals(BROWSER, resolved(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("https://example.com/p"), "text/html")));
		assertEquals(BROWSER, resolved(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("https://example.com/p"), "application/xhtml+xml")));
		assertNull(resolved(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("https://example.com/p"), "application/pdf")));
	}

	public void testFilesGoToTheViewer() throws Exception {
		File note = new File(context.getFilesDir(), "note.txt");
		try (OutputStream out = new FileOutputStream(note)) {
			out.write("note".getBytes());
		}
		Intent content = view(Notes.uri("note.txt").toString());
		assertNull(resolved(content));
		opens(true);
		assertEquals(VIEWER, resolved(content));
		start(content);
		String wanted = "files open " + note.getCanonicalPath() + " text/plain\n";
		assertEquals(wanted, calls(wanted));
		File image = new File(context.getFilesDir(), "dine-shell.png");
		try (OutputStream out = new FileOutputStream(image)) {
			out.write("png".getBytes());
		}
		Intent png = new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("file://" + image.getPath()), "image/png");
		assertEquals(VIEWER, resolved(png));
		start(png);
		wanted = "files open " + image.getPath() + " image/png\n";
		assertEquals(wanted, calls(wanted));
		assertEquals(VIEWER, resolved(view("file:///tmp/dine-shell")));
		assertNull(resolved(new Intent(Intent.ACTION_EDIT, Notes.uri("note.txt"))));
	}

	public void testAnUndeclaredActivityThrows() {
		Intent nope = new Intent().setClassName(PKG, PKG + ".Nope");
		assertNull(pm().resolveActivity(nope, 0));
		assertEquals("Unable to find explicit activity class {" + PKG + "/" + PKG + ".Nope}; have you declared this activity in your AndroidManifest.xml?",
		             startFails(nope).getMessage());
	}

	// an implicit start resolves as AOSP's does, with MATCH_DEFAULT_ONLY
	public void testAFilterWithoutDefaultTakesNoImplicitStart() {
		Intent hidden = new Intent("dev.dine.appcode.sharing.HIDDEN");
		assertEquals(PKG + "/" + PKG + ".Hidden", name(pm().resolveActivity(hidden, 0)));
		assertNull(resolved(hidden));
		assertEquals("No Activity found to handle " + inNewTask(hidden), startFails(hidden).getMessage());
	}

	// an app that built its own chooser from queryIntentActivities names the host's entry
	public void testTheHostByComponentOrPackage() throws Exception {
		opens(false, "https");
		Intent packaged = view("https://own.dine.example/y").setPackage("atl");
		assertEquals(Arrays.asList(BROWSER), all(packaged));
		start(packaged);
		assertEquals("links open https://own.dine.example/y\n", calls("links open https://own.dine.example/y\n"));
		Intent explicit = view("https://example.com/z").setClassName("atl", "atl.browser");
		assertEquals(BROWSER, name(pm().resolveActivity(explicit, 0)));
		start(explicit);
		assertEquals("links open https://example.com/z\n", calls("links open https://example.com/z\n"));
		Intent unopened = view("market://z").setClassName("atl", "atl.browser");
		assertNull(pm().resolveActivity(unopened, 0));
		assertTrue(startFails(unopened).getMessage().startsWith("Unable to find explicit activity class {atl/atl.browser}"));
	}

	public void testAPendingIntentNothingStartsIsCanceled() throws Exception {
		opens(false, "https");
		try {
			PendingIntent.getActivity(context, 0, view("market://p"), 0).send();
			fail("sent");
		} catch (PendingIntent.CanceledException e) {
			// as AOSP's negative start result
		}
		PendingIntent.getActivity(context, 0, view("https://example.com/p"), 0).send();
		assertEquals("links open https://example.com/p\n", calls("links open https://example.com/p\n"));
	}

	private void startCaller() {
		caller = (Caller)getInstrumentation().startActivitySync(new Intent(context, Caller.class));
	}

	private void answered(String action, int requestCode) throws InterruptedException {
		startCaller();
		getInstrumentation().runOnMainSync(() -> caller.startActivityForResult(new Intent(action), requestCode));
		waitFor("result", () -> caller.results.size() == 1);
		assertEquals(requestCode + " -1 " + Answer.ANSWER, caller.results.get(0));
	}

	// an implicit start for a result reaches the app's own activity, and its result comes back
	public void testAnOwnActivityAnswers() throws Exception {
		answered("dev.dine.appcode.sharing.ANSWER", 3);
	}

	public void testAnAliasStartsItsTarget() throws Exception {
		answered("dev.dine.appcode.sharing.ALIAS", 4);
	}

	public void testANegativeCodeAsksForNoResult() throws Exception {
		opens(false, "https");
		startCaller();
		getInstrumentation().runOnMainSync(() -> {
			caller.startActivityForResult(view("https://example.com/n"), -1);
			caller.startActivityForResult(new Intent("dev.dine.appcode.sharing.ANSWER"), -1);
		});
		assertEquals("links open https://example.com/n\n", calls("links open https://example.com/n\n"));
		Thread.sleep(SETTLE_MS);
		assertEquals(0, caller.results.size());
	}

	// the host's apps run in another task: the wait for a result ends at once, posted
	public void testAResultFromTheHostIsCanceled() throws Exception {
		opens(false, "https");
		startCaller();
		int[] inCall = {-1};
		getInstrumentation().runOnMainSync(() -> {
			caller.startActivityForResult(view("https://example.com/r"), 5);
			inCall[0] = caller.results.size();
		});
		assertEquals(0, inCall[0]);
		waitFor("result", () -> caller.results.size() == 1);
		assertEquals("5 0 null", caller.results.get(0));
		assertEquals("links open https://example.com/r\n", calls("links open https://example.com/r\n"));
		ActivityNotFoundException[] thrown = {null};
		getInstrumentation().runOnMainSync(() -> {
			try {
				caller.startActivityForResult(view("market://r"), 6);
			} catch (ActivityNotFoundException e) {
				thrown[0] = e;
			}
		});
		assertNotNull(thrown[0]);
		Thread.sleep(SETTLE_MS);
		assertEquals(1, caller.results.size());
	}

	// the viewer needs a path
	public void testAPipedFileIsCopiedForTheViewer() throws Exception {
		opens(true);
		start(view(Notes.uri(Notes.PIPE).toString()));
		StringBuilder calls = new StringBuilder();
		for (int waited = 0; calls.length() == 0 && waited < 5000; waited += 10) {
			Thread.sleep(10);
			calls.append(ATLTestHooks.shellLog());
		}
		Matcher open = Pattern.compile("files open (" + Pattern.quote(context.getCacheDir().getCanonicalPath()) + "/atl-shell/\\d+/pipe\\.txt) text/plain\n")
		                   .matcher(calls);
		assertTrue(calls.toString(), open.matches());
		assertEquals(Notes.PIPED, new String(Files.readAllBytes(Paths.get(open.group(1)))));
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.appcode.sharing;

import android.atl.ATLTestHooks;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

// The app's ClipboardManager over the system slot's test host clipboard, as AOSP's
// ClipboardService answers one app: reads and change calls only while one of its activities has
// window focus, writes any time.
public class ClipboardManagerTest extends android.test.InstrumentationTestCase {
	private static final int WAIT_MS = 5000;
	// longer than a change call's delivery through the main loop takes
	private static final int SETTLE_MS = 300;

	private Context context;
	private ClipboardManager manager;
	private FocusActivity activity;
	private boolean took;
	private final AtomicInteger calls = new AtomicInteger();
	private final ClipboardManager.OnPrimaryClipChangedListener listener = calls::incrementAndGet;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		manager = (ClipboardManager)context.getSystemService(Context.CLIPBOARD_SERVICE);
		ATLTestHooks.takeClipboard();
		took = true;
	}

	@Override
	protected void tearDown() throws Exception {
		try {
			manager.removePrimaryClipChangedListener(listener);
			if (activity != null)
				activity.finish();
		} finally {
			if (took)
				ATLTestHooks.releaseClipboard();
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

	private void focused() throws InterruptedException {
		activity = (FocusActivity)getInstrumentation().startActivitySync(new Intent(context, FocusActivity.class));
		waitFor("window focus", () -> activity.focused);
	}

	private static String[] types(ClipDescription description) {
		String[] types = new String[description.getMimeTypeCount()];
		for (int i = 0; i < types.length; i++)
			types[i] = description.getMimeType(i);
		return types;
	}

	// all null: the host clipboard is empty
	private static void assertHostItem(String text, String html, String uri) {
		String[] item = ATLTestHooks.hostItem();
		List<String> want = text != null || html != null || uri != null ? Arrays.asList(text, html, uri) : null;
		assertEquals(want, item != null ? Arrays.asList(item) : null);
	}

	public void testTheManagerIsTheApps() throws Exception {
		assertNotNull(manager);
		assertTrue(manager instanceof android.text.ClipboardManager);
		assertSame(manager, context.getSystemService(ClipboardManager.class));
		assertSame(manager, context.getApplicationContext().getSystemService(Context.CLIPBOARD_SERVICE));
	}

	public void testReadsNeedFocusAndWritesDont() throws Exception {
		manager.setPrimaryClip(ClipData.newPlainText("unfocused", "written"));
		assertHostItem("written", null, null);
		assertNull(manager.getPrimaryClip());
		assertNull(manager.getPrimaryClipDescription());
		assertFalse(manager.hasPrimaryClip());
		assertFalse(manager.hasText());
		assertNull(manager.getText());
		focused();
		assertEquals("unfocused", manager.getPrimaryClip().getDescription().getLabel());
		assertTrue(manager.hasPrimaryClip());
		assertEquals("written", manager.getText().toString());
	}

	public void testAReadInTheFocusCallbackIsAllowed() throws Exception {
		manager.setPrimaryClip(ClipData.newPlainText("focus", "in focus"));
		focused();
		waitFor("read in onWindowFocusChanged", () -> activity.readInFocus);
		assertNotNull(activity.clipInFocus);
		assertEquals("focus", activity.clipInFocus.getDescription().getLabel());
	}

	public void testTheAppsClipComesBackWhole() throws Exception {
		focused();
		ClipData clip = new ClipData("whole", new String[] {ClipDescription.MIMETYPE_TEXT_INTENT, ClipDescription.MIMETYPE_TEXT_URILIST},
		                             new ClipData.Item("first", null, new Intent("dev.dine.SOME"), null));
		clip.addItem(new ClipData.Item(Uri.parse("content://dev.dine.appcode.sharing.none/2")));
		manager.setPrimaryClip(clip);
		clip.addItem(new ClipData.Item("after the write"));

		ClipData read = manager.getPrimaryClip();
		assertEquals("whole", read.getDescription().getLabel());
		assertEquals(Arrays.asList(ClipDescription.MIMETYPE_TEXT_INTENT, ClipDescription.MIMETYPE_TEXT_URILIST),
		             Arrays.asList(types(read.getDescription())));
		assertTrue(read.getDescription().getTimestamp() > 0);
		assertEquals(2, read.getItemCount());
		assertEquals("dev.dine.SOME", read.getItemAt(0).getIntent().getAction());
		assertEquals("content://dev.dine.appcode.sharing.none/2", read.getItemAt(1).getUri().toString());
		read.addItem(new ClipData.Item("into the copy"));
		assertEquals("each read is a copy", 2, manager.getPrimaryClip().getItemCount());
		assertEquals("whole", manager.getPrimaryClipDescription().getLabel());

		// the host gets nothing of it
		manager.setPrimaryClip(ClipData.newRawUri("content", Uri.parse("content://dev.dine.appcode.sharing.none/1")));
		assertHostItem(null, null, null);
		read = manager.getPrimaryClip();
		assertEquals("content", read.getDescription().getLabel());
		assertEquals("content://dev.dine.appcode.sharing.none/1", read.getItemAt(0).getUri().toString());
	}

	public void testTheHostGetsTheFirstItemsTextHtmlAndLink() throws Exception {
		manager.setPrimaryClip(new ClipData("all", new String[] {ClipDescription.MIMETYPE_TEXT_HTML},
		                                    new ClipData.Item("text", "<b>text</b>", null, Uri.parse("https://example.com/a"))));
		assertHostItem("text", "<b>text</b>", "https://example.com/a");
		manager.setPrimaryClip(ClipData.newRawUri("link", Uri.parse("https://example.com/b")));
		assertHostItem("https://example.com/b", null, "https://example.com/b");
		manager.setPrimaryClip(ClipData.newIntent("intent", new Intent("dev.dine.SOME")));
		assertHostItem("intent:#Intent;action=dev.dine.SOME;end", null, null);
		manager.setPrimaryClip(ClipData.newRawUri("content", Uri.parse("content://dev.dine.appcode.sharing.none/1")));
		assertHostItem(null, null, null);
	}

	public void testAnOutsideCopyReadsAsTheHostsItem() throws Exception {
		focused();
		ATLTestHooks.hostCopy("outside", "<i>outside</i>", "https://example.com/o");
		ClipDescription description = manager.getPrimaryClipDescription();
		assertNull(description.getLabel());
		assertEquals(Arrays.asList(ClipDescription.MIMETYPE_TEXT_HTML, ClipDescription.MIMETYPE_TEXT_URILIST),
		             Arrays.asList(types(description)));
		ClipData clip = manager.getPrimaryClip();
		assertNull(clip.getDescription().getLabel());
		assertEquals(1, clip.getItemCount());
		ClipData.Item item = clip.getItemAt(0);
		assertEquals("outside", item.getText().toString());
		assertEquals("<i>outside</i>", item.getHtmlText());
		assertEquals("https://example.com/o", item.getUri().toString());
		assertNull(item.getIntent());
		assertTrue(manager.hasText());

		ATLTestHooks.hostCopy(null, "<b>bold</b> html", null);
		assertEquals("bold html", manager.getPrimaryClip().getItemAt(0).getText().toString());
		ATLTestHooks.hostCopy(null, null, "https://example.com/link");
		clip = manager.getPrimaryClip();
		assertEquals(Arrays.asList(ClipDescription.MIMETYPE_TEXT_URILIST), Arrays.asList(types(clip.getDescription())));
		assertNull(clip.getItemAt(0).getText());
		assertFalse(manager.hasText());
		assertTrue(manager.hasPrimaryClip());
	}

	public void testAnOutsideCopyIsHeardOnceWhileFocused() throws Exception {
		focused();
		manager.addPrimaryClipChangedListener(listener);
		ATLTestHooks.hostCopy("outside", null, null);
		waitFor("change call", () -> calls.get() > 0);
		Thread.sleep(SETTLE_MS);
		assertEquals(1, calls.get());
	}

	public void testEachChangeIsHeardOnce() throws Exception {
		focused();
		manager.addPrimaryClipChangedListener(listener);
		manager.setPrimaryClip(ClipData.newPlainText("one", "1"));
		manager.setPrimaryClip(ClipData.newPlainText("two", "2"));
		waitFor("two change calls", () -> calls.get() >= 2);
		manager.clearPrimaryClip();
		waitFor("the clear's change call", () -> calls.get() >= 3);
		assertFalse(manager.hasPrimaryClip());
		assertNull(manager.getPrimaryClip());
		assertHostItem(null, null, null);
		manager.clearPrimaryClip();
		Thread.sleep(SETTLE_MS);
		assertEquals("a clear while there is none tells nobody", 3, calls.get());
	}

	public void testAnAppMovedToTheBackIsDeniedAndNotHeard() throws Exception {
		focused();
		manager.addPrimaryClipChangedListener(listener);
		boolean[] moved = new boolean[1];
		getInstrumentation().runOnMainSync(() -> moved[0] = activity.moveTaskToBack(true));
		if (!moved[0]) // gtk's host keeps a desktop window in front
			return;
		try {
			waitFor("window focus lost", () -> !activity.focused);
			ATLTestHooks.hostCopy("while in the back", null, null);
			Thread.sleep(SETTLE_MS);
			assertEquals(0, calls.get());
			assertNull(manager.getPrimaryClip());
			assertNull(manager.getPrimaryClipDescription());
			assertFalse(manager.hasPrimaryClip());
			assertFalse(manager.hasText());
			manager.setPrimaryClip(ClipData.newPlainText("back", "written in the back"));
			assertHostItem("written in the back", null, null);
		} finally {
			ATLTestHooks.taskToFront(context);
		}
		waitFor("window focus back", () -> activity.focused);
		Thread.sleep(SETTLE_MS);
		assertEquals("changes made in the back are not told later", 0, calls.get());
		assertEquals("back", manager.getPrimaryClip().getDescription().getLabel());
		ATLTestHooks.hostCopy("in front again", null, null);
		waitFor("change call", () -> calls.get() > 0);
	}

	public void testSetPrimaryClipNeedsAnItem() {
		try {
			manager.setPrimaryClip(null);
			fail("no NullPointerException");
		} catch (NullPointerException e) {
		}
		try {
			manager.setPrimaryClip(new ClipData(new ClipDescription("empty", new String[0]), new ArrayList<>()));
			fail("no IllegalArgumentException");
		} catch (IllegalArgumentException e) {
			assertEquals("No items", e.getMessage());
		}
	}

	public void testTheTextCalls() throws Exception {
		focused();
		manager.setText("plain");
		assertTrue(manager.hasText());
		assertEquals("plain", manager.getText().toString());
		ClipDescription description = manager.getPrimaryClipDescription();
		assertNull(description.getLabel());
		assertEquals(Arrays.asList(ClipDescription.MIMETYPE_TEXT_PLAIN), Arrays.asList(types(description)));
		assertHostItem("plain", null, null);
	}
}

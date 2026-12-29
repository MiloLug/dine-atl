// SPDX-License-Identifier: MIT
package dev.dine.appcode.sharing.shared;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import dev.dine.appcode.helpers.PlainActivity;

/* The target's own clipboard. Nothing reads before the first own write: on the phone a read of another app's
 * copy waits for the person's answer to iOS's paste prompt. */
public class OwnClipboardTest extends android.test.InstrumentationTestCase {
	private static final int WAIT_MS = 5000;
	// longer than a change call's delivery through the main loop takes
	private static final int SETTLE_MS = 300;

	private ClipboardManager manager;
	private Activity activity;
	private final AtomicInteger calls = new AtomicInteger();
	private final ClipboardManager.OnPrimaryClipChangedListener listener = calls::incrementAndGet;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		ATLTestHooks.takeMachine();
		Context context = getInstrumentation().getTargetContext();
		manager = (ClipboardManager)context.getSystemService(Context.CLIPBOARD_SERVICE);
		activity = getInstrumentation().startActivitySync(new Intent(context, PlainActivity.class));
		waitFor("window focus", activity::hasWindowFocus);
	}

	@Override
	protected void tearDown() throws Exception {
		try {
			manager.removePrimaryClipChangedListener(listener);
			if (activity != null)
				activity.finish();
		} finally {
			ATLTestHooks.releaseMachine();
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

	private static ClipData clip() {
		ClipData.Item item = new ClipData.Item("dine text", "<b>dine</b> text", new Intent("dev.dine.PASTE"), Uri.parse("https://example.com/dine"));
		return new ClipData("dine label",
		                    new String[] {ClipDescription.MIMETYPE_TEXT_HTML, ClipDescription.MIMETYPE_TEXT_URILIST, ClipDescription.MIMETYPE_TEXT_INTENT},
		                    item);
	}

	private static String describe(ClipData clip) {
		if (clip == null)
			return null;
		StringBuilder text = new StringBuilder(String.valueOf(clip.getDescription().getLabel()));
		for (int i = 0; i < clip.getDescription().getMimeTypeCount(); i++)
			text.append(' ').append(clip.getDescription().getMimeType(i));
		for (int i = 0; i < clip.getItemCount(); i++) {
			ClipData.Item item = clip.getItemAt(i);
			text.append('|').append(item.getText()).append(' ').append(item.getHtmlText()).append(' ').append(item.getUri()).append(' ')
			    .append(item.getIntent() != null ? item.getIntent().getAction() : null);
		}
		return text.toString();
	}

	public void testTheAppsClipComesBackWhole() {
		manager.setPrimaryClip(clip());
		assertEquals("dine label text/html text/uri-list text/vnd.android.intent"
		             + "|dine text <b>dine</b> text https://example.com/dine dev.dine.PASTE", describe(manager.getPrimaryClip()));
		assertTrue(manager.getPrimaryClip().getDescription().getTimestamp() > 0);
		assertTrue(manager.hasPrimaryClip());
		assertTrue(manager.hasText());
		assertEquals("dine text", manager.getText().toString());
		assertEquals("dine label", manager.getPrimaryClipDescription().getLabel());
	}

	public void testEachChangeIsHeardOnce() throws Exception {
		manager.setPrimaryClip(clip());
		Thread.sleep(SETTLE_MS);
		manager.addPrimaryClipChangedListener(listener);
		manager.setPrimaryClip(clip());
		Thread.sleep(SETTLE_MS);
		assertEquals(1, calls.get());
		manager.clearPrimaryClip();
		assertFalse(manager.hasPrimaryClip());
		assertNull(manager.getPrimaryClip());
		manager.clearPrimaryClip();
		Thread.sleep(SETTLE_MS);
		assertEquals("a clear while there is none tells nobody", 2, calls.get());
		manager.setText("plain");
		assertEquals("null text/plain|plain null null null", describe(manager.getPrimaryClip()));
		Thread.sleep(SETTLE_MS);
		assertEquals(3, calls.get());
	}

	// taking the test clipboard and giving it back stands for another app's copy of the same item: text, HTML and link come from the host
	public void testTheHostHasTheAppsClip() throws Exception {
		manager.setPrimaryClip(clip());
		ATLTestHooks.takeClipboard();
		ATLTestHooks.releaseClipboard();
		assertTrue(manager.hasPrimaryClip());
		ClipData.Item item = manager.getPrimaryClip().getItemAt(0);
		assertEquals("dine text", item.getText().toString());
		assertEquals("<b>dine</b> text", item.getHtmlText());
		assertEquals("https://example.com/dine", item.getUri().toString());
	}
}

// SPDX-License-Identifier: MIT
package dev.dine.accounts;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;

/* The clipboard section: an own clip read back whole, its listener; another app's copies on the
 * test host clipboard, what Dine's writes give the host. Nothing reads before the first own write:
 * on the phone a read of another app's copy waits for the person's answer to iOS's paste prompt. */
class Clipboard {
	// longer than a listener's delivery through the main loop takes
	private static final int WAIT_MS = 300;

	private final Activity activity;
	private final Handler handler;
	private final Runnable next;
	private final ClipboardManager manager;
	private int calls;
	private final ClipboardManager.OnPrimaryClipChangedListener listener = () -> calls++;

	Clipboard(Activity activity, Handler handler, Runnable next) {
		this.activity = activity;
		this.handler = handler;
		this.next = next;
		this.manager = (ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE);
	}

	private static void log(String line) {
		MainActivity.log("clipboard " + line);
	}

	private void later(Runnable step) {
		handler.postDelayed(step, WAIT_MS);
	}

	static ClipData ownClip() {
		ClipData.Item item = new ClipData.Item("dine text", "<b>dine</b> text", new Intent("dev.dine.accounts.PASTE"),
		                                       Uri.parse("https://example.com/dine"));
		return new ClipData("dine label",
		                    new String[] {ClipDescription.MIMETYPE_TEXT_HTML, ClipDescription.MIMETYPE_TEXT_URILIST,
		                                  ClipDescription.MIMETYPE_TEXT_INTENT},
		                    item);
	}

	void run() {
		Object byClass;
		try { // ATL's getSystemService(Class) declares reflection's exceptions
			byClass = activity.getSystemService(ClipboardManager.class);
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
		log("same-manager " + (manager == byClass
		                       && manager == activity.getApplicationContext().getSystemService(Context.CLIPBOARD_SERVICE)));
		manager.addPrimaryClipChangedListener(listener);
		manager.setPrimaryClip(ownClip());
		ClipData clip = manager.getPrimaryClip();
		log("own-read " + MainActivity.describe(clip));
		log("own-timestamp-set " + (clip.getDescription().getTimestamp() > 0));
		log("has " + manager.hasPrimaryClip());
		log("has-text " + manager.hasText());
		log("get-text " + manager.getText());
		log("description " + manager.getPrimaryClipDescription().getLabel());
		later(this::cleared);
	}

	private void cleared() {
		log("listener-calls " + calls);
		manager.clearPrimaryClip();
		log("cleared-has " + manager.hasPrimaryClip());
		log("cleared-read " + MainActivity.describe(manager.getPrimaryClip()));
		manager.clearPrimaryClip();
		later(this::text);
	}

	private void text() {
		log("listener-calls " + calls);
		manager.setText("plain");
		log("set-text " + MainActivity.describe(manager.getPrimaryClip()));
		later(this::host);
	}

	private void host() {
		log("listener-calls " + calls);
		manager.removePrimaryClipChangedListener(listener);
		manager.setPrimaryClip(ownClip()); // for after-host: the host's own backend gives it back
		calls = 0;
		try {
			ATLTestHooks.takeClipboard();
		} catch (InterruptedException e) {
			throw new RuntimeException(e);
		}
		manager.addPrimaryClipChangedListener(listener);
		ATLTestHooks.hostCopy("outside text", "<i>outside</i> text", "https://example.com/outside");
		later(this::hostRead);
	}

	private void hostRead() {
		log("host listener-calls " + calls);
		ClipDescription description = manager.getPrimaryClipDescription();
		log("host description " + description.getLabel() + " " + description.getMimeType(0) + " " + description.getMimeTypeCount());
		log("host read " + MainActivity.describe(manager.getPrimaryClip()));
		ATLTestHooks.hostCopy(null, "<b>only html</b>", null);
		later(this::hostWrites);
	}

	private void hostWrites() {
		log("host html-only " + MainActivity.describe(manager.getPrimaryClip()));
		manager.setPrimaryClip(ownClip());
		log("host item " + String.join("|", ATLTestHooks.hostItem()));
		manager.setPrimaryClip(ClipData.newUri(activity.getContentResolver(), "content", Uri.parse("content://dev.dine.accounts.none/a")));
		log("host content-item " + (ATLTestHooks.hostItem() == null ? "null" : "not null"));
		log("host content-read " + MainActivity.describe(manager.getPrimaryClip()));
		later(this::release);
	}

	private void release() {
		log("host listener-calls " + calls);
		manager.removePrimaryClipChangedListener(listener);
		ATLTestHooks.releaseClipboard();
		// the own clip written before the take, read as the host's item: the switches moved the count
		log("after-host has " + manager.hasPrimaryClip());
		log("after-host read " + MainActivity.describe(manager.getPrimaryClip()));
		next.run();
	}
}

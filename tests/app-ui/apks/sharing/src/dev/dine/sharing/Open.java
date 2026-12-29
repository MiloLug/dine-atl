// SPDX-License-Identifier: MIT
package dev.dine.sharing;

import android.app.Activity;
import android.atl.ATLTestHooks;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/* The open section: links and files through resolution, on the machine's shell, then on a test
 * shell that opens https, mailto and files, so no row opens a real browser, portal or sheet. Own
 * activities start; the host's entries log their call; the rest throw ActivityNotFoundException. */
class Open extends Section {
	private static Open running; // the section an own activity's start reports to

	Open(Activity activity, Handler handler, Runnable next) {
		super("open", activity, handler, next);
	}

	private static Intent view(String uri) {
		return new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
	}

	static void started(Intent intent) {
		running.log("started " + intent.getData() + " " + intent.getComponent().getClassName());
		running.advance();
	}

	void result(int requestCode, int resultCode, Intent data) {
		try {
			log("result " + requestCode + " " + resultCode + " " + data + " " + hostCalls());
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		advance();
	}

	@Override
	void end() {
		running = null;
		super.end();
	}

	@Override
	void run() {
		running = this;
		try (OutputStream out = new FileOutputStream(new File(activity.getFilesDir(), "note.txt"))) {
			out.write("note".getBytes());
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		// the machine's: headless opens nothing; elsewhere nothing starts, the answer only shows
		steps.add(() -> {
			Intent https = view("https://example.com/a");
			if (resolved(https).equals("null"))
				start("machine-https", https, false);
			else {
				log("machine-https " + resolved(https));
				advance();
			}
		});
		steps.add(() -> {
			takeShell();
			ATLTestHooks.shellOpens(new String[] {"https", "mailto"}, true);
			advance();
		});
		steps.add(() -> start("own-scheme", view("dineshell:one"), true));
		steps.add(() -> start("own-link", view("https://shell.dine.example/a").addCategory(Intent.CATEGORY_BROWSABLE), true));
		steps.add(() -> start("other-link", view("https://example.com/b"), false));
		steps.add(() -> start("mailto", new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:dine@example.com")), false));
		steps.add(() -> start("market", view("market://details?id=dev.dine.sharing"), false));
		steps.add(() -> start("own-file", view(Files.uri("note.txt").toString()), false));
		steps.add(() -> start("pipe-file", view(Files.uri("pipe.txt").toString()), false));
		steps.add(() -> {
			try (InputStream in = new FileInputStream(new File(activity.getCacheDir(), "atl-shell/1/pipe.txt"))) {
				byte[] bytes = new byte[64];
				int n = in.read(bytes);
				log("pipe-copy " + new String(bytes, 0, Math.max(n, 0)));
			} catch (IOException e) {
				log("pipe-copy " + e);
			}
			advance();
		});
		steps.add(() -> start("explicit", new Intent().setComponent(new ComponentName("dev.dine.sharing", "dev.dine.sharing.Nope")), false));
		steps.add(() -> {
			Intent link = view("https://example.com/c");
			log("for-result " + resolved(link));
			activity.startActivityForResult(link, 7);
		});
		advance();
	}
}
